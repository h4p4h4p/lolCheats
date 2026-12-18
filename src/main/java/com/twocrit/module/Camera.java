package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * Radium's Camera: vanilla hurt shake and the third-person camera clip.
 *
 * <p><b>Hurt Shake</b> keeps vanilla's hurt tilt when on. When off, the player's hurt counter
 * is taken out for each frame so vanilla emits no tilt, then put back before the next tick,
 * the same technique the old HurtCamera used.</p>
 *
 * <p><b>View Clip</b> keeps vanilla's third-person camera clip when off. When on, the camera
 * ignores blocks and stays at the full third-person distance. Forge has no hook before
 * vanilla's clip ray trace, so the clip is undone at {@code CameraSetup}: the unclipped
 * distance is worked out with the same ray trace vanilla uses and the difference is added
 * to the camera offset before the final camera rotations. The front view flips the Z axis,
 * so the sign follows the perspective.</p>
 *
 * <p><b>Smooth</b> eases the rendered camera toward the player's look each frame, without
 * changing the player's real rotation or the look packets sent to the server. X Smooth
 * controls the yaw easing and Y Smooth the pitch easing, from 0 (no smoothing) to 100 (the
 * slowest follow).</p>
 */
public class Camera extends Module {

    private static final String SMOOTH_GROUP = "Smooth";

    private final BooleanSetting hurtShakeSetting = new BooleanSetting("Hurt Shake", true);
    private final BooleanSetting viewClipSetting = new BooleanSetting("View Clip", true);
    private final BooleanSetting smoothSetting = new BooleanSetting("Smooth", false);
    private final SliderSetting xSmoothSetting = new SliderSetting("X Smooth", 30, 0, 100, 1);
    private final SliderSetting ySmoothSetting = new SliderSetting("Y Smooth", 30, 0, 100, 1);

    private final Minecraft mc = Minecraft.getMinecraft();

    private EntityPlayerSP suppressedPlayer;
    private int savedHurtTime = -1;

    private Field thirdPersonDistanceField;
    private Field thirdPersonDistanceTempField;
    private boolean distanceFieldsResolved;

    private Entity smoothEntity;
    private boolean smoothInitialized;
    private float smoothYaw;
    private float smoothPitch;
    private long lastSmoothNanos;

    public Camera() {
        super("Camera", Category.VISUALS);
        smoothSetting.setGroup(SMOOTH_GROUP);
        xSmoothSetting.setGroup(SMOOTH_GROUP);
        ySmoothSetting.setGroup(SMOOTH_GROUP);
        settings.add(hurtShakeSetting);
        settings.add(viewClipSetting);
        settings.add(smoothSetting);
        settings.add(xSmoothSetting);
        settings.add(ySmoothSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            if (isEnabled() && !hurtShakeSetting.getValue()) suppressHurtTime();
            return;
        }
        restoreHurtTime();
    }

