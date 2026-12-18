package com.twocrit.util;

import net.minecraft.util.MathHelper;

import java.util.Random;

/**
 * OpenAdjust's Organic rotation model, imported as lolCheats' Organic smoothing.
 *
 * <p>Each tick turns toward the target no faster than the model's angle speed, weighted by how
 * much of the turn each axis needs. Two sine waves on yaw, at random frequencies and phases,
 * add a slow drift, and a random yaw jitter rides on top; pitch follows the target and is never
 * given artificial noise. The result is rounded onto the mouse grid measured from the rotation
 * already held, so every step is one the current sensitivity can produce. Drift is not removed
 * when the aim is close: a target inside the drift radius is followed directly, which is what
 * keeps a settled yaw alive instead of frozen.</p>
 */
public final class OrganicRotation {

    private final Random random = new Random();

    private final double speed;
    private final double drift;
    private final double jitter;

    private final double yawFrequency1;
    private final double yawFrequency2;
    private final double yawPhase1;
    private final double yawPhase2;

    private double time;

    public OrganicRotation(double speed, double drift, double jitter) {
        this.speed = speed;
        this.drift = drift;
        this.jitter = jitter;

        yawFrequency1 = random.nextDouble() * 0.3D + 0.1D;
        yawFrequency2 = random.nextDouble() * 0.5D + 0.5D;
        yawPhase1 = random.nextDouble() * Math.PI * 2.0D;
        yawPhase2 = random.nextDouble() * Math.PI * 2.0D;
    }

    /**
     * One tick of the model, following OpenAdjust's {@code apply(from, to, factor)} with a
     * factor of one tick.
     */
    public float[] apply(float fromYaw, float fromPitch, float toYaw, float toPitch, float factor) {
        float dx = MathHelper.wrapAngleTo180_float(toYaw - fromYaw) * factor;
        float dy = (toPitch - fromPitch) * factor;
        double distance = Math.sqrt(dx * dx + dy * dy);
        // Already inside the drift radius: follow the target exactly and let the hand's own
        // motion come from the drift below rather than from a distance-limited turn.
        if (drift > distance) {
            return new float[]{fromYaw + dx,
                    MathHelper.clamp_float(fromPitch + dy, -90.0F, 90.0F)};
        }
        if (distance > 0.0D) {
            double yawLimit = Math.abs(dx) / distance * speed * factor;
            double pitchLimit = Math.abs(dy) / distance * speed * factor;
            dx = (float) clamp(dx, -yawLimit, yawLimit);
            dy = (float) clamp(dy, -pitchLimit, pitchLimit);
        }

        time += factor;

        double yawWave = Math.sin(time * yawFrequency1 + yawPhase1);
        double yawWeight = 0.45D + random.nextDouble() * 0.1D;
        double yawSecondary = Math.sin(time * yawFrequency2 + yawPhase2);
        yawWave += yawWeight * yawSecondary;

        float yawDrift = (float) (yawWave * drift * factor);
        float yawJitter = (float) ((random.nextDouble() * 2.0D - 1.0D) * jitter * factor);

        float yaw = fromYaw + dx + yawDrift + yawJitter;
        float pitch = fromPitch + dy;
        return RotationUtil.snapToMouse(yaw, pitch, fromYaw, fromPitch);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
