package com.twocrit.util;

import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * The chams silhouette, shared by ESP and the damage-number hit ghost.
 *
 * <p>Both draw the player's own model in one flat colour through walls. ESP poses it from the
 * live animation state every frame; the hit ghost stores a pose once and replays it, so the
 * silhouette stays where the damage landed instead of following the player.</p>
 */
public final class ChamsRenderer {

    private ChamsRenderer() {
    }

    /** Draws the player's model with the pose interpolated from its current animation. */
    public static void renderLive(EntityPlayer player, ModelBase model,
                                  double x, double y, double z,
                                  float partialTicks, int color) {
        if (player == null || model == null) return;

        boolean shouldSit = player.isRiding()
                && player.ridingEntity != null && player.ridingEntity.shouldRiderSit();
        model.isRiding = shouldSit;
        model.isChild = player.isChild();

        float bodyYaw = interpolateRotation(player.prevRenderYawOffset,
                player.renderYawOffset, partialTicks);
        float headYaw = interpolateRotation(player.prevRotationYawHead,
                player.rotationYawHead, partialTicks);
        float netHeadYaw = headYaw - bodyYaw;

        if (shouldSit && player.ridingEntity instanceof EntityLivingBase) {
            EntityLivingBase mount = (EntityLivingBase) player.ridingEntity;
            bodyYaw = interpolateRotation(mount.prevRenderYawOffset,
                    mount.renderYawOffset, partialTicks);
            netHeadYaw = headYaw - bodyYaw;
            float clamped = MathHelper.wrapAngleTo180_float(netHeadYaw);
            if (clamped < -85.0F) clamped = -85.0F;
            if (clamped >= 85.0F) clamped = 85.0F;
            bodyYaw = headYaw - clamped;
            if (clamped * clamped > 2500.0F) bodyYaw += clamped * 0.2F;
        }

        float headPitch = player.prevRotationPitch
                + (player.rotationPitch - player.prevRotationPitch) * partialTicks;
        float ageInTicks = (float) player.ticksExisted + partialTicks;
        float limbSwingAmount = player.prevLimbSwingAmount
                + (player.limbSwingAmount - player.prevLimbSwingAmount) * partialTicks;
        float limbSwing = player.limbSwing - player.limbSwingAmount * (1.0F - partialTicks);

        if (player.isChild()) limbSwing *= 3.0F;
        if (limbSwingAmount > 1.0F) limbSwingAmount = 1.0F;

        renderPose(player, model, x, y, z, bodyYaw, netHeadYaw, headPitch,
                limbSwing, limbSwingAmount, ageInTicks,
                player.getSwingProgress(partialTicks), partialTicks, color);
    }

    /**
     * Draws one pose exactly as given. The alpha in {@code color} fades the silhouette, which
     * is how the damage ghost disappears; a fully opaque colour keeps ESP's flat look.
     */
    public static void renderPose(EntityPlayer player, ModelBase model,
                                  double x, double y, double z,
                                  float bodyYaw, float netHeadYaw, float headPitch,
                                  float limbSwing, float limbSwingAmount, float ageInTicks,
                                  float swingProgress, float partialTicks, int color) {
        if (player == null || model == null) return;

        float alpha = ((color >>> 24) & 0xFF) / 255.0F;
        float red = ((color >> 16) & 0xFF) / 255.0F;
        float green = ((color >> 8) & 0xFF) / 255.0F;
        float blue = (color & 0xFF) / 255.0F;

        RenderUtil.GlState state = RenderUtil.saveGlState();
        boolean fog = GL11.glIsEnabled(GL11.GL_FOG);
        boolean rescaleNormal = GL11.glIsEnabled(GL12.GL_RESCALE_NORMAL);

        GlStateManager.pushMatrix();
        try {
            GlStateManager.disableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.disableCull();
            GlStateManager.disableLighting();
            GlStateManager.disableColorMaterial();
            GlStateManager.disableTexture2D();
            if (alpha < 1.0F) {
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,
                        GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            } else {
                GlStateManager.disableBlend();
            }
            GlStateManager.disableFog();
            GlStateManager.color(red, green, blue, alpha);

            // The same model transform RendererLivingEntity and RenderPlayer apply.
            GlStateManager.translate((float) x, (float) y, (float) z);
            GlStateManager.rotate(180.0F - bodyYaw, 0.0F, 1.0F, 0.0F);
            GlStateManager.enableRescaleNormal();
            GlStateManager.scale(-1.0F, -1.0F, 1.0F);
            GlStateManager.scale(0.9375F, 0.9375F, 0.9375F);
            GlStateManager.translate(0.0F, -1.5078125F, 0.0F);

            model.swingProgress = swingProgress;
            model.isRiding = false;
            model.isChild = player.isChild();
            model.setLivingAnimations(player, limbSwing, limbSwingAmount, partialTicks);
            model.setRotationAngles(limbSwing, limbSwingAmount, ageInTicks, netHeadYaw,
                    headPitch, 0.0625F, player);
            model.render(player, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw,
                    headPitch, 0.0625F);
        } finally {
            GlStateManager.popMatrix();
            if (fog) GlStateManager.enableFog();
            else GlStateManager.disableFog();
            if (rescaleNormal) GlStateManager.enableRescaleNormal();
            else GlStateManager.disableRescaleNormal();
            RenderUtil.restoreGlState(state);
        }
    }

    private static float interpolateRotation(float previous, float current, float partialTicks) {
        return previous + partialTicks * MathHelper.wrapAngleTo180_float(current - previous);
    }
}
