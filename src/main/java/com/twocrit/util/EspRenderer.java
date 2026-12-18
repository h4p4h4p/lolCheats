package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * Shared ESP rendering: matrices, projection, 2D batching and the 3D, Fake2D and Skeleton
 * bodies. ESP, ChestESP and BedESP all go through this class, so a mode is implemented
 * once and cannot drift between modules.
 *
 * <p>The model-view and projection matrices are multiplied once per frame. Projection then
 * reads one matrix instead of applying two, and both ESP modules reuse the matrices captured
 * by the first one that renders in the frame. 2D rectangles are queued in a reusable float
 * array and flushed once by the overlay pass.</p>
 */
public final class EspRenderer {

    public static final String MODE_2D = "2D";
    public static final String MODE_3D = "3D";
    public static final String MODE_FAKE_2D = "Fake 2D";
    public static final String MODE_SKELETON = "Skeleton";
    public static final String MODE_CSGO = "CSGO";
    public static final String MODE_HEAD = "Head";
    public static final String[] MODES = {MODE_2D, MODE_3D, MODE_FAKE_2D, MODE_SKELETON, MODE_CSGO,
            MODE_HEAD};

    private static final int FILL_ALPHA = 90;
    private static final double BOX_PADDING = 0.1D;
    private static final double NEAR_CAMERA_MARGIN = 0.2D;
    private static final int MAX_QUADS = 16384;

    private static final Minecraft mc = Minecraft.getMinecraft();
    /** Reused only for its bone rotations; nothing here is drawn as a model. */
    private static final ModelBiped SKELETON_RIG = new ModelBiped(0.0F);
    private static final float[] modelView = new float[16];
    private static final float[] projection = new float[16];
    /** Projection * model-view, so a point needs one matrix multiply instead of two. */
    private static final float[] mvp = new float[16];
    private static final double[] feetScratch = new double[2];
    private static final double[] headScratch = new double[2];
    private static final double[] cornerScratch = new double[2];
    private static final double[] pointScratch = new double[2];

    private static IntBuffer viewport;
    private static FloatBuffer modelViewBuffer;
    private static FloatBuffer projectionBuffer;
    private static int viewportWidth;
    private static int viewportHeight;
    private static double screenScale = 1.0D;
    private static int lastDisplayWidth = -1;
    private static int lastDisplayHeight = -1;
    private static int lastScaledHeight = -1;

    private static Object frameToken;
    private static boolean matricesReady;
    private static int worldBatchDepth;
    private static boolean worldBatchThroughWalls;

    private EspRenderer() {
    }

    /**
     * Captures the matrices once for this world-render event. ESP, ChestESP and BedESP all call
     * this with the same event object, so the second call reuses the first capture.
     */
    public static boolean beginFrame(Object token) {
        if (token != null && token == frameToken && matricesReady) return true;
        frameToken = token;
        return captureMatricesNow();
    }

