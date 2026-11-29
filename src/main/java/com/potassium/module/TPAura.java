package com.potassium.module;

import com.potassium.settings.ModeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;
import com.potassium.util.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Teleports to a player, hits them and teleports straight back, all inside one tick.
 *
 * <p>The client never moves: only C04 position packets are injected, so the camera and the
 * player's real position stay where they were. Step mode splits each leg into moves of at most
 * the configured size, because vanilla's {@code NetHandlerPlayServer.processPlayer} set-backs a
 * single packet that moves the player more than ten blocks. The return trip is stepped the same
 * way, otherwise the server would stay at the target. Immediate mode sends one packet per leg
 * and is only accepted by servers that do not enforce the vanilla distance check.</p>
 */
public class TPAura extends Module {

    public static final String MODE_STEP = "Step";
    public static final String MODE_IMMEDIATE = "Immediate";

    /** Ends this far from the target, inside vanilla's six block attack reach. */
    private static final double ATTACK_DISTANCE = 2.0D;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_STEP, MODE_IMMEDIATE}, 0);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 30.0D, 3.0D, 100.0D, 1.0D);
    private final SliderSetting stepSetting = new SliderSetting("Step", 1.0D, 0.5D, 8.0D, 0.5D);
    private final SliderSetting delaySetting = new SliderSetting("Delay", 100.0D, 0.0D, 1000.0D, 10.0D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private long lastAttackAt;

    public TPAura() {
        super("TPAura", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(rangeSetting);
        settings.add(stepSetting);
        settings.add(delaySetting);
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

        double originX = player.posX;
        double originY = player.posY;
        double originZ = player.posZ;
        double[] destination = travelPoint(player, target);

        if (destination != null) {
            sendLeg(originX, originY, originZ, destination[0], destination[1], destination[2]);
        }

        if (target.isEntityAlive()) {
            player.swingItem();
            mc.playerController.attackEntity(player, target);
        }
        lastAttackAt = System.currentTimeMillis();

        if (destination != null) {
            sendLeg(destination[0], destination[1], destination[2], originX, originY, originZ);
        }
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

    @Override
    public void onEnable() {
        lastAttackAt = 0L;
    }

    @Override
    public void onDisable() {
        lastAttackAt = 0L;
    }
}
