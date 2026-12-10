package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer;

/**
 * Horizontal and vertical clipping for the chat commands.
 *
 * <p>A clip is a run of C04 position packets from the current position to the destination. The
 * run is stepped, because vanilla's server corrects a single packet that moves the player too
 * far; it is wrapped in a {@link MovementBurst} so Blink, FakeLag and AntiVoid let it through in
 * order, and every held packet is dropped first so an older queued position cannot arrive after
 * the clip and pull the player back.</p>
 *
 * <p>Horizontal distance is measured to the player's right, not forward: yaw 0 faces +Z, whose
 * right is -X. Negative values clip left. Vertical values are added to Y; negative values clip
 * down.</p>
 */
public final class ClipUtil {

    /** Larger clips are mostly a way to flood the channel with movement packets. */
    private static final double MAX_DISTANCE = 100.0D;
    /** A distance the server accepts one packet at a time. */
    private static final double STEP = 1.0D;

    private static final Minecraft mc = Minecraft.getMinecraft();

    private ClipUtil() {
    }

    /** @return null on success, otherwise a message for the command to show. */
    public static String horizontal(double blocks) {
        EntityPlayerSP player = mc.thePlayer;
        String invalid = validate(player, blocks);
        if (invalid != null) return invalid;

        double yaw = Math.toRadians(player.rotationYaw);
        return clip(-Math.cos(yaw) * blocks, 0.0D, -Math.sin(yaw) * blocks);
    }

    /** @return null on success, otherwise a message for the command to show. */
    public static String vertical(double blocks) {
        EntityPlayerSP player = mc.thePlayer;
        String invalid = validate(player, blocks);
        if (invalid != null) return invalid;
        return clip(0.0D, blocks, 0.0D);
    }

    private static String validate(EntityPlayerSP player, double blocks) {
        if (player == null || mc.theWorld == null || mc.getNetHandler() == null) {
            return "You must be in a world to clip";
        }
        if (player.isRiding()) return "Dismount before clipping";
        if (Double.isNaN(blocks) || Double.isInfinite(blocks)) return "Invalid distance";
        if (blocks == 0.0D) return "Distance must not be zero";
        if (Math.abs(blocks) > MAX_DISTANCE) {
            return "Distance is capped at " + format(MAX_DISTANCE) + " blocks";
        }
        return null;
    }

    private static String clip(double dx, double dy, double dz) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null) return "You must be in a world to clip";

        double fromX = player.posX;
        double fromY = player.posY;
        double fromZ = player.posZ;
        double toX = fromX + dx;
        double toY = fromY + dy;
        double toZ = fromZ + dz;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance <= 0.0D) return "Nothing to clip";

        int steps = Math.max(1, (int) Math.ceil(distance / STEP));
        boolean onGround = player.onGround;

        // Everything the holds were keeping back is released before the clip. Letting it out
        // afterwards would send older positions to the server and undo the move; releasing it
        // first keeps the packet order and leaves the destination as the final position.
        PacketHoldCoordinator.flushAll();
        MovementBurst.begin();
        try {
            for (int i = 1; i <= steps; i++) {
                double t = (double) i / (double) steps;
                boolean last = i == steps;
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                        fromX + dx * t,
                        fromY + dy * t,
                        fromZ + dz * t,
                        last && onGround));
            }

            player.setPositionAndUpdate(toX, toY, toZ);
            player.motionX = 0.0D;
            player.motionY = 0.0D;
            player.motionZ = 0.0D;
            player.fallDistance = 0.0F;
            FallDistanceTracker.reset();
        } finally {
            MovementBurst.end();
        }
        return null;
    }

    public static String format(double value) {
        if (value == Math.rint(value)) return Long.toString((long) value);
        return Double.toString(Math.round(value * 100.0D) / 100.0D);
    }
}
