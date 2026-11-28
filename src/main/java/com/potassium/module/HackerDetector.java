package com.potassium.module;

import com.potassium.command.CommandManager;
import com.potassium.settings.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.Potion;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Augustus's HackerDetector: passive checks run over every other player, reported in chat.
 * The thresholds are Augustus's own, copied from its HackerDetector checks:
 * {@code MovementCheck} allows 0.65 blocks of horizontal movement a tick, {@code TeleportCheck}
 * anything over 5, {@code ReachCheck} a hit at more than 3.3 blocks with at most three entities
 * nearby, and {@code VelocityCheck} a knockback with no motion at all while hurt.
 *
 * <p>These are heuristics, not proof: a lag spike, a vehicle or a server-side teleport can fail
 * them. Reports are therefore throttled to one per player per check per second.</p>
 */
public class HackerDetector extends Module {

    private static final double MAX_MOVEMENT = 0.65D;
    private static final double MAX_TELEPORT = 5.0D;
    private static final double MAX_REACH = 3.3D;

    private final BooleanSetting movementSetting = new BooleanSetting("Movement", true);
    private final BooleanSetting teleportSetting = new BooleanSetting("Teleport", true);
    private final BooleanSetting reachSetting = new BooleanSetting("Reach", true);
    private final BooleanSetting velocitySetting = new BooleanSetting("Velocity", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<String, Long> lastReport = new HashMap<>();

    public HackerDetector() {
        super("HackerDetector", Category.EXPLOITS);
        settings.add(movementSetting);
        settings.add(teleportSetting);
        settings.add(reachSetting);
        settings.add(velocitySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.theWorld == null || mc.thePlayer == null) return;
        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (player == mc.thePlayer) continue;
            check(player);
        }
    }

    private void check(EntityPlayer player) {
        if (movementSetting.getValue() && failsMovement(player)) {
            report(player, "Movement");
        }
        if (teleportSetting.getValue() && failsTeleport(player)) {
            report(player, "Teleport");
        }
        if (reachSetting.getValue() && failsReach(player)) {
            report(player, "Reach");
        }
        if (velocitySetting.getValue() && failsVelocity(player)) {
            report(player, "Velocity");
        }
    }

    private boolean failsMovement(EntityPlayer player) {
        double xDiff = Math.abs(player.lastTickPosX - player.posX);
        double zDiff = Math.abs(player.lastTickPosZ - player.posZ);
        if (player.capabilities.isCreativeMode || player.capabilities.isFlying) return false;
        if (player.isPotionActive(Potion.moveSpeed)) return false;
        if (player.hurtTime > 0) return false;
        // A teleport is the Teleport check's job.
        if (xDiff > MAX_TELEPORT || zDiff > MAX_TELEPORT) return false;
        return xDiff > MAX_MOVEMENT || zDiff > MAX_MOVEMENT;
    }

    private boolean failsTeleport(EntityPlayer player) {
        if (player.capabilities.isCreativeMode) return false;
        double xDiff = Math.abs(player.lastTickPosX - player.posX);
        double zDiff = Math.abs(player.lastTickPosZ - player.posZ);
        return xDiff > MAX_TELEPORT || zDiff > MAX_TELEPORT;
    }

    private boolean failsReach(EntityPlayer player) {
        int nearby = 0;
        Entity closest = null;
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (entity == mc.thePlayer) continue;
            if (entity.getDistanceToEntity(player) >= 6.0D) continue;
            nearby++;
            if (closest == null || closest.getDistanceToEntity(player)
                    > entity.getDistanceToEntity(player)) {
                closest = entity;
            }
        }
        if (nearby > 3 || !(closest instanceof EntityLivingBase)) return false;
        EntityLivingBase target = (EntityLivingBase) closest;
        return player.swingProgress > 0.0F && target.hurtTime > 0
                && player.getDistanceToEntity(target) > MAX_REACH;
    }

    private boolean failsVelocity(EntityPlayer player) {
        if (player.lastTickPosY != player.posY) return false;
        if (player.isBurning() || player.isInWater() || player.isEntityInsideOpaqueBlock()) return false;
        EntityLivingBase living = player;
        if (living.hurtTime > 8
                && (living.motionX <= 0.0D || living.motionY <= 0.0D || living.motionZ <= 0.0D)) {
            return true;
        }
        // EntityLivingBase.isJumping is protected outside its package; an upward motion while
        // hurt is the same signal a jump would give.
        return living.hurtTime > 0 && living.motionY > 0.0D;
    }

    private void report(EntityPlayer player, String check) {
        long now = System.currentTimeMillis();
        String key = player.getName() + ":" + check;
        Long last = lastReport.get(key);
        if (last != null && now - last < 1000L) return;
        lastReport.put(key, now);
        if ("Teleport".equals(check)) {
            CommandManager.sendMessage("§7[§fHackerDetector§7] §c" + player.getName()
                    + "§7 teleported.");
        } else {
            CommandManager.sendMessage("§7[§fHackerDetector§7] §c" + player.getName()
                    + "§7 failed §c" + check + "§7 check.");
        }
    }

    @Override
    public void onEnable() {
        lastReport.clear();
    }

    @Override
    public void onDisable() {
        lastReport.clear();
    }
}
