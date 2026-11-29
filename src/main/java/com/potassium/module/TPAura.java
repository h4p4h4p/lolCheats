package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;
import com.potassium.util.Friends;
import com.potassium.util.InventoryStateTracker;
import com.potassium.util.MovementBurst;
import com.potassium.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Map;

/**
 * Teleports to a player, hits them and teleports straight back, all inside one tick.
 *
 * <p>The client never moves: only C04 position packets are injected, so the camera and the
 * player's real position stay where they were. Step mode splits each leg into moves of at most
 * the configured size, because vanilla's {@code NetHandlerPlayServer.processPlayer} set-backs a
 * single packet that moves the player more than ten blocks. The return trip is stepped the same
 * way, otherwise the server would stay at the target. Immediate mode sends one packet per leg
 * and is only accepted by servers that do not enforce the vanilla distance check.</p>
 *
 * <p>The whole burst runs inside a {@link MovementBurst} window. Blink, FakeLag and KillAura's
 * Blink block hold outgoing C03; without the window the legs would arrive after the attack and
 * the swing would be checked at the original position.</p>
 *
 * <p>Criticals adds the Criticals packet fall at the attack point, so every hit lands as a
 * critical. The best hotbar sword or axe is equipped for the swing and the old slot is put back
 * immediately after it.</p>
 */
public class TPAura extends Module {

    public static final String MODE_STEP = "Step";
    public static final String MODE_IMMEDIATE = "Immediate";

