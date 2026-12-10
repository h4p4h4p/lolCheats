package com.twocrit.module.scaffold;

import com.twocrit.util.SilentLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

/**
 * Rise's placement prediction and look-ahead for Scaffold.
 *
 * <p>This client places one tick behind its own movement: the target and aim are solved after
 * the player tick has moved, the movement packet sent right after carries them, and the next
 * tick's click is judged by the server against exactly that position and look. Prediction
 * therefore chooses the cell the bridge is heading into, not the ray: the feet are carried
 * through one tick of vanilla's friction, gravity and key acceleration.</p>
 *
 * <p>Rise's Expand then walks that predicted point along the direction of travel to the first
 * cell with no floor under it. Target cells are ranked by their distance to that point, so the
 * block lands where the bridge is going instead of at the nearest cell behind the player.</p>
 */
public final class ScaffoldPrediction {

    /** Vanilla's walking acceleration, and the 1.3 sprint factor applied to it. */
    private static final double WALK_ACCELERATION = 0.1D;
    private static final double SPRINT_ACCELERATION = 0.13D;
    private static final double AIR_ACCELERATION = 0.02D;
    /** A prediction longer than this is a speed or fly module's motion, not a bridge step. */
    private static final double MAX_STEP = 0.6D;
    private static final double EXPAND_STEP = 0.1D;

    private ScaffoldPrediction() {
    }

    /**
     * The feet one tick from now, moved by the motion already carried plus the acceleration
     * this tick's keys will add. This is the point the target is ranked against, one tick past
     * the position the next click is judged from. Airborne gravity is carried too, so a falling
     * bridge targets the level the feet will reach; a jump from the ground keeps its Y, since
     * the placement is resolved before the jump starts.
     */
    public static Vec3 nextFeet(EntityPlayerSP player) {
        if (player == null) return null;
        double motionX = player.motionX;
        double motionZ = player.motionZ;
        double predictedY = player.posY;

        if (!player.onGround) {
            predictedY += (player.motionY - 0.08D) * 0.98D;
        }

        double[] input = inputVector(player);
        if (input != null) {
            double acceleration = player.onGround
                    ? (player.isSprinting() ? SPRINT_ACCELERATION : WALK_ACCELERATION)
                    : AIR_ACCELERATION;
            motionX += input[0] * acceleration;
            motionZ += input[1] * acceleration;
        }

        // Vanilla adds this along the look when a sprinting player jumps. The click for the
        // first bridge block is placed on the tick a bridge starts, so it has to be here.
        if (player.onGround && player.isSprinting() && jumpHeld(player)) {
            double yaw = Math.toRadians(SilentLook.cameraYaw());
            motionX -= Math.sin(yaw) * 0.2D;
            motionZ += Math.cos(yaw) * 0.2D;
        }

        if (Double.isNaN(motionX) || Double.isNaN(motionZ)
                || Double.isInfinite(motionX) || Double.isInfinite(motionZ)) {
            return new Vec3(player.posX, player.posY, player.posZ);
        }

        double length = Math.sqrt(motionX * motionX + motionZ * motionZ);
        if (length > MAX_STEP) {
            motionX = motionX / length * MAX_STEP;
            motionZ = motionZ / length * MAX_STEP;
        }
        return new Vec3(player.posX + motionX, predictedY, player.posZ + motionZ);
    }

    private static boolean jumpHeld(EntityPlayerSP player) {
        if (player.movementInput != null && player.movementInput.jump) return true;
        Minecraft mc = Minecraft.getMinecraft();
        return mc.gameSettings != null && mc.gameSettings.keyBindJump.isKeyDown();
    }

    /**
     * Rise's Expand: the first point within {@code expand} blocks of the predicted feet whose
     * cell has no floor, or the farthest point when the floor never gives out. With Expand off
     * the predicted feet themselves are the point.
     */
    public static Vec3 anchor(EntityPlayerSP player, Vec3 feet, double expand) {
        if (player == null || feet == null || expand <= 0.0D) return feet;
        if (isAirBelow(player, feet)) return feet;

        double[] direction = moveDirection(player);
        if (direction == null) return feet;

        Vec3 last = feet;
        for (double step = EXPAND_STEP; step <= expand + 1.0E-6D; step += EXPAND_STEP) {
            Vec3 point = feet.addVector(direction[0] * step, 0.0D, direction[1] * step);
            last = point;
            if (isAirBelow(player, point)) return point;
        }
        return last;
    }

    /** True when the cell below a point is air, the condition Rise's Expand stops on. */
    public static boolean isAirBelow(EntityPlayerSP player, Vec3 feet) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || feet == null) return false;
        BlockPos below = new BlockPos(feet.xCoord,
                MathHelper.floor_double(feet.yCoord) - 1, feet.zCoord);
        return mc.theWorld.isAirBlock(below);
    }

    /**
     * The direction the player is travelling, taken from the motion they already have and
     * falling back to the keys on the tick a movement starts.
     */
    public static double[] moveDirection(EntityPlayerSP player) {
        if (player == null) return null;
        double speed = Math.sqrt(player.motionX * player.motionX
                + player.motionZ * player.motionZ);
        if (speed > 1.0E-3D) {
            return new double[]{player.motionX / speed, player.motionZ / speed};
        }
        return inputVector(player);
    }

    /**
     * The movement keys as a world-space unit vector. The live key state is used rather than
     * the movement input, which still holds the previous tick's sample at this point in the
     * tick; vanilla's input length is kept, with sneaking and item use scaling it.
     */
    private static double[] inputVector(EntityPlayerSP player) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings == null) return null;

        float forward = (mc.gameSettings.keyBindForward.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindBack.isKeyDown() ? 1.0F : 0.0F);
        float strafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindRight.isKeyDown() ? 1.0F : 0.0F);
        if (Math.abs(forward) < 1.0E-4F && Math.abs(strafe) < 1.0E-4F) return null;

        if (player.isSneaking()) {
            forward *= 0.3F;
            strafe *= 0.3F;
        }
        if (player.isUsingItem() && !player.isRiding()) {
            forward *= 0.2F;
            strafe *= 0.2F;
        }

        double length = Math.sqrt(forward * forward + strafe * strafe);
        if (length < 1.0E-4D) return null;

        double scale = Math.min(1.0D, length) / length;
        double f = forward * scale;
        double s = strafe * scale;
        // The strict movement window may already have put the scaffold's aim on the player's
        // rotation. The keys still point along the camera, which SilentLook saved.
        double yaw = Math.toRadians(SilentLook.cameraYaw());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        // Vanilla moveFlying: strafe turns along the right axis, forward along the look.
        return new double[]{s * cos - f * sin, f * cos + s * sin};
    }
}
