package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.PacketBus;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Rise 5.99's FastBow, the 1.8.9 counterpart of the module Rise now calls Fast Crossbow.
 *
 * <p>While the use key is held on the ground, each tick sends one shot sequence per visible
 * target: a C08 use-item sentinel to re-arm the server's item use, an optional half-block
 * downward C04 (Timer Bypass), a burst of C06 position-and-look packets carrying an aim at
 * the target's predicted position, two window clicks on slot 9 that cancel out and resync the
 * held stack, and a C07 RELEASE_USE_ITEM to fire. The arrows are server-side entities: this
 * module never calls the client's use or release path, so the camera and the client's own bow
 * state are left alone. That also means no client-side arrow is predicted; the server's shot
 * appears when its spawn packet arrives.</p>
 *
 * <p>Rise's aim keeps the pitch biased slightly downward and clamps the vertical target
 * difference to [-1.4, 0.1], which keeps the aim sane for targets at very different heights.
 * The burst is the noisy part: a rapid C07 cadence and many C03-family packets are exactly
 * what movement and release-rate checks look for.</p>
 */
public class FastBow extends Module {

    private final SliderSetting targetsSetting =
            new SliderSetting("Targets", 4.0D, 1.0D, 20.0D, 1.0D);
    private final SliderSetting packetsSetting =
            new SliderSetting("Packets", 20.0D, 1.0D, 25.0D, 1.0D);
    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 40.0D, 10.0D, 60.0D, 0.5D);
    private final BooleanSetting timerBypassSetting =
            new BooleanSetting("Timer Bypass", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    public FastBow() {
        super("FastBow", Category.COMBAT);
        settings.add(targetsSetting);
        settings.add(packetsSetting);
        settings.add(rangeSetting);
        settings.add(timerBypassSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null) return;
        if (mc.currentScreen != null || player.isDead) return;

        // Rise's gate: the shot sequence is only safe from the ground, and the use key has
        // to be physically held rather than merely leaving the client using an item.
        if (!player.onGround || !mc.gameSettings.keyBindUseItem.isKeyDown()) return;

        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemBow)) return;

        List<EntityLivingBase> candidates = findTargets(player);
        if (candidates.isEmpty()) return;

        int limit = Math.min(Math.max(1, (int) Math.round(targetsSetting.getValue())),
                candidates.size());
        for (int i = 0; i < limit; i++) {
            shoot(player, candidates.get(i));
        }
    }

    /** Visible players and mobs in range, nearest first, matching Rise's target filters. */
    private List<EntityLivingBase> findTargets(EntityPlayerSP player) {
        double range = rangeSetting.getValue();
        List<EntityLivingBase> candidates = new ArrayList<>();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase target = (EntityLivingBase) entity;
            if (target == player || target.isDead || !target.isEntityAlive()) continue;
            if (target.ticksExisted < 2) continue;
            // Armour stands are living entities but can never be worth an arrow.
            if (target instanceof EntityArmorStand) continue;
            if (!Targets.canTarget(target)) continue;

            if (player.getDistanceToEntity(target) > range) continue;
            if (!player.canEntityBeSeen(target)) continue;
            candidates.add(target);
        }
        candidates.sort(Comparator.comparingDouble(player::getDistanceSqToEntity));
        return candidates;
    }

    /**
     * One Rise shot: re-arm, bypass packet, aim burst, hotbar resync, release. The aim is
     * computed fresh for every burst packet exactly as Rise does it.
     */
    private void shoot(EntityPlayerSP player, EntityLivingBase target) {
        PacketBus.send(new C08PacketPlayerBlockPlacement(player.getHeldItem()));

        if (timerBypassSetting.getValue()) {
            PacketBus.send(new C03PacketPlayer.C04PacketPlayerPosition(
                    player.posX, player.posY - 0.5D, player.posZ, false));
        }

        int packets = Math.max(1, Math.min(25, (int) Math.round(packetsSetting.getValue())));
        for (int i = 0; i < packets; i++) {
            // Extrapolate the target by its last movement, then aim from the player's eye.
            double x = (target.posX - (target.lastTickPosX - target.posX)) - player.posX;
            double z = (target.posZ - (target.lastTickPosZ - target.posZ)) - player.posZ;

            double verticalBias = player.posY - target.posY;
            if (verticalBias < -1.4D) verticalBias = -1.4D;
            if (verticalBias > 0.1D) verticalBias = 0.1D;

            double y = (target.posY - (target.lastTickPosY - target.posY))
                    + target.getEyeHeight() * 1.75D
                    - (player.posY + player.getEyeHeight()) + verticalBias;
            double horizontal = MathHelper.sqrt_double(x * x + z * z);

            float yaw = MathHelper.wrapAngleTo180_float(
                    (float) Math.toDegrees(Math.atan2(z, x)) - 90.0F);
            float pitch = MathHelper.wrapAngleTo180_float(
                    (float) Math.toDegrees(-Math.atan2(y, horizontal)));

            PacketBus.send(new C03PacketPlayer.C06PacketPlayerPosLook(
                    player.posX, player.posY, player.posZ, yaw, pitch, true));
        }

        // Two identical swap clicks cancel on the server but resync the held stack.
        if (player.inventoryContainer != null) {
            swap(player, 9, player.inventory.currentItem);
            swap(player, 9, player.inventory.currentItem);
        }

        PacketBus.send(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN));
    }

    /** Mode 2 window click, i.e. "swap with hotbar button"; slot 9 is the first inventory slot. */
    private void swap(EntityPlayerSP player, int slot, int hotbarButton) {
        mc.playerController.windowClick(player.inventoryContainer.windowId, slot,
                hotbarButton, 2, player);
    }

    @Override
    public String getTag() {
        return Math.round(packetsSetting.getValue()) + "p";
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
