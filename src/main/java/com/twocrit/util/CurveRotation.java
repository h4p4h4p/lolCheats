package com.twocrit.util;

import net.minecraft.util.MathHelper;

import java.util.Random;

/**
 * Curves rotation smoothing, based on the motion ideas in ABCurves
 * (https://github.com/optima-manent/ABCurves, MIT).
 *
 * <p>ABCurves plans movement as a smooth curve, smooths the path with a triangular moving
 * average, and turns the smooth intent into integer mouse counts with a hysteretic
 * delta-sigma accumulator. Its release model and planner are trained networks, which this
 * Java 8 client cannot load. This class keeps the geometric part of the same recipe: a
 * receding cubic Bezier pull toward the target, a three-tick triangular path filter, and a
 * hysteretic count release. The result is a curved, bell-speed turn that arrives in whole
 * mouse counts and keeps a little residual debt instead of rounding every tick on its own.</p>
 */
public final class CurveRotation {

    /** Human flick speed used to size a segment, in degrees per tick. */
    private static final double HUMAN_DEGREES_PER_TICK = 36.0D;
    private static final double MIN_DURATION = 3.0D;
    private static final double MAX_DURATION = 16.0D;

    /** ABCurves' accumulator releases once half a count of movement has built up. */
    private static final double RELEASE_THRESHOLD = 0.5D;

    /** How far the settled yaw tremor may pull the aim, in mouse counts. */
    private static final int TREMOR_COUNTS = 1;

    private final Random random = new Random();

    /** Last three desired positions, used by the triangular path smoother. */
    private final double[] pathYaw = new double[3];
    private final double[] pathPitch = new double[3];
    private int pathSamples;

    private double yaw;
    private double pitch;
    private boolean started;

    /** The curve currently being followed. */
    private boolean moving;
    private double startYaw;
    private double startPitch;
    private double segmentTargetYaw;
    private double segmentTargetPitch;
    private double control1Yaw;
    private double control1Pitch;
    private double control2Yaw;
    private double control2Pitch;
    private double bend;
    private double duration;
    private double elapsed;
    private double startDistance;

    /** Filtered path position for the current tick. */
    private double filteredYaw;
    private double filteredPitch;

    /** Settled hand motion. */
    private int holdTicks;
    private int tremorWait = 4;
    private int tremorCounts;

    /** Starts at a rotation without moving toward a target. */
    public void reset(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = clampPitch(pitch);
        this.started = true;
        this.moving = false;
        this.pathSamples = 0;
        pushPath(this.yaw, this.pitch);
        this.holdTicks = 0;
        this.tremorWait = 3 + random.nextInt(4);
        this.tremorCounts = 0;
    }

    /**
     * Advances the curve toward a target. {@code maxYawStep} and {@code maxPitchStep} are
     * the largest angles this call may add, and {@code deltaTicks} is the share of a tick
     * the call covers; Aura uses one, AimAssist's camera uses its frame share.
     */
    public void tick(float targetYaw, float targetPitch, double maxYawStep,
                     double maxPitchStep, double deltaTicks) {
        if (!started) {
            reset(targetYaw, targetPitch);
            return;
        }
        if (deltaTicks <= 0.0D) deltaTicks = 1.0D;

        targetYaw = MathHelper.wrapAngleTo180_float(targetYaw);
        targetPitch = (float) clampPitch(targetPitch);

        double yawDelta = MathHelper.wrapAngleTo180_float(targetYaw - (float) yaw);
        double pitchDelta = targetPitch - pitch;
        double continuousTargetYaw = yaw + yawDelta;
        double distance = Math.sqrt(yawDelta * yawDelta + pitchDelta * pitchDelta);

        double mouseStep = RotationUtil.mouseStep();
        boolean holding = !moving && distance <= Math.max(0.05D, mouseStep * 1.5D);
        if (holding) {
            updateHold();
        } else {
            holdTicks = 0;
            tremorCounts = 0;
            if (!moving) {
                startSegment(continuousTargetYaw, targetPitch, yawDelta, pitchDelta,
                        distance, maxYawStep, maxPitchStep);
            } else {
                updateSegment(targetYaw, targetPitch, maxYawStep, maxPitchStep);
            }
        }

        double desiredYaw = holding ? continuousTargetYaw : yaw;
        double desiredPitch = holding ? targetPitch : pitch;
        if (moving && !holding) {
            elapsed = Math.min(duration, elapsed + deltaTicks);
            double progress = Math.min(1.0D, elapsed / duration);
            double eased = smootherstep(progress);
            desiredYaw = cubic(startYaw, control1Yaw, control2Yaw,
                    segmentTargetYaw, eased);
            desiredPitch = cubic(startPitch, control1Pitch, control2Pitch,
                    segmentTargetPitch, eased);
            if (progress >= 1.0D) moving = false;
        }
        if (holding && mouseStep > 0.0D) {
            desiredYaw += tremorCounts * mouseStep;
        }

        pushPath(desiredYaw, desiredPitch);
        releasePath(maxYawStep, maxPitchStep, mouseStep);
    }

