package com.twocrit.module.scaffold;

import com.twocrit.module.Scaffold;
import com.twocrit.util.RotationUtil;
import com.twocrit.util.SilentLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Moon Client 4.1.1's ScaffoldWalk rotation state and search.
 *
 * <p>The source keeps a current and a target rotation, steps the current one toward the target
 * by {@code Rotation Speed} degrees a tick, and finds an aim that ray-traces onto the clicked
 * face. The five modes, the spiral table, the backwards and static pitch scans, the economic
 * search, the middle point adjustment and the optional mouse-step snap are the source's.</p>
 */
public final class ScaffoldRotation {

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final float[][] SPIRAL = spiral();

    private final Scaffold scaffold;

    private float yaw;
    private float pitch;
    private float previousYaw;
    private float previousPitch;
    private float targetYaw;
    private float targetPitch;
    private boolean hasTarget;

    public ScaffoldRotation(Scaffold scaffold) {
        this.scaffold = scaffold;
    }

    /**
     * Moon's {@code applyBackRotation}: on enable the server is put on the backwards look at
     * 84 degrees, so the first placement turns back to the block instead of starting on the
     * camera. {@code Back on start} off keeps the camera angles.
     */
    public void reset() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            hasTarget = false;
            return;
        }
        float startYaw = player.rotationYaw;
        float startPitch = player.rotationPitch;
        if (scaffold.getOptions().backOnStart()) {
            startYaw -= 180.0F;
            startPitch = 84.0F;
        }
        yaw = previousYaw = targetYaw = startYaw;
        pitch = previousPitch = targetPitch = startPitch;
        hasTarget = true;
    }

    public boolean hasTarget() {
        return hasTarget;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public float targetYaw() {
        return targetYaw;
    }

    public float targetPitch() {
        return targetPitch;
    }

    public float renderYaw(float partialTicks) {
        return previousYaw + MathHelper.wrapAngleTo180_float(yaw - previousYaw) * partialTicks;
    }

    public float renderPitch(float partialTicks) {
        return previousPitch + (pitch - previousPitch) * partialTicks;
    }

    /** Moves the current aim one tick toward the target, as the source's stepRotation does. */
    public void step(float speed, boolean useSensitivity) {
        previousYaw = yaw;
        previousPitch = pitch;

        float deltaYaw = MathHelper.wrapAngleTo180_float(targetYaw - yaw);
        if (deltaYaw > speed) deltaYaw = speed;
        if (deltaYaw < -speed) deltaYaw = -speed;
        yaw += deltaYaw;

        float deltaPitch = targetPitch - pitch;
        if (deltaPitch > speed) deltaPitch = speed;
        if (deltaPitch < -speed) deltaPitch = -speed;
        pitch = MathHelper.clamp_float(pitch + deltaPitch, -90.0F, 90.0F);

        if (useSensitivity) {
            float[] snapped = RotationUtil.snapToMouse(yaw, pitch, previousYaw, previousPitch);
            yaw = snapped[0];
            pitch = snapped[1];
        }
    }

    /** True when the current aim ray-traces onto the given face. */
    public boolean isLookingAt(BlockPos pos, EnumFacing facing) {
        return isLookingAt(pos, facing, yaw, pitch, 4.5F);
    }

    public static boolean isLookingAt(BlockPos pos, EnumFacing facing, float checkYaw,
                                      float checkPitch, float reach) {
        MovingObjectPosition hit = rayTrace(checkYaw, checkPitch, reach);
        return hit != null && hit.getBlockPos() != null && hit.sideHit != null
                && hit.getBlockPos().equals(pos) && hit.sideHit == facing;
    }

    /** Moon's {@code computeRotations}: finds an aim on the chosen mode and sets it as target. */
    public void compute(BlockPos pos, EnumFacing facing) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || pos == null || facing == null) return;

        Vec3 eyes = player.getPositionEyes(1.0F);
        float offsetY = facing.getFrontOffsetY() * 0.5F + 0.5F;
        Vec3 hit = new Vec3(pos.getX() + 0.5D + facing.getFrontOffsetX() * 0.5D,
                pos.getY() + offsetY,
                pos.getZ() + 0.5D + facing.getFrontOffsetZ() * 0.5D);
        if (scaffold.getOptions().middlePoint()) eyes = alignHitVec(facing, eyes, hit);

        float[] base = RotationUtil.getRotations(hit, eyes);
        setTarget(base[0], base[1]);

        float currentYaw = yaw;
        float currentPitch = pitch;
        float cameraYaw = SilentLook.cameraYaw();
        String mode = scaffold.getOptions().rotationMode();

        if (ScaffoldSettings.ROTATION_BRUTEFORCE.equals(mode)) {
            findSpiral(pos, facing, currentYaw, currentPitch);
        } else if (ScaffoldSettings.ROTATION_BACKWARDS.equals(mode)) {
            targetYaw = cameraYaw - 180.0F;
            scanPitch(pos, facing, targetYaw);
        } else if (ScaffoldSettings.ROTATION_STATIC.equals(mode)) {
            float forward = 0.0F;
            float strafe = 0.0F;
            if (mc.gameSettings.keyBindForward.isKeyDown()) forward = 1.0F;
            if (mc.gameSettings.keyBindBack.isKeyDown()) forward--;
            if (mc.gameSettings.keyBindLeft.isKeyDown()) strafe = 1.0F;
            if (mc.gameSettings.keyBindRight.isKeyDown()) strafe--;
            float calculatedYaw = cameraYaw
                    - 180.0F * (forward == 0.0F ? 1.0F : Math.max(forward, 0.0F))
                    + 90.0F * strafe / (forward != 0.0F ? 2.0F * forward : 1.0F);
            float normalizedYaw = cameraYaw % 360.0F;
            float yawDiff = MathHelper.wrapAngleTo180_float(normalizedYaw - calculatedYaw);
            targetYaw = cameraYaw + yawDiff;
            scanPitch(pos, facing, targetYaw);
        } else if (ScaffoldSettings.ROTATION_ECONOMIC.equals(mode)) {
            economic(pos, facing, currentYaw, currentPitch);
        }

        if (scaffold.getOptions().onlyRotateIfRequired()
                && isLookingAt(pos, facing, yaw, pitch, 4.5F)) {
            setTarget(yaw, pitch);
        }
    }

    private void findSpiral(BlockPos pos, EnumFacing facing, float baseYaw, float basePitch) {
        for (float[] offset : SPIRAL) {
            float testYaw = baseYaw + offset[0];
            float testPitch = MathHelper.clamp_float(basePitch + offset[1], -90.0F, 90.0F);
            if (isLookingAt(pos, facing, testYaw, testPitch, 4.5F)) {
                setTarget(testYaw, testPitch);
                break;
            }
        }
    }

    /** The backwards and static modes scan the pitch from 65 to 84 degrees. */
    private void scanPitch(BlockPos pos, EnumFacing facing, float scanYaw) {
        for (float scan = 65.0F; scan <= 84.0F; scan += 0.005F) {
            if (isLookingAt(pos, facing, scanYaw, scan, 4.5F)) {
                setTarget(scanYaw, scan);
                break;
            }
        }
    }

    private void economic(BlockPos pos, EnumFacing facing, float baseYaw, float basePitch) {
        float player = SilentLook.cameraYaw();
        float minimumYawDiff = Float.MAX_VALUE;
        float bestYaw = 0.0F;
        boolean foundYaw = false;

        for (float[] offset : SPIRAL) {
            float testYaw = baseYaw + offset[0];
            float testPitch = MathHelper.clamp_float(basePitch + offset[1], -90.0F, 90.0F);
            if (isLookingAt(pos, facing, testYaw, testPitch, 4.5F)) {
                float diff = Math.abs(MathHelper.wrapAngleTo180_float(testYaw - (player - 180.0F)));
                if (diff < minimumYawDiff) {
                    foundYaw = true;
                    bestYaw = testYaw;
                    minimumYawDiff = diff;
                    if (diff <= 1.0F) break;
                }
            }
        }

        if (minimumYawDiff > 5.0F) {
            for (float[] offset : SPIRAL) {
                float testYaw = baseYaw + offset[0];
                float testPitch = MathHelper.clamp_float(basePitch + offset[1], -90.0F, 90.0F);
                if (isLookingAt(pos, facing, testYaw, testPitch, 4.5F)) {
                    float diff = Math.abs(MathHelper.wrapAngleTo180_float(testYaw - baseYaw));
                    if (diff < minimumYawDiff) {
                        foundYaw = true;
                        bestYaw = testYaw;
                        minimumYawDiff = diff;
                        if (diff <= 1.0F) break;
                    }
                }
            }
        }

        if (!foundYaw) return;

        minimumYawDiff = Float.MAX_VALUE;
        float bestPitch = basePitch;
        boolean foundPitch = false;
        for (float[] offset : SPIRAL) {
            float testPitch = MathHelper.clamp_float(basePitch + offset[1], -90.0F, 90.0F);
            MovingObjectPosition hit = rayTrace(bestYaw, testPitch, 4.5F);
            if (hit != null && hit.getBlockPos() != null && hit.sideHit != null
                    && hit.getBlockPos().equals(pos) && hit.sideHit == facing
                    && testPitch < minimumYawDiff) {
                foundPitch = true;
                bestPitch = testPitch;
                minimumYawDiff = testPitch;
                if (testPitch <= 81.0F) break;
            }
        }
        if (foundPitch) setTarget(bestYaw, bestPitch);
    }

    private void setTarget(float newYaw, float newPitch) {
        targetYaw = newYaw;
        targetPitch = MathHelper.clamp_float(newPitch, -90.0F, 90.0F);
        hasTarget = true;
    }

    private static Vec3 alignHitVec(EnumFacing facing, Vec3 eyes, Vec3 hit) {
        double x = eyes.xCoord;
        double z = eyes.zCoord;
        if (Math.abs(hit.zCoord - eyes.zCoord) <= 0.5D
                && facing.getAxis() == EnumFacing.Axis.X) {
            z = hit.zCoord;
        }
        if (Math.abs(hit.xCoord - eyes.xCoord) <= 0.5D
                && facing.getAxis() == EnumFacing.Axis.Z) {
            x = hit.xCoord;
        }
        return new Vec3(x, eyes.yCoord, z);
    }

    public static MovingObjectPosition rayTrace(float traceYaw, float tracePitch, double reach) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return null;
        Vec3 eyes = player.getPositionEyes(1.0F);
        Vec3 look = lookVector(traceYaw, tracePitch);
        Vec3 end = eyes.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach);
        return mc.theWorld.rayTraceBlocks(eyes, end, false);
    }

    private static Vec3 lookVector(float lookYaw, float lookPitch) {
        float cosYaw = MathHelper.cos(-lookYaw * 0.017453292F - (float) Math.PI);
        float sinYaw = MathHelper.sin(-lookYaw * 0.017453292F - (float) Math.PI);
        float cosPitch = -MathHelper.cos(-lookPitch * 0.017453292F);
        float sinPitch = MathHelper.sin(-lookPitch * 0.017453292F);
        return new Vec3(sinYaw * cosPitch, sinPitch, cosYaw * cosPitch);
    }

    private static float[][] spiral() {
        List<float[]> offsets = new ArrayList<float[]>();
        float index = 0.0F;
        for (float radius = 0.0F; radius < 90.0F; radius = MathHelper.sqrt_float(++index)) {
            float angle = (float) (1.61803398875D * Math.PI * 2.0D * index);
            offsets.add(new float[]{MathHelper.sin(angle) * radius,
                    MathHelper.cos(angle) * radius});
        }
        return offsets.toArray(new float[offsets.size()][]);
    }
}