    private void suppressHurtTime() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || player.hurtTime <= 0 || savedHurtTime >= 0) return;
        suppressedPlayer = player;
        savedHurtTime = player.hurtTime;
        player.hurtTime = 0;
    }

    private void restoreHurtTime() {
        if (savedHurtTime < 0) return;
        EntityPlayerSP player = suppressedPlayer;
        // Leave the value alone if something else changed it while the frame was drawn.
        if (player != null && player.hurtTime == 0) player.hurtTime = savedHurtTime;
        suppressedPlayer = null;
        savedHurtTime = -1;
    }

    /**
     * Undoes vanilla's third-person clip by adding the clipped distance back at the point
     * where the camera offset has been applied and the final look rotations have not.
     */
    @SubscribeEvent
    public void onCameraSetup(EntityViewRenderEvent.CameraSetup event) {
        if (!isEnabled()) {
            resetSmoothCamera();
            return;
        }
        if (event.renderer != mc.entityRenderer || mc.theWorld == null) return;
        if (smoothSetting.getValue()) {
            applySmoothCamera(event);
        } else {
            resetSmoothCamera();
        }
        if (!viewClipSetting.getValue()) return;
        if (mc.gameSettings.thirdPersonView <= 0 || mc.gameSettings.debugCamEnable) return;
        Entity entity = event.entity;
        if (entity == null) return;
        if (entity instanceof EntityLivingBase && ((EntityLivingBase) entity).isPlayerSleeping()) {
            return;
        }
        resolveDistanceFields();
        if (thirdPersonDistanceField == null || thirdPersonDistanceTempField == null) return;

        float partialTicks = (float) event.renderPartialTicks;
        double distance;
        try {
            float current = thirdPersonDistanceField.getFloat(event.renderer);
            float previous = thirdPersonDistanceTempField.getFloat(event.renderer);
            distance = previous + (current - previous) * partialTicks;
        } catch (Throwable ignored) {
            return;
        }

        float yaw;
        float pitch;
        if (smoothInitialized && smoothEntity == entity) {
            // Use the smoothed camera angles so the clip distance matches the view.
            yaw = smoothYaw - 180.0F;
            pitch = smoothPitch;
        } else {
            yaw = entity.prevRotationYaw
                    + (entity.rotationYaw - entity.prevRotationYaw) * partialTicks;
            pitch = entity.prevRotationPitch
                    + (entity.rotationPitch - entity.prevRotationPitch) * partialTicks;
        }
        if (mc.gameSettings.thirdPersonView == 2) pitch += 180.0F;

        double eyeX = entity.prevPosX + (entity.posX - entity.prevPosX) * partialTicks;
        double eyeY = entity.prevPosY + (entity.posY - entity.prevPosY) * partialTicks
                + entity.getEyeHeight();
        double eyeZ = entity.prevPosZ + (entity.posZ - entity.prevPosZ) * partialTicks;

        double lookX = -MathHelper.sin(yaw / 180.0F * (float) Math.PI)
                * MathHelper.cos(pitch / 180.0F * (float) Math.PI) * distance;
        double lookY = -MathHelper.sin(pitch / 180.0F * (float) Math.PI) * distance;
        double lookZ = MathHelper.cos(yaw / 180.0F * (float) Math.PI)
                * MathHelper.cos(pitch / 180.0F * (float) Math.PI) * distance;

        double clipped = distance;
        for (int i = 0; i < 8; i++) {
            float offsetX = (float) ((i & 1) * 2 - 1) * 0.1F;
            float offsetY = (float) ((i >> 1 & 1) * 2 - 1) * 0.1F;
            float offsetZ = (float) ((i >> 2 & 1) * 2 - 1) * 0.1F;
            MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(
                    new Vec3(eyeX + offsetX, eyeY + offsetY, eyeZ + offsetZ),
                    new Vec3(eyeX - lookX + offsetX + offsetZ,
                            eyeY - lookY + offsetY,
                            eyeZ - lookZ + offsetZ));
            if (hit == null) continue;
            double hitDistance = hit.hitVec.distanceTo(new Vec3(eyeX, eyeY, eyeZ));
            if (hitDistance < clipped) clipped = hitDistance;
        }

        double extra = distance - clipped;
        if (extra <= 1.0E-4D) return;
        float amount = (float) extra;
        GlStateManager.translate(0.0F, 0.0F,
                mc.gameSettings.thirdPersonView == 2 ? amount : -amount);
    }

    /** Eases the rendered camera view toward the player's interpolated look. */
    private void applySmoothCamera(EntityViewRenderEvent.CameraSetup event) {
        Entity entity = event.entity;
        if (entity == null || entity != mc.thePlayer || mc.getRenderViewEntity() != entity
                || mc.gameSettings.debugCamEnable || mc.currentScreen != null) {
            resetSmoothCamera();
            return;
        }
        float targetYaw = MathHelper.wrapAngleTo180_float(event.yaw);
        float targetPitch = MathHelper.clamp_float(event.pitch, -90.0F, 90.0F);
        long now = System.nanoTime();
        if (!smoothInitialized || smoothEntity != entity) {
            smoothInitialized = true;
            smoothEntity = entity;
            smoothYaw = targetYaw;
            smoothPitch = targetPitch;
            lastSmoothNanos = now;
            return;
        }
        double dt = (now - lastSmoothNanos) / 1.0E9D;
        lastSmoothNanos = now;
        if (dt <= 0.0D) dt = 1.0D / 60.0D;
        if (dt > 0.1D) dt = 0.1D;

        double xAmount = xSmoothSetting.getValue() / 100.0D;
        double yAmount = ySmoothSetting.getValue() / 100.0D;
        float alphaX = smoothAlpha(xAmount, dt);
        float alphaY = smoothAlpha(yAmount, dt);

        float yawDelta = MathHelper.wrapAngleTo180_float(targetYaw - smoothYaw);
        if (Math.abs(yawDelta) < 0.001F) {
            smoothYaw = targetYaw;
        } else {
            smoothYaw = MathHelper.wrapAngleTo180_float(smoothYaw + yawDelta * alphaX);
        }
        float pitchDelta = targetPitch - smoothPitch;
        if (Math.abs(pitchDelta) < 0.001F) {
            smoothPitch = targetPitch;
        } else {
            smoothPitch += pitchDelta * alphaY;
        }
        event.yaw = smoothYaw;
        event.pitch = MathHelper.clamp_float(smoothPitch, -90.0F, 90.0F);
    }

    /** Per-frame easing factor; 0 turns smoothing off and 100 follows slowest. */
    private static float smoothAlpha(double amount, double dt) {
        if (amount <= 0.0D) return 1.0F;
        double clamped = Math.min(1.0D, amount);
        double rate = 20.0D * (1.0D - clamped) + 1.0D;
        return (float) (1.0D - Math.exp(-rate * dt));
    }

    private void resetSmoothCamera() {
        smoothInitialized = false;
        smoothEntity = null;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == xSmoothSetting || setting == ySmoothSetting) {
            return smoothSetting.getValue();
        }
        return true;
    }

    private void resolveDistanceFields() {
        if (distanceFieldsResolved) return;
        distanceFieldsResolved = true;
        thirdPersonDistanceField = findField("thirdPersonDistance");
        thirdPersonDistanceTempField = findField("thirdPersonDistanceTemp");
    }

    private static Field findField(String name) {
        // Try the runtime-remapped name first, then the plain MCP name for development jars,
        // the same way Backtrack and Blink resolve vanilla fields.
        try {
            String[] remapped = ObfuscationReflectionHelper.remapFieldNames(
                    EntityRenderer.class.getName(), name);
            Field field = ReflectionHelper.findField(EntityRenderer.class, remapped);
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
        }
        try {
            Field field = ReflectionHelper.findField(EntityRenderer.class, name);
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public void onEnable() {
        resetSmoothCamera();
    }

    @Override
    public void onDisable() {
        restoreHurtTime();
        resetSmoothCamera();
    }
}