    /** Starts a fresh curve from the current rotation to the target. */
    private void startSegment(double targetYaw, double targetPitch, double yawDelta,
                              double pitchDelta, double distance, double maxYawStep,
                              double maxPitchStep) {
        if (maxYawStep <= 0.0D && maxPitchStep <= 0.0D) {
            moving = false;
            return;
        }
        startYaw = yaw;
        startPitch = pitch;
        segmentTargetYaw = targetYaw;
        segmentTargetPitch = targetPitch;
        startDistance = distance;
        elapsed = 0.0D;
        moving = true;
        // A new segment starts from the rotation already reached. Clearing the path buffer
        // here stops the tail of a short previous segment from pulling the aim backwards.
        pathSamples = 0;
        pushPath(yaw, pitch);

        // A slight arc, not a straight line. Longer flicks bend more, but the cap keeps a
        // half turn from swinging so far that the aim has to come back across the target.
        double side = random.nextBoolean() ? 1.0D : -1.0D;
        bend = (0.03D + random.nextDouble() * 0.06D)
                * Math.min(distance, 90.0D) * side;

        double base = 2.4D + distance / HUMAN_DEGREES_PER_TICK
                + random.nextDouble() * 2.0D;
        double byYaw = Math.abs(yawDelta) < 1.0E-4D ? 0.0D
                : maxYawStep > 0.01D
                ? Math.abs(yawDelta) / maxYawStep : MAX_DURATION;
        double byPitch = Math.abs(pitchDelta) < 1.0E-4D ? 0.0D
                : maxPitchStep > 0.01D
                ? Math.abs(pitchDelta) / maxPitchStep : MAX_DURATION;
        duration = clamp(Math.max(base, Math.max(byYaw, byPitch)),
                MIN_DURATION, MAX_DURATION);
        rebuildControls();
    }

    /**
     * Follows a target that moves during a curve. Small changes move the endpoint; a large
     * change or a reversal starts a new curve from the rotation already reached.
     */
    private void updateSegment(float targetYaw, float targetPitch, double maxYawStep,
                               double maxPitchStep) {
        double candidateYaw = startYaw
                + MathHelper.wrapAngleTo180_float(targetYaw - (float) startYaw);
        double shift = Math.abs(MathHelper.wrapAngleTo180_float(
                (float) (candidateYaw - segmentTargetYaw)));
        double pitchShift = Math.abs(targetPitch - segmentTargetPitch);
        double threshold = Math.max(1.5D, startDistance * 0.35D);
        double originalSign = Math.signum(segmentTargetYaw - startYaw);
        boolean reversed = originalSign != 0.0D
                && Math.signum(candidateYaw - startYaw) == -originalSign;

        if (reversed || shift > threshold || pitchShift > threshold) {
            double yawDelta = MathHelper.wrapAngleTo180_float(targetYaw - (float) yaw);
            double pitchDelta = targetPitch - pitch;
            double distance = Math.sqrt(yawDelta * yawDelta + pitchDelta * pitchDelta);
            startSegment(yaw + yawDelta, targetPitch, yawDelta, pitchDelta,
                    distance, maxYawStep, maxPitchStep);
            return;
        }
        segmentTargetYaw = candidateYaw;
        segmentTargetPitch = targetPitch;
        rebuildControls();
    }

