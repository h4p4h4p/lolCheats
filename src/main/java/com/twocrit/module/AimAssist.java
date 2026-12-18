package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.CurveRotation;
import com.twocrit.util.LockViewCamera;
import com.twocrit.util.RotationManager;
import com.twocrit.util.RotationUtil;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Nudges the camera toward the living entity nearest the crosshair.
 *
 * <p>Camera mode applies the turn in {@link LockViewCamera}, at the same mouse sample that
 * Aura's Lock View uses: once per rendered frame, before the frame is drawn. The target's
 * position and the player's eyes are interpolated by that frame's partial tick, so the aim
 * tracks where the
 * target is drawn rather than where it was on the last tick, and the frame about to be rendered
 * shows this frame's angle instead of the previous one. The previous rotation is moved with the
 * current one so the player model does not lag a tick behind the camera, as Aura's frame
 * application does. The physical mouse delta is still applied after the assist, so the mouse
 * keeps contributing each frame.</p>
 *
 * <p>Strength is the share of the remaining angle used per step. Linear caps that step at the
 * configured degrees per tick, Acceleration ramps it by the configured limits, and Curves
 * follows an ABCurves-style cubic path with path smoothing and mouse-count release. Every
 * correction is snapped to the current mouse-step grid, so the look deltas stay on the values
 * a real mouse produces.</p>
 *
 * <p>Rotations is Camera or Silent. Camera applies the turn in {@link LockViewCamera}, at the
 * frame's mouse sample. Silent runs one step per player tick and hands the result to
 * {@link RotationManager}, so the movement packet turns while the camera, mouse and renderer
 * stay where the player put them. Silent claims
 * {@link CombatArbiter#PRIORITY_ASSIST}, below a placement or a hit, so Scaffold and the
 * clickers keep their own rotation. AimAssist only turns the aim: it never clicks, so it can
 * be combined with the clickers and HitSelect. Aura and Freecam own the view and make
 * AimAssist stand down.</p>
 */
public class AimAssist extends Module {

    private static final String ROTATION_GROUP = "Rotation Smoothing";
    private static final String SMOOTHING_NONE = "None";
    private static final String MODE_CAMERA = "Camera";
    private static final String MODE_SILENT = "Silent";

    private final SliderSetting rangeSetting = new SliderSetting("Range", 4.5, 1.0, 6.0, 0.1);
    private final SliderSetting fovSetting = new SliderSetting("FOV", 90, 1, 360, 1);
    /** Camera turns the view; Silent turns only the rotation the server receives. */
    private final ModeSetting rotationSetting = new ModeSetting("Rotations",
            new String[]{MODE_CAMERA, MODE_SILENT}, 0);
    /** Percent of the remaining angle the assist may take per step. */
    private final SliderSetting strengthSetting =
            new SliderSetting("Strength", 25, 0, 100, 1);
    /** None is the direct strength; the other modes cap how fast the assist may turn. */
    private final ModeSetting smoothingSetting = new ModeSetting("Smoothing",
            new String[]{SMOOTHING_NONE, RotationUtil.SMOOTHING_LINEAR,
                    RotationUtil.SMOOTHING_ACCELERATION, RotationUtil.SMOOTHING_CURVES}, 1);
    private final SliderSetting horizontalSpeedSetting =
            new SliderSetting("Horizontal Speed", 180, 1, 180, 1);
    private final SliderSetting verticalSpeedSetting =
            new SliderSetting("Vertical Speed", 180, 1, 180, 1);
    /** Acceleration limits in degrees per tick squared, used by Acceleration. */
    private final RangeSetting yawAccelerationSetting =
            new RangeSetting("Yaw Acceleration", 20, 25, 1, 180, 1);
    private final RangeSetting pitchAccelerationSetting =
            new RangeSetting("Pitch Acceleration", 20, 25, 1, 180, 1);
    private final BooleanSetting onClickSetting = new BooleanSetting("Only on Click", false);
    private final BooleanSetting wallCheckSetting = new BooleanSetting("Wall Check", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    /** The shared per-frame camera hook, also used by Aura's Lock View. */
    private final LockViewCamera.Aim camera = this::applyFrameAim;
    private EntityLivingBase target;
    private Module aura;

    /** Acceleration momentum, in degrees per step; camera and silent keep their own. */
    private final double[] cameraSpeeds = new double[2];
    private final double[] silentSpeeds = new double[2];
    /** ABCurves-style curved paths, kept separate for the camera and silent aim. */
    private final CurveRotation cameraCurves = new CurveRotation();
    private final CurveRotation silentCurves = new CurveRotation();
    private boolean cameraCurvesActive;
    private boolean silentCurvesActive;
    /** The silent path's continuous aim, kept in the same range as a target rotation. */
    private float silentYaw;
    private float silentPitch;
    private boolean silentAimInitialised;
    private long lastFrameNanos;

    public AimAssist() {
        super("AimAssist", Category.COMBAT);
        settings.add(rangeSetting);
        settings.add(fovSetting);
        settings.add(rotationSetting);
        settings.add(strengthSetting);
        settings.add(smoothingSetting);
        settings.add(horizontalSpeedSetting);
        settings.add(verticalSpeedSetting);
        settings.add(yawAccelerationSetting);
        settings.add(pitchAccelerationSetting);
        settings.add(onClickSetting);
        settings.add(wallCheckSetting);
        rotationSetting.setGroup(ROTATION_GROUP);
        strengthSetting.setGroup(ROTATION_GROUP);
        smoothingSetting.setGroup(ROTATION_GROUP);
        horizontalSpeedSetting.setGroup(ROTATION_GROUP);
        verticalSpeedSetting.setGroup(ROTATION_GROUP);
        yawAccelerationSetting.setGroup(ROTATION_GROUP);
        pitchAccelerationSetting.setGroup(ROTATION_GROUP);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player) return;
        if (!isSilent()) {
            resetSilentAim();
            return;
        }
        applySilentAim(player);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        // The turn itself runs in the camera hook, at the frame's mouse sample. This only keeps
        // that hook installed and yields it to Aura when the module owns the view.
        syncCamera();
    }

    /** Holds the shared camera hook while Camera mode may aim, and releases it otherwise. */
    private void syncCamera() {
        if (!isEnabled() || isSilent() || auraEnabled()
                || mc.thePlayer == null || mc.theWorld == null
                || mc.currentScreen != null || mc.thePlayer.isDead
                || mc.getRenderViewEntity() != mc.thePlayer) {
            LockViewCamera.release(camera);
            return;
        }
        LockViewCamera.hold(camera);
    }

    /**
     * One frame of assist, run where vanilla samples the mouse and before the frame is drawn.
     * The returned flag only says whether the physical mouse delta should be dropped; an assist
     * keeps it, so the player still steers while the view is nudged.
     */
    private boolean applyFrameAim(float partialTicks) {
        // Silent mode writes the packet rotation instead; a stale camera hook must not touch
        // the view while the player is steering it.
        if (isSilent()) return false;
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null || mc.currentScreen != null
                || player.isDead || mc.getRenderViewEntity() != player || auraEnabled()) {
            reset();
            return false;
        }
        if (onClickSetting.getValue() && !mc.gameSettings.keyBindAttack.isKeyDown()) {
            target = null;
            resetAssistMotion();
            return false;
        }
        if (!isCurvesSmoothing()) cameraCurvesActive = false;

        target = findTarget(player);
        if (target == null) {
            resetAssistMotion();
            return false;
        }

        float curYaw = player.rotationYaw;
        float curPitch = player.rotationPitch;
        float[] rotations = rotationsTo(target, player, partialTicks);
        float desiredTargetYaw = rotations[0];
        float desiredTargetPitch = rotations[1];

        float yawDelta = MathHelper.wrapAngleTo180_float(desiredTargetYaw - curYaw);
        float pitchDelta = desiredTargetPitch - curPitch;
        // Aiming at a point already inside the hitbox should not keep producing tiny look
        // updates every frame; leave the view alone until it is actually off the point.
        if (Math.abs(yawDelta) < 0.2F && Math.abs(pitchDelta) < 0.2F) {
            resetAssistMotion();
            return false;
        }

        if (isCurvesSmoothing() && !cameraCurvesActive) {
            cameraCurves.reset(curYaw, curPitch);
            cameraCurvesActive = true;
        }
        double[] assist = assistStep(yawDelta, pitchDelta, frameTicks(), cameraSpeeds,
                curYaw, curPitch, cameraCurves);
        float desiredYaw = player.rotationYaw + (float) assist[0];
        float desiredPitch = MathHelper.clamp_float(
                player.rotationPitch + (float) assist[1], -90.0F, 90.0F);

        // MX's Aim (Constant) check takes the GCD of consecutive look deltas. A real mouse
        // always moves in whole steps of the current sensitivity, so snap the correction onto
        // that same grid.
        float[] snapped = RotationUtil.snapToMouse(desiredYaw, desiredPitch, curYaw, curPitch);
        player.rotationYaw = snapped[0];
        player.rotationPitch = snapped[1];
        // Move the previous rotation with the current one, like Aura's frame application,
        // so the renderer draws this aim now instead of interpolating from the last tick.
        player.prevRotationYaw = player.rotationYaw;
        player.prevRotationPitch = player.rotationPitch;
        return false;
    }

    /**
     * One smoothing step, shared by Camera and Silent. {@code speeds} carries the Acceleration
     * momentum for that path, in degrees per step, so the two modes never inherit each other's
     * ramp; Linear and None clear it. Camera passes its frame share, Silent one whole tick.
     */
    private double[] assistStep(float yawDelta, float pitchDelta, float ticks, double[] speeds,
                                float currentYaw, float currentPitch, CurveRotation curves) {
        double strength = strengthSetting.getValue() / 100.0D;
        double targetYaw = yawDelta * strength;
        double targetPitch = pitchDelta * strength;
        double assistYaw;
        double assistPitch;

        if (RotationUtil.SMOOTHING_CURVES.equals(smoothingSetting.getValue()) && curves != null) {
            curves.tick((float) (currentYaw + targetYaw),
                    (float) (currentPitch + targetPitch),
                    180.0D * ticks, 180.0D * ticks, ticks);
            assistYaw = MathHelper.wrapAngleTo180_float(
                    (float) (curves.yaw() - currentYaw));
            assistPitch = curves.pitch() - currentPitch;
            assistYaw = clamp(assistYaw, Math.abs(yawDelta));
            assistPitch = clamp(assistPitch, Math.abs(pitchDelta));
            return new double[]{assistYaw, assistPitch};
        }

        // Do not carry a previous direction's ramp into a new direction.
        if (targetYaw == 0.0D || Math.signum(speeds[0]) != Math.signum(targetYaw)) {
            speeds[0] = 0.0D;
        }
        if (targetPitch == 0.0D || Math.signum(speeds[1]) != Math.signum(targetPitch)) {
            speeds[1] = 0.0D;
        }

        if (RotationUtil.SMOOTHING_ACCELERATION.equals(smoothingSetting.getValue())) {
            double yawLimit = randomAcceleration(yawAccelerationSetting) * ticks;
            double pitchLimit = randomAcceleration(pitchAccelerationSetting) * ticks;
            speeds[0] += clamp(targetYaw - speeds[0], yawLimit);
            speeds[1] += clamp(targetPitch - speeds[1], pitchLimit);
            assistYaw = speeds[0];
            assistPitch = speeds[1];
        } else if (RotationUtil.SMOOTHING_LINEAR.equals(smoothingSetting.getValue())) {
            speeds[0] = 0.0D;
            speeds[1] = 0.0D;
            assistYaw = RotationUtil.limitStep((float) targetYaw,
                    RotationUtil.speed(horizontalSpeedSetting.getValue()) * ticks);
            assistPitch = RotationUtil.limitStep((float) targetPitch,
                    RotationUtil.speed(verticalSpeedSetting.getValue()) * ticks);
        } else {
            speeds[0] = 0.0D;
            speeds[1] = 0.0D;
            assistYaw = targetYaw;
            assistPitch = targetPitch;
        }

        // Never turn past the target, even if the acceleration state was carrying more speed.
        assistYaw = clamp(assistYaw, Math.abs(yawDelta));
        assistPitch = clamp(assistPitch, Math.abs(pitchDelta));
        assistYaw = targetYaw == 0.0D ? 0.0D
                : (targetYaw > 0.0D ? Math.abs(assistYaw) : -Math.abs(assistYaw));
        assistPitch = targetPitch == 0.0D ? 0.0D
                : (targetPitch > 0.0D ? Math.abs(assistPitch) : -Math.abs(assistPitch));
        return new double[]{assistYaw, assistPitch};
    }

    /** The frame's share of a tick, so speed caps behave the same at any frame rate. */
    private float frameTicks() {
        long now = System.nanoTime();
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
            return 1.0F / 3.0F;
        }
        float ticks = (now - lastFrameNanos) / 50_000_000.0F;
        lastFrameNanos = now;
        return Math.max(0.0F, Math.min(1.0F, ticks));
    }

    private static double randomAcceleration(RangeSetting setting) {
        double low = setting.getLow();
        double high = setting.getHigh();
        if (high <= low) return low;
        return low + ThreadLocalRandom.current().nextDouble(high - low);
    }

    private static double clamp(double value, double limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private EntityLivingBase findTarget(EntityPlayerSP player) {
        return findTarget(player, player.rotationYaw, player.rotationPitch);
    }

    private EntityLivingBase findTarget(EntityPlayerSP player, float curYaw, float curPitch) {
        double px = player.posX;
        double py = player.posY + player.getEyeHeight();
        double pz = player.posZ;
        float fov = (float) fovSetting.getValue();
        double range = rangeSetting.getValue();

        EntityLivingBase best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (!Targets.canTarget(living)) continue;

            double dx = living.posX - px;
            double dy = (living.posY + living.getEyeHeight()) - py;
            double dz = living.posZ - pz;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            if (horizontal < 0.01D && Math.abs(dy) < 0.01D) continue;
            if (Math.sqrt(horizontal * horizontal + dy * dy) > range) continue;

            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
            float dYaw = Math.abs(wrapDegrees(yaw - curYaw));
            float dPitch = Math.abs(pitch - curPitch);
            if (dYaw > fov || dPitch > fov) continue;

            if (wallCheckSetting.getValue()) {
                Vec3 eyes = new Vec3(px, py, pz);
                Vec3 aim = new Vec3(living.posX,
                        living.posY + living.getEyeHeight() * 0.9D, living.posZ);
                if (mc.theWorld.rayTraceBlocks(eyes, aim, false, true, false) != null) continue;
            }

            double score = dYaw + dPitch + horizontal * 0.01D;
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    /** The target the assist is aiming at, or null when it has none. */
    public EntityLivingBase getTarget() {
        return target;
    }

    private boolean auraEnabled() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return false;
        if (aura == null) aura = TwoCrit.INSTANCE.moduleManager.getModule("Aura");
        return aura != null && aura.isEnabled();
    }

    /** Normalises an angle to [-180, 180) so target selection takes the short way around. */
    private float wrapDegrees(float degrees) {
        float d = degrees % 360.0F;
        if (d >= 180.0F) d -= 360.0F;
        if (d < -180.0F) d += 360.0F;
        return d;
    }

    /** Silent: one per-tick aim through the packet layer, leaving the camera alone. */
    private void applySilentAim(EntityPlayerSP player) {
        if (mc.theWorld == null || mc.currentScreen != null || player.isDead
                || mc.getRenderViewEntity() != player || auraEnabled()) {
            target = null;
            resetSilentAim();
            return;
        }
        if (onClickSetting.getValue() && !mc.gameSettings.keyBindAttack.isKeyDown()) {
            target = null;
            resetSilentAim();
            return;
        }

        if (!isCurvesSmoothing()) silentCurvesActive = false;

        if (!silentAimInitialised) {
            // Start from the rotation the server already holds, so the first look is a turn
            // rather than a jump from the camera.
            silentYaw = RotationManager.hasServerRotation()
                    ? RotationManager.serverYaw() : player.rotationYaw;
            silentPitch = RotationManager.hasServerRotation()
                    ? RotationManager.serverPitch() : player.rotationPitch;
            silentYaw = MathHelper.wrapAngleTo180_float(silentYaw);
            silentPitch = MathHelper.clamp_float(silentPitch, -90.0F, 90.0F);
            silentAimInitialised = true;
        }

        target = findTarget(player, silentYaw, silentPitch);
        if (target == null) {
            resetSilentAim();
            return;
        }

        float[] rotations = rotationsTo(target, player, 1.0F);
        float yawDelta = MathHelper.wrapAngleTo180_float(rotations[0] - silentYaw);
        float pitchDelta = rotations[1] - silentPitch;
        if (Math.abs(yawDelta) < 0.2F && Math.abs(pitchDelta) < 0.2F) {
            // Keep the packet on the target even when the step would be invisible.
            silentSpeeds[0] = 0.0D;
            silentSpeeds[1] = 0.0D;
            requestSilentAim();
            return;
        }

        if (isCurvesSmoothing() && !silentCurvesActive) {
            silentCurves.reset(silentYaw, silentPitch);
            silentCurvesActive = true;
        }
        double[] assist = assistStep(yawDelta, pitchDelta, 1.0F, silentSpeeds,
                silentYaw, silentPitch, silentCurves);
        silentYaw = MathHelper.wrapAngleTo180_float(silentYaw + (float) assist[0]);
        silentPitch = MathHelper.clamp_float(silentPitch + (float) assist[1], -90.0F, 90.0F);
        requestSilentAim();
    }

    /**
     * Hands the silent aim to the shared arbiter. If a placement or a hit already owns the
     * tick, drop the local aim so the next attempt starts from the rotation the server kept
     * instead of snapping to an angle that was never sent.
     */
    private void requestSilentAim() {
        if (!RotationManager.request("AimAssist", CombatArbiter.PRIORITY_ASSIST,
                silentYaw, silentPitch, true)) {
            silentAimInitialised = false;
            silentCurvesActive = false;
        }
    }

    private float[] rotationsTo(EntityLivingBase target, EntityPlayerSP player,
                                float partialTicks) {
        Vec3 eyes = player.getPositionEyes(partialTicks);
        Vec3 point = new Vec3(
                target.lastTickPosX + (target.posX - target.lastTickPosX) * partialTicks,
                target.lastTickPosY + (target.posY - target.lastTickPosY) * partialTicks
                        + target.getEyeHeight(),
                target.lastTickPosZ + (target.posZ - target.lastTickPosZ) * partialTicks);
        float[] rotations = RotationUtil.getRotations(point, eyes);
        rotations[1] = MathHelper.clamp_float(rotations[1], -90.0F, 90.0F);
        return rotations;
    }

    private boolean isSilent() {
        return MODE_SILENT.equals(rotationSetting.getValue());
    }

    private boolean isCurvesSmoothing() {
        return RotationUtil.SMOOTHING_CURVES.equals(smoothingSetting.getValue());
    }

    private void resetAssistMotion() {
        cameraSpeeds[0] = 0.0D;
        cameraSpeeds[1] = 0.0D;
        silentSpeeds[0] = 0.0D;
        silentSpeeds[1] = 0.0D;
        cameraCurvesActive = false;
        silentCurvesActive = false;
        lastFrameNanos = 0L;
    }

    private void resetSilentAim() {
        silentAimInitialised = false;
        silentSpeeds[0] = 0.0D;
        silentSpeeds[1] = 0.0D;
        silentCurvesActive = false;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == horizontalSpeedSetting || setting == verticalSpeedSetting) {
            return RotationUtil.SMOOTHING_LINEAR.equals(smoothingSetting.getValue());
        }
        if (setting == yawAccelerationSetting || setting == pitchAccelerationSetting) {
            return RotationUtil.SMOOTHING_ACCELERATION.equals(smoothingSetting.getValue());
        }
        return true;
    }

    private void reset() {
        target = null;
        resetSilentAim();
        resetAssistMotion();
    }

    @Override
    public void onEnable() {
        reset();
        syncCamera();
    }

    @Override
    public void onDisable() {
        reset();
        LockViewCamera.release(camera);
    }
}
