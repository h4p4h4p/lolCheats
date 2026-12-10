package com.twocrit.module.builder;

import com.twocrit.module.Builder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;

/** Shared state and movement helpers for Bed Defense, Block In and Head Hitter. */
public abstract class BuilderFeature {

    protected final Minecraft mc = Minecraft.getMinecraft();
    protected final Builder builder;

    protected BuilderFeature(Builder builder) {
        this.builder = builder;
    }

    /** Called once when the module is enabled or the selected feature changes. */
    public void activate() {
    }

    /** Called every client tick, before the placer solves the target. */
    public abstract void update();

    /** Called when the module is disabled or the feature changes. */
    public void reset() {
        builder.placer().clearTarget();
    }

    /** Lets the feature shape this tick's movement input before vanilla samples it. */
    public void applyMovement(MovementInput input) {
    }

    public abstract String status();

    protected void setTarget(BuildTarget target) {
        builder.placer().setTarget(target);
    }

    protected void clearTarget() {
        builder.placer().clearTarget();
    }

    protected boolean centered(BlockPos anchor) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || anchor == null) return false;
        return player.posX >= anchor.getX() + 0.3D && player.posX <= anchor.getX() + 0.7D
                && player.posZ >= anchor.getZ() + 0.3D && player.posZ <= anchor.getZ() + 0.7D;
    }

    /**
     * Turns the keys toward a point, the same forward/strafe split OpenAdjust's movement
     * optimization uses. The wrapper still samples the delegate first, so jump and sneak are
     * whatever the player pressed.
     */
    protected void steer(MovementInput input, Vec3 target) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || target == null) return;
        Vec3 origin = player.getPositionVector();
        float yaw = com.twocrit.util.RotationUtil.getRotations(target, origin)[0];
        float difference = MathHelper.wrapAngleTo180_float(yaw - player.rotationYaw);
        input.moveForward = Math.abs(difference) < 45.5F ? 1.0F
                : Math.abs(difference) > 134.5F ? -1.0F : 0.0F;
        input.moveStrafe = 0.0F;
        if (Math.abs(MathHelper.wrapAngleTo180_float(difference + 90.0F)) < 45.5F) {
            input.moveStrafe = 1.0F;
        } else if (Math.abs(MathHelper.wrapAngleTo180_float(difference - 90.0F)) < 45.5F) {
            input.moveStrafe = -1.0F;
        }
    }

    protected boolean canJumpInPlace() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return false;
        return mc.theWorld.getCollidingBoundingBoxes(player,
                player.getEntityBoundingBox().offset(0.0D, 0.42D, 0.0D)).isEmpty();
    }
}
