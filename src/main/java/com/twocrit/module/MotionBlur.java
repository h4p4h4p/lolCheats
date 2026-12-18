package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Frame-accumulation motion blur, ported from Brutality's Motion Blur.
 *
 * <p>The trail is blended into the world framebuffer at {@link RenderWorldLastEvent}, while
 * the world is still the only thing in that buffer. The combined world is copied into a
 * texture for the next frame, so a moving camera or entity leaves a trail. The blend factor
 * falls with the time between frames, so the trail fades at the same speed at any frame rate.</p>
 *
 * <p>The hand is drawn after the trail, and the HUD and every screen are drawn after the world
 * framebuffer is composited to the screen. None of them are in the copied frame or under the
 * trail, so the effect only changes the world.</p>
 *
 * <p>The blend is skipped after a world, camera entity or third-person change, after a jump of
 * more than eight blocks, and on the first frame.</p>
 */
public class MotionBlur extends Module {

    private static final long BLEND_WINDOW_NANOS = 250_000_000L;
    private static final double FRAME_NANOS = 16_666_666.0;
    private static final double TELEPORT_DISTANCE_SQ = 64.0;

    private final SliderSetting strengthSetting = new SliderSetting("Strength", 50, 1, 90, 1);
    private final BooleanSetting onlyWhileMovingSetting =
            new BooleanSetting("Only While Moving", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final FloatBuffer projectionBuffer = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer modelViewBuffer = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewportBuffer = BufferUtils.createIntBuffer(16);

    private int textureId = -1;
    private int textureWidth;
    private int textureHeight;
    private boolean hasFrame;
    private long lastFrameAt;
    private World lastWorld;
    private Entity lastView;
    private int lastThirdPersonView = -1;
    private double lastX;
    private double lastY;
    private double lastZ;
    private float lastYaw;
    private float lastPitch;

    public MotionBlur() {
        super("MotionBlur", Category.VISUALS);
        settings.add(strengthSetting);
        settings.add(onlyWhileMovingSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (!isEnabled()) {
            invalidate();
            return;
        }
        if (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) {
            invalidate();
            return;
        }

        Entity view = mc.getRenderViewEntity();
        if (view == null) view = mc.thePlayer;

        float partial = event.partialTicks;
        double x = view.lastTickPosX + (view.posX - view.lastTickPosX) * partial;
        double y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partial;
        double z = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partial;
        float yaw = view.prevRotationYaw
                + MathHelper.wrapAngleTo180_float(view.rotationYaw - view.prevRotationYaw) * partial;
        float pitch = view.prevRotationPitch
                + (view.rotationPitch - view.prevRotationPitch) * partial;

        double dx = x - lastX;
        double dy = y - lastY;
        double dz = z - lastZ;
        double movedSq = dx * dx + dy * dy + dz * dz;
        boolean reset = lastWorld != mc.theWorld
                || lastView != view
                || lastThirdPersonView != mc.gameSettings.thirdPersonView
                || movedSq > TELEPORT_DISTANCE_SQ;
        boolean moved = movedSq > 1.0E-8
                || Math.abs(MathHelper.wrapAngleTo180_float(yaw - lastYaw)) > 0.001F
                || Math.abs(pitch - lastPitch) > 0.001F;

        lastWorld = mc.theWorld;
        lastView = view;
        lastThirdPersonView = mc.gameSettings.thirdPersonView;
        lastX = x;
        lastY = y;
        lastZ = z;
        lastYaw = yaw;
        lastPitch = pitch;

        if (onlyWhileMovingSetting.getValue() && !moved) {
            invalidate();
            return;
        }

        Framebuffer framebuffer = mc.getFramebuffer();
        blendFrame(framebuffer.framebufferWidth, framebuffer.framebufferHeight,
                strengthSetting.getValue() / 100.0D, System.nanoTime(), reset);
    }

    /** Blends the last frame over this one, then copies the result for the next frame. */
    private void blendFrame(int width, int height, double strength, long now, boolean reset) {
        if (width <= 0 || height <= 0) {
            releaseTexture();
            invalidate();
            return;
        }

        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        RenderUtil.GlState state = RenderUtil.saveGlState();

        int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        projectionBuffer.clear();
        modelViewBuffer.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projectionBuffer);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelViewBuffer);
        viewportBuffer.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewportBuffer);
        boolean fog = GL11.glIsEnabled(GL11.GL_FOG);