    /** Rebuilds the Bezier handles for the current start and endpoint. */
    private void rebuildControls() {
        double dx = segmentTargetYaw - startYaw;
        double dy = segmentTargetPitch - startPitch;
        double length = Math.sqrt(dx * dx + dy * dy);
        if (length < 1.0E-4D) {
            control1Yaw = startYaw;
            control1Pitch = startPitch;
            control2Yaw = segmentTargetYaw;
            control2Pitch = segmentTargetPitch;
            return;
        }
        double perpYaw = -dy / length * bend;
        double perpPitch = dx / length * bend;
        control1Yaw = startYaw + dx * 0.30D + perpYaw;
        control1Pitch = startPitch + dy * 0.30D + perpPitch;
        control2Yaw = startYaw + dx * 0.72D + perpYaw * 0.55D;
        control2Pitch = startPitch + dy * 0.72D + perpPitch * 0.55D;
    }

    /** Paces the one-count yaw tremor a settled hand makes. */
    private void updateHold() {
        if (++holdTicks >= tremorWait) {
            holdTicks = 0;
            tremorWait = 3 + random.nextInt(4);
            tremorCounts = random.nextInt(2 * TREMOR_COUNTS + 1) - TREMOR_COUNTS;
        }
    }

    /**
     * Applies the triangular path filter. A three-tap triangle is the short-window form of
     * ABCurves' final path smoother and adds one tick of smoothing without the delay a wide
     * combat window would cause.
     */
    private void pushPath(double yawIn, double pitchIn) {
        if (pathSamples < 3) {
            pathYaw[pathSamples] = yawIn;
            pathPitch[pathSamples] = pitchIn;
            pathSamples++;
        } else {
            pathYaw[0] = pathYaw[1];
            pathYaw[1] = pathYaw[2];
            pathPitch[0] = pathPitch[1];
            pathPitch[1] = pathPitch[2];
            pathYaw[2] = yawIn;
            pathPitch[2] = pitchIn;
        }

        if (pathSamples == 1) {
            filteredYaw = pathYaw[0];
            filteredPitch = pathPitch[0];
        } else if (pathSamples == 2) {
            filteredYaw = (pathYaw[0] + 2.0D * pathYaw[1]) / 3.0D;
            filteredPitch = (pathPitch[0] + 2.0D * pathPitch[1]) / 3.0D;
        } else {
            filteredYaw = (pathYaw[0] + 2.0D * pathYaw[1] + pathYaw[2]) / 4.0D;
            filteredPitch = (pathPitch[0] + 2.0D * pathPitch[1] + pathPitch[2]) / 4.0D;
        }
    }

    /**
     * Turns the filtered path into whole mouse counts. The count is measured from what was
     * already emitted, so a fractional remainder stays owed until it reaches half a count;
     * independent rounding cannot drift, and a slow finish keeps the short zero/non-zero
     * cadence real reports have.
     */
    private void releasePath(double maxYawStep, double maxPitchStep, double mouseStep) {
        if (mouseStep < 1.0E-4D) {
            yaw = filteredYaw;
            pitch = clampPitch(filteredPitch);
            return;
        }
        long yawCounts = countsFor(filteredYaw - yaw, maxYawStep, mouseStep);
        long pitchCounts = countsFor(filteredPitch - pitch, maxPitchStep, mouseStep);
        yaw += yawCounts * mouseStep;
        pitch = clampPitch(pitch + pitchCounts * mouseStep);
    }

    /** Hysteretic delta-sigma release on one axis, capped by the mode's speed. */
    private static long countsFor(double deltaDegrees, double maxStep, double mouseStep) {
        double wanted = deltaDegrees / mouseStep;
        long counts = (long) wanted;
        double fraction = wanted - counts;
        if (Math.abs(fraction) >= RELEASE_THRESHOLD) {
            counts += fraction > 0.0D ? 1L : -1L;
        }
        long cap = maxStep <= 0.0D ? 0L : (long) Math.floor(maxStep / mouseStep + 1.0E-9D);
        if (counts > cap) counts = cap;
        if (counts < -cap) counts = -cap;
        return counts;
    }

    /** A cubic Bezier evaluated on one axis. */
    private static double cubic(double p0, double p1, double p2, double p3, double t) {
        double u = 1.0D - t;
        return u * u * u * p0
                + 3.0D * u * u * t * p1
                + 3.0D * u * t * t * p2
                + t * t * t * p3;
    }

    /** Quintic smootherstep: zero velocity and acceleration at both ends. */
    private static double smootherstep(double t) {
        return t * t * t * (t * (t * 6.0D - 15.0D) + 10.0D);
    }

    private static double clampPitch(double pitch) {
        return MathHelper.clamp_double(pitch, -90.0D, 90.0D);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public double yaw() {
        return yaw;
    }

    public double pitch() {
        return pitch;
    }
}