    private static boolean captureMatricesNow() {
        matricesReady = false;
        if (modelViewBuffer == null) {
            viewport = BufferUtils.createIntBuffer(16);
            modelViewBuffer = BufferUtils.createFloatBuffer(16);
            projectionBuffer = BufferUtils.createFloatBuffer(16);
        }
        modelViewBuffer.clear();
        projectionBuffer.clear();
        viewport.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelViewBuffer);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projectionBuffer);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        modelViewBuffer.get(modelView);
        projectionBuffer.get(projection);
        viewportWidth = viewport.get(2);
        viewportHeight = viewport.get(3);
        if (viewportWidth <= 0 || viewportHeight <= 0) return false;

        // A GUI Scale change does not resize the window, so the scaled height has to be part
        // of the cache key or 2D boxes and tracers keep the old factor until a resize.
        int scaledHeight = new ScaledResolution(mc).getScaledHeight();
        if (mc.displayWidth != lastDisplayWidth || mc.displayHeight != lastDisplayHeight
                || scaledHeight != lastScaledHeight) {
            lastDisplayWidth = mc.displayWidth;
            lastDisplayHeight = mc.displayHeight;
            lastScaledHeight = scaledHeight;
            screenScale = viewportHeight / (double) scaledHeight;
        }
        if (screenScale <= 0.0D) return false;

        multiply(mvp, projection, modelView);
        matricesReady = true;
        return true;
    }

    /** out = left * right, both column-major 4x4 matrices. */
    private static void multiply(float[] out, float[] left, float[] right) {
        for (int column = 0; column < 4; column++) {
            int c = column << 2;
            for (int row = 0; row < 4; row++) {
                out[c + row] = left[row] * right[c]
                        + left[4 + row] * right[c + 1]
                        + left[8 + row] * right[c + 2]
                        + left[12 + row] * right[c + 3];
            }
        }
    }

    /**
     * Projects the entity's interpolated hitbox. The returned array is {x, y, width, height}
     * in scaled GUI coordinates, ready for the overlay pass.
     */
    public static boolean projectBox(Entity entity, float partialTicks, float[] out) {
        if (out == null || out.length < 4 || entity == null || !matricesReady) return false;
        AxisAlignedBB bb = entity.getEntityBoundingBox();
        double ox = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks
                - entity.posX;
        double oy = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks
                - entity.posY;
        double oz = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks
                - entity.posZ;

        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;
        double midX = (bb.minX + bb.maxX) * 0.5D + ox;
        double midZ = (bb.minZ + bb.maxZ) * 0.5D + oz;

        if (!project(midX - camX, bb.minY + oy - camY, midZ - camZ, feetScratch)) return false;
        if (!project(midX - camX, bb.maxY + oy - camY, midZ - camZ, headScratch)) return false;

        double topDownHead = viewportHeight - headScratch[1];
        double topDownFeet = viewportHeight - feetScratch[1];
        double height = Math.abs(topDownFeet - topDownHead);
        if (height < 2.0D) return false;
        double width = height * 0.5D;

        out[0] = (float) ((feetScratch[0] - width * 0.5D) / screenScale);
        out[1] = (float) (topDownHead / screenScale);
        out[2] = (float) (width / screenScale);
        out[3] = (float) (height / screenScale);
        return true;
    }

    /**
     * Projects all eight corners of an arbitrary world box and returns the enclosing rectangle.
     * BedESP uses this for beds and their merged halves.
     */
    public static boolean projectBox(AxisAlignedBB box, float[] out) {
        if (box == null || out == null || out.length < 4 || !matricesReady) return false;
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;

        // The captured MVP is camera-relative, like the entity overload above. Callers hand
        // over absolute block coordinates, so subtract the camera here; projecting them raw
        // would put 2D block boxes far off screen.
        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;

        // Every corner has to be in front of the camera. A box that straddles it would be
        // enclosed by the far corners and drawn as a rectangle across the whole screen.
        for (int corner = 0; corner < 8; corner++) {
            double x = ((corner & 1) == 0 ? box.minX : box.maxX) - camX;
            double y = ((corner & 2) == 0 ? box.minY : box.maxY) - camY;
            double z = ((corner & 4) == 0 ? box.minZ : box.maxZ) - camZ;
            if (!projectCorner(x, y, z, cornerScratch)) return false;
            if (cornerScratch[0] < minX) minX = cornerScratch[0];
            if (cornerScratch[0] > maxX) maxX = cornerScratch[0];
            if (cornerScratch[1] < minY) minY = cornerScratch[1];
            if (cornerScratch[1] > maxY) maxY = cornerScratch[1];
        }
        double topDownTop = viewportHeight - maxY;
        double topDownBottom = viewportHeight - minY;
        double width = (maxX - minX) / screenScale;
        double height = (topDownBottom - topDownTop) / screenScale;
        if (width < 1.5D || height < 1.5D) return false;

        out[0] = (float) (minX / screenScale);
        out[1] = (float) (topDownTop / screenScale);
        out[2] = (float) width;
        out[3] = (float) height;
        return true;
    }

    /**
     * Projects one world point to scaled GUI coordinates with a top-left origin, using the
           * same camera-relative matrices the box projection reads. PlayerESP and Nametags anchor their
     * labels to points above a player's head.
     */
    public static boolean projectPoint(double worldX, double worldY, double worldZ, float[] out) {
        if (out == null || out.length < 2 || !matricesReady) return false;
        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;
        if (!project(worldX - camX, worldY - camY, worldZ - camZ, pointScratch)) return false;
        out[0] = (float) (pointScratch[0] / screenScale);
        out[1] = (float) ((viewportHeight - pointScratch[1]) / screenScale);
        return true;
    }

    /** Draws one of the world-space modes for an entity. 2D is handled by the overlay pass. */
    public static void renderWorld(Entity entity, String mode, int color, boolean throughWalls,
                                   float partialTicks) {
        renderWorld(entity, mode, color, throughWalls, false, partialTicks);
    }

    /** Same as above, with optional corner-only outlines for Fake2D. */
    public static void renderWorld(Entity entity, String mode, int color, boolean throughWalls,
                                   boolean corners, float partialTicks) {
        renderWorld(entity, mode, color, throughWalls, corners, partialTicks, FILL_ALPHA);
    }

    /**
     * Full world-mode entry point. fillAlpha controls the 3D fill; the outline uses the
     * color's alpha, the style ESP, ChestESP and BedESP share.
     */
    public static void renderWorld(Entity entity, String mode, int color, boolean throughWalls,
                                   boolean corners, float partialTicks, int fillAlpha) {
        renderWorld(entity, mode, color, throughWalls, corners, partialTicks, fillAlpha, true);
    }

    /** Full entry point with independent 3D outline and fill passes. */
    public static void renderWorld(Entity entity, String mode, int color, boolean throughWalls,
                                   boolean corners, float partialTicks, int fillAlpha,
                                   boolean outline) {
        if (entity == null || mode == null) return;
        if (MODE_2D.equals(mode)) return;

        if (MODE_3D.equals(mode)) {
            AxisAlignedBB bb = entity.getEntityBoundingBox();
            double ox = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks
                    - entity.posX;
            double oy = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks
                    - entity.posY;
            double oz = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks
                    - entity.posZ;
            // Only the padded hitbox is ESP's own; the box body is the shared one ChestESP and BedESP
            // draws, so the two 3D styles cannot drift apart.
            renderWorldBox(new AxisAlignedBB(
                    bb.minX + ox - BOX_PADDING, bb.minY + oy - BOX_PADDING,
                    bb.minZ + oz - BOX_PADDING, bb.maxX + ox + BOX_PADDING,
                    bb.maxY + oy + BOX_PADDING, bb.maxZ + oz + BOX_PADDING),
                    MODE_3D, color, throughWalls, false, fillAlpha, outline);
            return;
        }

        if (MODE_FAKE_2D.equals(mode)) {
            double camX = mc.getRenderManager().viewerPosX;
            double camY = mc.getRenderManager().viewerPosY;
            double camZ = mc.getRenderManager().viewerPosZ;
            double x = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks
                    - camX;
            double y = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks
                    - camY;
            double z = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks
                    - camZ;
            beginWorldBatch(throughWalls);
            drawFake2DPlane(x, y + entity.height * 0.5D, z, entity.width, entity.height,
                    color, corners);
            endWorldBatch();
            return;
        }

        if (MODE_SKELETON.equals(mode) && entity instanceof EntityLivingBase) {
            beginWorldBatch(throughWalls);
            drawSkeleton((EntityLivingBase) entity, color, partialTicks);
            endWorldBatch();
        }
    }

    /**
     * Draws an arbitrary world box in 3D or Fake2D. ESP, ChestESP and BedESP use this so every module
     * shares the same geometry and GL setup.
     */
    public static void renderWorldBox(AxisAlignedBB box, String mode, int color,
                                      boolean throughWalls, boolean corners, int fillAlpha) {
        renderWorldBox(box, mode, color, throughWalls, corners, fillAlpha, true);
    }

    /** Same as above, with the 3D outline drawn independently of the fill. */
    public static void renderWorldBox(AxisAlignedBB box, String mode, int color,
                                      boolean throughWalls, boolean corners, int fillAlpha,
                                      boolean outline) {
        if (box == null || mode == null) return;
        if (MODE_3D.equals(mode) && !outline && fillAlpha <= 0) return;
        if (MODE_3D.equals(mode)) {
            double camX = mc.getRenderManager().viewerPosX;
            double camY = mc.getRenderManager().viewerPosY;
            double camZ = mc.getRenderManager().viewerPosZ;
            if (nearCamera(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                    camX, camY, camZ)) {
                return;
            }
            beginWorldBatch(throughWalls);
            drawBox3D(box.minX - camX, box.minY - camY, box.minZ - camZ,
                    box.maxX - camX, box.maxY - camY, box.maxZ - camZ,
                    color, fillAlpha, outline);
            endWorldBatch();
            return;
        }
        if (MODE_FAKE_2D.equals(mode)) {
            double camX = mc.getRenderManager().viewerPosX;
            double camY = mc.getRenderManager().viewerPosY;
            double camZ = mc.getRenderManager().viewerPosZ;
            if (nearCamera(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                    camX, camY, camZ)) {
                return;
            }
            double width = Math.max(box.maxX - box.minX, box.maxZ - box.minZ);
            double height = box.maxY - box.minY;
            beginWorldBatch(throughWalls);
            drawFake2DPlane((box.minX + box.maxX) * 0.5D - camX,
                    (box.minY + box.maxY) * 0.5D - camY,
                    (box.minZ + box.maxZ) * 0.5D - camZ,
                    width, height, color, corners);
            endWorldBatch();
        }
    }

    /** Starts one world-space render pass; nested calls reuse the same GL state. */
    public static void beginWorldBatch(boolean throughWalls) {
        if (worldBatchDepth++ == 0) {
            worldBatchThroughWalls = throughWalls;
            GlStateManager.disableTexture2D();
            GlStateManager.enableBlend();
            GlStateManager.disableCull();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,
                    GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            if (throughWalls) GlStateManager.disableDepth();
        }
    }

    /** Ends the world-space pass and restores the state it changed. */
    public static void endWorldBatch() {
        if (worldBatchDepth == 0) return;
        if (--worldBatchDepth == 0) {
            if (worldBatchThroughWalls) GlStateManager.enableDepth();
            GlStateManager.enableCull();
            GlStateManager.disableBlend();
            GlStateManager.enableTexture2D();
        }
    }

    private static void drawBox3D(double minX, double minY, double minZ,
                                  double maxX, double maxY, double maxZ,
                                  int color, int fillAlpha, boolean outline) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int alpha = (color >>> 24) & 0xFF;
        Tessellator tessellator = Tessellator.getInstance();

        if (fillAlpha > 0) {
            RenderUtil.drawFilledBox(tessellator, minX, minY, minZ, maxX, maxY, maxZ,
                    r, g, b, fillAlpha);
        }
        if (outline) {
            drawOutlinedBox3D(tessellator, minX, minY, minZ, maxX, maxY, maxZ, r, g, b, alpha);
        }
    }

    /** The twelve box edges, drawn without constructing an AxisAlignedBB per frame. */
    private static void drawOutlinedBox3D(Tessellator tessellator,
                                          double minX, double minY, double minZ,
                                          double maxX, double maxY, double maxZ,
                                          int r, int g, int b, int a) {
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);

        line(wr, minX, minY, minZ, maxX, minY, minZ, r, g, b, a);
        line(wr, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, a);
        line(wr, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
        line(wr, minX, minY, maxZ, minX, minY, minZ, r, g, b, a);

        line(wr, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, a);
        line(wr, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, a);
        line(wr, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
        line(wr, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, a);

        line(wr, minX, minY, minZ, minX, maxY, minZ, r, g, b, a);
        line(wr, maxX, minY, minZ, maxX, maxY, minZ, r, g, b, a);
        line(wr, maxX, minY, maxZ, maxX, maxY, maxZ, r, g, b, a);
        line(wr, minX, minY, maxZ, minX, maxY, maxZ, r, g, b, a);

        tessellator.draw();
    }

    /**
     * A flat rectangle on a camera-facing plane. This is Fake2D: it stays in world space and
     * turns with the camera, unlike the screen-projected 2D mode.
     */
    private static void drawFake2DPlane(double x, double y, double z, double width, double height,
                                        int color, boolean corners) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int alpha = (color >>> 24) & 0xFF;

        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, z);
        GlStateManager.rotate(-mc.getRenderManager().playerViewY, 0.0F, 1.0F, 0.0F);

        float halfWidth = (float) width * 0.5F + 0.1F;
        float halfHeight = (float) height * 0.5F + 0.1F;
        GL11.glLineWidth(1.5F);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        if (corners) {
            float cornerLength = Math.min(0.25F,
                    Math.max(0.05F, Math.min(halfWidth, halfHeight) * 0.25F));
            float lengthX = Math.min(halfWidth, cornerLength);
            float lengthY = Math.min(halfHeight, cornerLength);

            wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            line(wr, -halfWidth, -halfHeight, 0.0D,
                    -halfWidth + lengthX, -halfHeight, 0.0D, r, g, b, alpha);
            line(wr, -halfWidth, -halfHeight, 0.0D,
                    -halfWidth, -halfHeight + lengthY, 0.0D, r, g, b, alpha);
            line(wr, halfWidth, -halfHeight, 0.0D,
                    halfWidth - lengthX, -halfHeight, 0.0D, r, g, b, alpha);
            line(wr, halfWidth, -halfHeight, 0.0D,
                    halfWidth, -halfHeight + lengthY, 0.0D, r, g, b, alpha);
            line(wr, -halfWidth, halfHeight, 0.0D,
                    -halfWidth + lengthX, halfHeight, 0.0D, r, g, b, alpha);
            line(wr, -halfWidth, halfHeight, 0.0D,
                    -halfWidth, halfHeight - lengthY, 0.0D, r, g, b, alpha);
            line(wr, halfWidth, halfHeight, 0.0D,
                    halfWidth - lengthX, halfHeight, 0.0D, r, g, b, alpha);
            line(wr, halfWidth, halfHeight, 0.0D,
                    halfWidth, halfHeight - lengthY, 0.0D, r, g, b, alpha);
        } else {
            wr.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
            vertex(wr, -halfWidth, -halfHeight, 0.0D, r, g, b, alpha);
            vertex(wr, halfWidth, -halfHeight, 0.0D, r, g, b, alpha);
            vertex(wr, halfWidth, halfHeight, 0.0D, r, g, b, alpha);
            vertex(wr, -halfWidth, halfHeight, 0.0D, r, g, b, alpha);
        }
        tessellator.draw();
        GL11.glLineWidth(1.0F);
        GlStateManager.popMatrix();
    }

    /**
     * A skeleton posed by the same biped rig the player model uses. Limb swing, sneaking,
     * riding, arm swings and head look all come from the player's interpolated state, then
     * the bones are transformed with the player renderer's exact model transform.
     */
    private static void drawSkeleton(EntityLivingBase living, int color, float partialTicks) {
        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;
        double x = living.lastTickPosX + (living.posX - living.lastTickPosX) * partialTicks
                - camX;
        double y = living.lastTickPosY + (living.posY - living.lastTickPosY) * partialTicks
                - camY;
        double z = living.lastTickPosZ + (living.posZ - living.lastTickPosZ) * partialTicks
                - camZ;

        boolean shouldSit = living.isRiding()
                && living.ridingEntity != null && living.ridingEntity.shouldRiderSit();
        float bodyYaw = interpolateRotation(living.prevRenderYawOffset,
                living.renderYawOffset, partialTicks);
        float headYaw = interpolateRotation(living.prevRotationYawHead,
                living.rotationYawHead, partialTicks);
        float netHeadYaw = headYaw - bodyYaw;

        if (shouldSit && living.ridingEntity instanceof EntityLivingBase) {
            EntityLivingBase mount = (EntityLivingBase) living.ridingEntity;
            bodyYaw = interpolateRotation(mount.prevRenderYawOffset,
                    mount.renderYawOffset, partialTicks);
            netHeadYaw = headYaw - bodyYaw;
            float clamped = MathHelper.wrapAngleTo180_float(netHeadYaw);
            if (clamped < -85.0F) clamped = -85.0F;
            if (clamped >= 85.0F) clamped = 85.0F;
            bodyYaw = headYaw - clamped;
            if (clamped * clamped > 2500.0F) bodyYaw += clamped * 0.2F;
        }

        float headPitch = living.prevRotationPitch
                + (living.rotationPitch - living.prevRotationPitch) * partialTicks;
        float ageInTicks = (float) living.ticksExisted + partialTicks;
        float limbSwingAmount = living.prevLimbSwingAmount
                + (living.limbSwingAmount - living.prevLimbSwingAmount) * partialTicks;
        float limbSwing = living.limbSwing - living.limbSwingAmount * (1.0F - partialTicks);
        if (living.isChild()) limbSwing *= 3.0F;
        if (limbSwingAmount > 1.0F) limbSwingAmount = 1.0F;

        poseSkeletonRig(living, partialTicks, shouldSit, limbSwing, limbSwingAmount,
                ageInTicks, netHeadYaw, headPitch);

        double renderY = y;
        // RenderPlayer lowers a sneaking body by 1/8 block before the model is drawn.
        if (living.isSneaking() && !(living instanceof EntityPlayerSP)) renderY -= 0.125D;

        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int alpha = (color >>> 24) & 0xFF;

        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.5F);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate((float) x, (float) renderY, (float) z);
            GlStateManager.rotate(180.0F - bodyYaw, 0.0F, 1.0F, 0.0F);
            GlStateManager.scale(-1.0F, -1.0F, 1.0F);
            GlStateManager.scale(0.9375F, 0.9375F, 0.9375F);
            GlStateManager.translate(0.0F, -1.5078125F, 0.0F);
            if (living.isSneaking()) GlStateManager.translate(0.0F, 0.2F, 0.0F);
            GlStateManager.scale(0.0625F, 0.0625F, 0.0625F);

            Tessellator tessellator = Tessellator.getInstance();
            WorldRenderer wr = tessellator.getWorldRenderer();
            double[] start = new double[3];
            double[] end = new double[3];
            wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);

            bone(wr, SKELETON_RIG.bipedBody, 0, 0, 0, 0, 12, 0, r, g, b, alpha, start, end);
            bone(wr, SKELETON_RIG.bipedRightLeg, 0, 0, 0, 0, 12, 0,
                    r, g, b, alpha, start, end);
            bone(wr, SKELETON_RIG.bipedLeftLeg, 0, 0, 0, 0, 12, 0,
                    r, g, b, alpha, start, end);
            bone(wr, SKELETON_RIG.bipedRightArm, 0, 0, 0, 0, 10, 0,
                    r, g, b, alpha, start, end);
            bone(wr, SKELETON_RIG.bipedLeftArm, 0, 0, 0, 0, 10, 0,
                    r, g, b, alpha, start, end);
            bone(wr, SKELETON_RIG.bipedHead, 0, 0, 0, 0, -8, 0,
                    r, g, b, alpha, start, end);
            bone(wr, SKELETON_RIG.bipedHead, 0, -4, 0, 0, -4, -4,
                    r, g, b, alpha, start, end);

            point(SKELETON_RIG.bipedRightLeg, 0, 0, 0, start);
            point(SKELETON_RIG.bipedLeftLeg, 0, 0, 0, end);
            line(wr, start[0], start[1], start[2], end[0], end[1], end[2], r, g, b, alpha);
            point(SKELETON_RIG.bipedRightArm, 0, 0, 0, start);
            point(SKELETON_RIG.bipedLeftArm, 0, 0, 0, end);
            line(wr, start[0], start[1], start[2], end[0], end[1], end[2], r, g, b, alpha);
            tessellator.draw();
        } finally {
            GlStateManager.popMatrix();
            GL11.glDisable(GL11.GL_LINE_SMOOTH);
            GL11.glLineWidth(1.0F);
        }
    }

    /** Poses the shared biped rig exactly as the living renderer would for this entity. */
    private static void poseSkeletonRig(EntityLivingBase living, float partialTicks, boolean shouldSit,
                                        float limbSwing, float limbSwingAmount, float ageInTicks,
                                        float netHeadYaw, float headPitch) {
        SKELETON_RIG.isSneak = living.isSneaking();
        SKELETON_RIG.isRiding = shouldSit;
        SKELETON_RIG.isChild = living.isChild();
        SKELETON_RIG.swingProgress = living.getSwingProgress(partialTicks);
        SKELETON_RIG.heldItemLeft = 0;
        SKELETON_RIG.heldItemRight = 0;
        SKELETON_RIG.aimedBow = false;

        if (living instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) living;
            ItemStack held = player.inventory.getCurrentItem();
            if (held != null) {
                SKELETON_RIG.heldItemRight = 1;
                if (player.getItemInUseCount() > 0) {
                    EnumAction action = held.getItemUseAction();
                    if (action == EnumAction.BLOCK) SKELETON_RIG.heldItemRight = 3;
                    else if (action == EnumAction.BOW) SKELETON_RIG.aimedBow = true;
                }
            }
        }

        SKELETON_RIG.setRotationAngles(limbSwing, limbSwingAmount, ageInTicks,
                netHeadYaw, headPitch, 0.0625F, living);
    }

    /** Writes the transform of a local point on a model part into {@code out}. */
    private static void point(ModelRenderer part, double x, double y, double z, double[] out) {
        double cos = Math.cos(part.rotateAngleX);
        double sin = Math.sin(part.rotateAngleX);
        double ny = y * cos - z * sin;
        double nz = y * sin + z * cos;
        y = ny;
        z = nz;

        cos = Math.cos(part.rotateAngleY);
        sin = Math.sin(part.rotateAngleY);
        double nx = x * cos + z * sin;
        nz = -x * sin + z * cos;
        x = nx;
        z = nz;

        cos = Math.cos(part.rotateAngleZ);
        sin = Math.sin(part.rotateAngleZ);
        nx = x * cos - y * sin;
        ny = x * sin + y * cos;

        out[0] = part.offsetX + part.rotationPointX + nx;
        out[1] = part.offsetY + part.rotationPointY + ny;
        out[2] = part.offsetZ + part.rotationPointZ + z;
    }

    /** Draws one bone between two local points on the same model part. */
    private static void bone(WorldRenderer wr, ModelRenderer part,
                             double x1, double y1, double z1,
                             double x2, double y2, double z2,
                             int r, int g, int b, int a, double[] start, double[] end) {
        point(part, x1, y1, z1, start);
        point(part, x2, y2, z2, end);
        line(wr, start[0], start[1], start[2], end[0], end[1], end[2], r, g, b, a);
    }

    private static float interpolateRotation(float previous, float current, float partialTicks) {
        return previous + partialTicks * MathHelper.wrapAngleTo180_float(current - previous);
    }

    private static boolean project(double x, double y, double z, double[] out) {
        double clipX = mvp[0] * x + mvp[4] * y + mvp[8] * z + mvp[12];
        double clipY = mvp[1] * x + mvp[5] * y + mvp[9] * z + mvp[13];
        double clipZ = mvp[2] * x + mvp[6] * y + mvp[10] * z + mvp[14];
        double clipW = mvp[3] * x + mvp[7] * y + mvp[11] * z + mvp[15];

        if (clipW <= 0.0D) return false;
        double invW = 1.0D / clipW;
        double ndcX = clipX * invW;
        double ndcY = clipY * invW;
        double ndcZ = clipZ * invW;
        if (ndcX < -1.5D || ndcX > 1.5D) return false;
        if (ndcY < -1.5D || ndcY > 1.5D) return false;
        if (ndcZ < -1.0D || ndcZ > 1.0D) return false;

        out[0] = (ndcX + 1.0D) * 0.5D * viewportWidth;
        out[1] = (ndcY + 1.0D) * 0.5D * viewportHeight;
        return true;
    }

    private static boolean projectCorner(double x, double y, double z, double[] out) {
        double clipX = mvp[0] * x + mvp[4] * y + mvp[8] * z + mvp[12];
        double clipY = mvp[1] * x + mvp[5] * y + mvp[9] * z + mvp[13];
        double clipW = mvp[3] * x + mvp[7] * y + mvp[11] * z + mvp[15];

        if (clipW <= 0.0D) return false;
        double invW = 1.0D / clipW;
        double ndcX = clipX * invW;
        double ndcY = clipY * invW;
        if (ndcX < -20.0D || ndcX > 20.0D) return false;
        if (ndcY < -20.0D || ndcY > 20.0D) return false;

        out[0] = (ndcX + 1.0D) * 0.5D * viewportWidth;
        out[1] = (ndcY + 1.0D) * 0.5D * viewportHeight;
        return true;
    }

    private static boolean nearCamera(double minX, double minY, double minZ,
                                      double maxX, double maxY, double maxZ,
                                      double camX, double camY, double camZ) {
        double dx = Math.max(Math.max(minX - camX, 0.0D), Math.max(camX - maxX, 0.0D));
        double dy = Math.max(Math.max(minY - camY, 0.0D), Math.max(camY - maxY, 0.0D));
        double dz = Math.max(Math.max(minZ - camZ, 0.0D), Math.max(camZ - maxZ, 0.0D));
        return dx * dx + dy * dy + dz * dz < NEAR_CAMERA_MARGIN * NEAR_CAMERA_MARGIN;
    }

    private static void line(WorldRenderer wr, double x1, double y1, double z1,
                             double x2, double y2, double z2, int r, int g, int b, int a) {
        vertex(wr, x1, y1, z1, r, g, b, a);
        vertex(wr, x2, y2, z2, r, g, b, a);
    }

    private static void vertex(WorldRenderer wr, double x, double y, double z,
                               int r, int g, int b, int a) {
        wr.pos(x, y, z).color(r, g, b, a).endVertex();
    }

    /**
     * Reusable 2D rectangle batch. Each rect is four floats: x, y, width, height. The array
     * grows only when the busiest frame needs it and is never reallocated per frame.
     */
    public static final class RectBatch {

        private float[] quads = new float[512];
        private int count;

        public void reset() {
            count = 0;
        }

        public int size() {
            return count;
        }

        public boolean addBox(float x, float y, float w, float h, boolean corners) {
            if (w <= 0.0F || h <= 0.0F) return false;
            if (corners) {
                if (!ensureRoom(8)) return false;
                float length = Math.max(2.0F, Math.min(h / 12.0F, 4.0F));
                add(x, y, length, 1.0F);
                add(x, y, 1.0F, length);
                add(x + w - length, y, length, 1.0F);
                add(x + w - 1.0F, y, 1.0F, length);
                add(x, y + h - 1.0F, length, 1.0F);
                add(x, y + h - length, 1.0F, length);
                add(x + w - length, y + h - 1.0F, length, 1.0F);
                add(x + w - 1.0F, y + h - length, 1.0F, length);
            } else {
                if (!ensureRoom(4)) return false;
                add(x, y, w, 1.0F);
                add(x, y + h - 1.0F, w, 1.0F);
                add(x, y, 1.0F, h);
                add(x + w - 1.0F, y, 1.0F, h);
            }
            return true;
        }

        private boolean ensureRoom(int quadsToAdd) {
            if ((count + quadsToAdd) * 4 > quads.length) {
                int needed = (count + quadsToAdd) * 4;
                if (needed > MAX_QUADS * 4) return false;
                quads = Arrays.copyOf(quads, Math.max(needed, quads.length * 2));
            }
            return true;
        }

        private void add(float x, float y, float w, float h) {
            int offset = count << 2;
            quads[offset] = x;
            quads[offset + 1] = y;
            quads[offset + 2] = w;
            quads[offset + 3] = h;
            count++;
        }

        public void draw(int color) {
            if (count > 0) RenderUtil.drawBatchedRects(quads, count, color);
        }
    }
}