        // The lightmap unit must be off while the quad is drawn, or its texture is
        // multiplied into the trail. Its own state is put back below.
        OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        boolean lightmapTexture = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);

        try {
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.disableTexture2D();
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);

            if (textureId == -1 || textureWidth != width || textureHeight != height) {
                createTexture(width, height);
            }

            double alpha = 0.0D;
            long elapsed = now - lastFrameAt;
            if (hasFrame && !reset && elapsed > 0L && elapsed <= BLEND_WINDOW_NANOS) {
                alpha = Math.pow(Math.min(0.95D, strength), elapsed / FRAME_NANOS);
            }

            if (alpha > 0.0D) {
                drawTrail((float) alpha, width, height);
            }

            GlStateManager.bindTexture(textureId);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
            hasFrame = true;
            lastFrameAt = now;
        } finally {
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            RenderUtil.restoreGlState(state);
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            if (lightmapTexture) GlStateManager.enableTexture2D();
            else GlStateManager.disableTexture2D();
            OpenGlHelper.setActiveTexture(previousActive);
            if (fog) GlStateManager.enableFog();
            else GlStateManager.disableFog();
            GlStateManager.viewport(viewportBuffer.get(0), viewportBuffer.get(1),
                    viewportBuffer.get(2), viewportBuffer.get(3));
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadMatrix(projectionBuffer);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadMatrix(modelViewBuffer);
            GL11.glMatrixMode(matrixMode);
        }
    }

    /** Draws the stored frame over the current one at the given alpha. */
    private void drawTrail(float alpha, int width, int height) {
        // The world framebuffer is bound here, so the quad gets its own pass over the whole
        // world image. The caller restores the matrices and viewport before the hand draws.
        GlStateManager.viewport(0, 0, width, height);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0.0D, width, height, 0.0D, -1.0D, 1.0D);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.loadIdentity();

        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableAlpha();
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        GlStateManager.disableCull();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.bindTexture(textureId);

        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        try {
            Tessellator tessellator = Tessellator.getInstance();
            WorldRenderer renderer = tessellator.getWorldRenderer();
            renderer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
            renderer.pos(0.0D, 0.0D, 0.0D).tex(0.0D, 1.0D)
                    .color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            renderer.pos(0.0D, height, 0.0D).tex(0.0D, 0.0D)
                    .color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            renderer.pos(width, height, 0.0D).tex(1.0D, 0.0D)
                    .color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            renderer.pos(width, 0.0D, 0.0D).tex(1.0D, 1.0D)
                    .color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            tessellator.draw();
        } finally {
            GL11.glPopMatrix();
        }
    }

    private void createTexture(int width, int height) {
        releaseTexture();
        textureId = TextureUtil.glGenTextures();
        textureWidth = width;
        textureHeight = height;
        GlStateManager.bindTexture(textureId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, width, height, 0,
                GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        hasFrame = false;
    }

    private void releaseTexture() {
        if (textureId != -1) {
            TextureUtil.deleteTexture(textureId);
            textureId = -1;
        }
        textureWidth = 0;
        textureHeight = 0;
        hasFrame = false;
    }

    /** Drops the stored frame, so the next frame starts a new trail. */
    private void invalidate() {
        hasFrame = false;
        lastFrameAt = 0L;
    }

    @Override
    public void onEnable() {
        invalidate();
    }

    @Override
    public void onDisable() {
        releaseTexture();
        invalidate();
    }
}
