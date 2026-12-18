package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

public class RotationUtil {

    public static float[] getRotations(Vec3 target) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return new float[]{0, 0};

        Vec3 eyes = new Vec3(mc.thePlayer.posX,
                mc.thePlayer.posY + mc.thePlayer.getEyeHeight(), mc.thePlayer.posZ);
        return getRotations(target, eyes);
    }

    /** Rotations from a supplied eye position, for a camera that moves between ticks. */
    public static float[] getRotations(Vec3 target, Vec3 eyes) {
        if (target == null || eyes == null) return new float[]{0, 0};

        double diffX = target.xCoord - eyes.xCoord;
        double diffY = target.yCoord - eyes.yCoord;
        double diffZ = target.zCoord - eyes.zCoord;

        double diffXZ = Math.sqrt(diffX * diffX + diffZ * diffZ);

        float yaw = (float) Math.toDegrees(Math.atan2(diffZ, diffX)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(diffY, diffXZ));

        yaw = MathHelper.wrapAngleTo180_float(yaw);
        pitch = MathHelper.clamp_float(pitch, -90.0f, 90.0f);

        return new float[]{yaw, pitch};
    }

    public static float[] getRotations(double x, double y, double z) {
        return getRotations(new Vec3(x, y, z));
    }

    public static final String SMOOTHING_LINEAR = "Linear";
    /** OpenAdjust's Organic hand model. */
    public static final String SMOOTHING_ORGANIC = "Organic";
    /** LiquidBounce's Acceleration model, selected as its own smoothing mode. */
    public static final String SMOOTHING_ACCELERATION = "Acceleration";
    /** ABCurves' curved path, path smoothing and mouse-count release, in a small model. */
    public static final String SMOOTHING_CURVES = "Curves";

    /**
     * Degrees a speed setting allows in one tick, the unit the game itself moves in. 180 is a
     * whole half turn, which puts the aim on the target in the tick it was chosen; below that
     * the turn is deliberately drawn out over several ticks. LiquidBounce's rotation speeds
     * live on the same 0..180 scale.
     */
    public static double speed(double degrees) {
        if (Double.isNaN(degrees) || Double.isInfinite(degrees)) return 0.0D;
        return Math.max(0.0D, Math.min(180.0D, degrees));
    }

    /** One tick's movement toward a target, no further than the allowed step. */
    public static float limitStep(float delta, double maxStep) {
        if (maxStep <= 0.0D) return 0.0F;
        if (Math.abs(delta) <= maxStep) return delta;
        return (float) (delta > 0.0D ? maxStep : -maxStep);
    }

    /**
     * Degrees the view turns per mouse count at the current sensitivity. Vanilla turns the
     * mouse delta by {@code f^3 * 8} and then scales that by 0.15 in setAngles, so every
     * look a real mouse can produce is a whole multiple of this value.
     */
    public static double mouseStep() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings == null) return 0.0D;
        float f = mc.gameSettings.mouseSensitivity * 0.6F + 0.2F;
        return (double) f * f * f * 1.2D;
    }

    /**
     * The equivalent of {@code yaw} closest to {@code reference}. Yaw is an angle, but a
     * server check reads the numbers in the packet, not the angle: wrapping 179 to -179 is a
     * 358-degree jump to it, and Grim's AimModulo360 flags exactly that. Keeping each new
     * look on the same turn as the last one avoids the wrap entirely.
     */
    public static float continueYaw(float yaw, float reference) {
        return reference + MathHelper.wrapAngleTo180_float(yaw - reference);
    }

    /**
     * Snaps a rotation to the steps a mouse produces at the current sensitivity. Server
     * rotation checks compare every look delta against that step, so an aim that moves in
     * fractional degrees reads as synthetic. Raven applies the same snap to every rotation
     * it sends, which is why its aim passes without rotation flags.
     *
     * <p>The step is measured the short way around, and the result stays continuous with
     * {@code lastYaw}; a turn across the 180-degree boundary is a small move, never a
     * near-full-circle jump in the packet.</p>
     */
    public static float[] snapToMouse(float yaw, float pitch, float lastYaw, float lastPitch) {
        double step = mouseStep();
        if (step < 1.0E-4D) return new float[]{continueYaw(yaw, lastYaw), pitch};

        double yawDelta = Math.round(MathHelper.wrapAngleTo180_float(yaw - lastYaw)
                / step) * step;
        double pitchDelta = Math.round((pitch - lastPitch) / step) * step;
        return new float[]{(float) (lastYaw + yawDelta),
                MathHelper.clamp_float((float) (lastPitch + pitchDelta), -90.0F, 90.0F)};
    }

}