    /** Ends this far from the target, inside vanilla's six block attack reach. */
    private static final double ATTACK_DISTANCE = 2.0D;
    /** The four packet fall used by the Criticals module, at the attack point. */
    private static final double CRIT_RISE = 0.0625D;
    private static final double CRIT_TICK_RISE = 1.1E-5D;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_STEP, MODE_IMMEDIATE}, 0);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 30.0D, 3.0D, 100.0D, 1.0D);
    private final SliderSetting stepSetting = new SliderSetting("Step", 1.0D, 0.5D, 8.0D, 0.5D);
    private final SliderSetting delaySetting = new SliderSetting("Delay", 100.0D, 0.0D, 1000.0D, 10.0D);
    private final BooleanSetting criticalsSetting = new BooleanSetting("Criticals", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private long lastAttackAt;

    public TPAura() {
        super("TPAura", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(rangeSetting);
        settings.add(stepSetting);
        settings.add(delaySetting);
        settings.add(criticalsSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == stepSetting) return MODE_STEP.equals(mode());
        return super.isSettingVisible(setting);
    }

    @Override
    public String getTag() {
        return mode();
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_STEP : mode;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;
        if (player.isDead || player.getHealth() <= 0.0F) return;
        if (mc.currentScreen != null) return;
        if (mc.getNetHandler() == null || mc.playerController == null) return;
        if (System.currentTimeMillis() - lastAttackAt < (long) delaySetting.getValue()) return;

        EntityPlayer target = findTarget(player);
        if (target == null) return;

        int originalSlot = player.inventory.currentItem;
        int weaponSlot = bestWeaponSlot(player);
        boolean swapping = weaponSlot >= 0 && weaponSlot != originalSlot;
        if (swapping) switchSlot(weaponSlot);

        double originX = player.posX;
        double originY = player.posY;
        double originZ = player.posZ;
        double[] destination = travelPoint(player, target);
        boolean crits = criticalsSetting.getValue();
        boolean burst = destination != null || crits;
        if (burst) MovementBurst.begin();

        if (destination != null) {
            sendLeg(originX, originY, originZ, destination[0], destination[1], destination[2]);
        }

        if (target.isEntityAlive()) {
            if (crits) {
                double attackX = destination != null ? destination[0] : originX;
                double attackY = destination != null ? destination[1] : originY;
                double attackZ = destination != null ? destination[2] : originZ;
                sendCriticalBurst(attackX, attackY, attackZ);
            }
            player.swingItem();
            mc.playerController.attackEntity(player, target);
        }
        lastAttackAt = System.currentTimeMillis();

        if (swapping) switchSlot(originalSlot);

        if (destination != null) {
            sendLeg(destination[0], destination[1], destination[2], originX, originY, originZ);
        }
        if (burst) MovementBurst.end();
    }

    /** The nearest player inside Range, ignoring friends, bots and spectators. */
    private EntityPlayer findTarget(EntityPlayerSP player) {
        double rangeSq = rangeSetting.getValue() * rangeSetting.getValue();
        EntityPlayer nearest = null;
        double nearestSq = rangeSq;

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityPlayer)) continue;
            EntityPlayer candidate = (EntityPlayer) entity;
            if (!canTarget(player, candidate)) continue;

            double distanceSq = player.getDistanceSqToEntity(candidate);
            if (distanceSq > nearestSq) continue;
            nearestSq = distanceSq;
            nearest = candidate;
        }
        return nearest;
    }

    private boolean canTarget(EntityPlayerSP player, EntityPlayer candidate) {
        if (candidate == player) return false;
        if (candidate.isDead || !candidate.isEntityAlive()) return false;
        if (candidate.isSpectator()) return false;
        if (Friends.isFriend(candidate)) return false;
        return !AntiBot.isBot(candidate);
    }

    /**
     * A point on the straight line to the target, {@link #ATTACK_DISTANCE} short of it. The
     * offset is taken along the full 3D direction, so a target above or below is approached
     * the same way as one across flat ground. Null when the target is already in reach.
     */
    private double[] travelPoint(EntityPlayerSP player, EntityPlayer target) {
        double dx = target.posX - player.posX;
        double dy = target.posY - player.posY;
        double dz = target.posZ - player.posZ;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance <= ATTACK_DISTANCE) return null;

        double scale = (distance - ATTACK_DISTANCE) / distance;
        return new double[]{
                player.posX + dx * scale,
                player.posY + dy * scale,
                player.posZ + dz * scale
        };
    }

    /**
     * Sends one leg as a run of C04 packets. Step mode never moves more than Step blocks in a
     * packet; Immediate mode sends the whole leg as one. Only the final packet carries the
     * player's real onGround state so the server resets its fall distance at the landing.
     */
    private void sendLeg(double fromX, double fromY, double fromZ,
                         double toX, double toY, double toZ) {
        double dx = toX - fromX;
        double dy = toY - fromY;
        double dz = toZ - fromZ;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance <= 0.0D) return;

        int steps = MODE_IMMEDIATE.equals(mode())
                ? 1
                : (int) Math.ceil(distance / stepSetting.getValue());
        if (steps < 1) steps = 1;

        for (int i = 1; i <= steps; i++) {
            double t = (double) i / (double) steps;
            boolean last = i == steps;
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    fromX + dx * t,
                    fromY + dy * t,
                    fromZ + dz * t,
                    last && mc.thePlayer.onGround));
        }
    }

    /**
     * The Criticals packet fall, placed at the attack point. The server records the drop, so
     * the C02 queued right after lands as a critical hit.
     */
    private void sendCriticalBurst(double x, double y, double z) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y + CRIT_RISE, z, true));
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y, z, false));
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y + CRIT_TICK_RISE, z, false));
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y, z, false));
    }

    /**
     * The hotbar slot with the strongest sword or axe, or -1 when the held item is already at
     * least as strong. Sharpness counts, so an enchanted lower tier can win.
     */
    private int bestWeaponSlot(EntityPlayerSP player) {
        double bestDamage = weaponDamage(player.getHeldItem());
        int best = -1;
        for (int slot = 0; slot < 9; slot++) {
            double damage = weaponDamage(player.inventory.mainInventory[slot]);
            if (damage <= 0.0D || damage <= bestDamage) continue;
            bestDamage = damage;
            best = slot;
        }
        return best;
    }

    private double weaponDamage(ItemStack stack) {
        if (stack == null) return 0.0D;
        Item item = stack.getItem();
        if (!(item instanceof ItemSword) && !(item instanceof ItemAxe)) return 0.0D;

        double damage = 0.0D;
        String key = SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName();
        for (Map.Entry<String, AttributeModifier> entry : stack.getAttributeModifiers().entries()) {
            if (key.equals(entry.getKey())) damage += entry.getValue().getAmount();
        }
        if (damage <= 0.0D && item instanceof ItemSword) {
            damage = ((ItemSword) item).getDamageVsEntity();
        }
        return damage + EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, stack) * 1.25D;
    }

    /** Moves both the client's selected slot and the server's before the attack is queued. */
    private void switchSlot(int slot) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        player.inventory.currentItem = slot;
        InventoryStateTracker.noteSlot(slot);
        PacketBus.send(new C09PacketHeldItemChange(slot));
    }

    @Override
    public void onEnable() {
        lastAttackAt = 0L;
    }

    @Override
    public void onDisable() {
        lastAttackAt = 0L;
    }
}
