package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

public class RenderUtil {

    private static final Minecraft mc = Minecraft.getMinecraft();

    public static boolean pointNearBox(double px, double py, double pz, AxisAlignedBB box, double margin) {
        double dx = Math.max(Math.max(box.minX - px, 0.0D), Math.max(px - box.maxX, 0.0D));
        double dy = Math.max(Math.max(box.minY - py, 0.0D), Math.max(py - box.maxY, 0.0D));
        double dz = Math.max(Math.max(box.minZ - pz, 0.0D), Math.max(pz - box.maxZ, 0.0D));
        return dx * dx + dy * dy + dz * dz < margin * margin;
    }

    /**
     * All twelve edges of the box, each as an explicit pair of vertices.
     *
     * The squares used to be four-vertex line strips, which draw three edges and leave the
     * fourth open: the top of the box read as an open shape with a stray edge across it
     * rather than a closed quad. Drawing the edges one by one removes the gaps and makes it
     * impossible for a strip to run a line between corners that are not an edge.
     */
    public static void drawOutlinedBox(Tessellator tessellator, AxisAlignedBB box, int r, int g, int b, int a) {
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(1, DefaultVertexFormats.POSITION_COLOR);

        edge(wr, box.minX, box.minY, box.minZ, box.maxX, box.minY, box.minZ, r, g, b, a);
        edge(wr, box.maxX, box.minY, box.minZ, box.maxX, box.minY, box.maxZ, r, g, b, a);
        edge(wr, box.maxX, box.minY, box.maxZ, box.minX, box.minY, box.maxZ, r, g, b, a);
        edge(wr, box.minX, box.minY, box.maxZ, box.minX, box.minY, box.minZ, r, g, b, a);

        edge(wr, box.minX, box.maxY, box.minZ, box.maxX, box.maxY, box.minZ, r, g, b, a);
        edge(wr, box.maxX, box.maxY, box.minZ, box.maxX, box.maxY, box.maxZ, r, g, b, a);
        edge(wr, box.maxX, box.maxY, box.maxZ, box.minX, box.maxY, box.maxZ, r, g, b, a);
        edge(wr, box.minX, box.maxY, box.maxZ, box.minX, box.maxY, box.minZ, r, g, b, a);

        edge(wr, box.minX, box.minY, box.minZ, box.minX, box.maxY, box.minZ, r, g, b, a);
        edge(wr, box.maxX, box.minY, box.minZ, box.maxX, box.maxY, box.minZ, r, g, b, a);
        edge(wr, box.maxX, box.minY, box.maxZ, box.maxX, box.maxY, box.maxZ, r, g, b, a);
        edge(wr, box.minX, box.minY, box.maxZ, box.minX, box.maxY, box.maxZ, r, g, b, a);

        tessellator.draw();
    }

    private static void edge(WorldRenderer wr, double x1, double y1, double z1,
                             double x2, double y2, double z2, int r, int g, int b, int a) {
        vertex(wr, x1, y1, z1, r, g, b, a);
        vertex(wr, x2, y2, z2, r, g, b, a);
    }

    public static void drawFilledBox(Tessellator tessellator, double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int r, int g, int b, int a) {
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
        
        // Bottom (minY) - CCW from outside (viewed from below)
        vertex(wr, minX, minY, maxZ, r, g, b, a);
        vertex(wr, maxX, minY, maxZ, r, g, b, a);
        vertex(wr, maxX, minY, minZ, r, g, b, a);
        vertex(wr, minX, minY, minZ, r, g, b, a);
        
        // Top (maxY) - CCW from outside (above)
        vertex(wr, minX, maxY, minZ, r, g, b, a);
        vertex(wr, maxX, maxY, minZ, r, g, b, a);
        vertex(wr, maxX, maxY, maxZ, r, g, b, a);
        vertex(wr, minX, maxY, maxZ, r, g, b, a);
        
        // Front (maxZ) - CCW from outside (front)
        vertex(wr, minX, minY, maxZ, r, g, b, a);
        vertex(wr, maxX, minY, maxZ, r, g, b, a);
        vertex(wr, maxX, maxY, maxZ, r, g, b, a);
        vertex(wr, minX, maxY, maxZ, r, g, b, a);
        
        // Back (minZ) - CCW from outside (back)
        vertex(wr, maxX, minY, minZ, r, g, b, a);
        vertex(wr, minX, minY, minZ, r, g, b, a);
        vertex(wr, minX, maxY, minZ, r, g, b, a);
        vertex(wr, maxX, maxY, minZ, r, g, b, a);
        
        // Left (minX) - CCW from outside (left)
        vertex(wr, minX, minY, minZ, r, g, b, a);
        vertex(wr, minX, minY, maxZ, r, g, b, a);
        vertex(wr, minX, maxY, maxZ, r, g, b, a);
        vertex(wr, minX, maxY, minZ, r, g, b, a);
        
        // Right (maxX) - CCW from outside (right)
        vertex(wr, maxX, minY, maxZ, r, g, b, a);
        vertex(wr, maxX, minY, minZ, r, g, b, a);
        vertex(wr, maxX, maxY, minZ, r, g, b, a);
        vertex(wr, maxX, maxY, maxZ, r, g, b, a);
        
        tessellator.draw();
    }

    private static void vertex(WorldRenderer wr, double x, double y, double z, int r, int g, int b, int a) {
        wr.pos(x, y, z).color(r, g, b, a).endVertex();
    }

    public static void drawRect(float x, float y, float w, float h, int color) {
        if (w == 0 || h == 0) return;
        Gui.drawRect((int) x, (int) y, (int) (x + w), (int) (y + h),
                withUiAlpha(color, false));
    }

    /**
     * Draws a white GUI texture as one quad, tinted by the given ARGB colour. Category icons
     * are baked white so they can follow the label colour exactly like text does.
     */
    public static void drawTexture(ResourceLocation texture, float x, float y, float w, float h,
                                   int color) {
        if (texture == null || w <= 0f || h <= 0f) return;
        color = withUiAlpha(color, false);
        float a = ((color >>> 24) & 0xFF) / 255f;
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;

        GlState previous = saveGlState();
        try {
            mc.getTextureManager().bindTexture(texture);
            GlStateManager.enableTexture2D();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,
                    GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            GlStateManager.disableDepth();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.color(1f, 1f, 1f, 1f);

            Tessellator tessellator = Tessellator.getInstance();
            WorldRenderer wr = tessellator.getWorldRenderer();
            wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
            wr.pos(x, y + h, 0.0D).tex(0.0D, 1.0D).color(r, g, b, a).endVertex();
            wr.pos(x + w, y + h, 0.0D).tex(1.0D, 1.0D).color(r, g, b, a).endVertex();
            wr.pos(x + w, y, 0.0D).tex(1.0D, 0.0D).color(r, g, b, a).endVertex();
            wr.pos(x, y, 0.0D).tex(0.0D, 0.0D).color(r, g, b, a).endVertex();
            tessellator.draw();
        } finally {
            restoreGlState(previous);
        }
    }

    /**
     * State the client's own drawing changes, saved so a HUD line or a 3D model preview can
     * hand the renderer back exactly what it found.
     *
     * <p>Depth is the one that matters: 2D text turns the depth test off and used to leave it
     * off, so the next 3D draw inherited it. On the inventory screen that drew the player
     * model without any depth test, every skin layer painted over the ones behind it and the
     * hat showed through the head. Lighting leaks the same way and flattens the model.
     */
    public static final class GlState {

        private final boolean depthTest;
        private final boolean depthMask;
        private final boolean lighting;
        private final boolean colorMaterial;
        private final boolean texture2D;
        private final boolean blend;
        private final boolean alphaTest;
        private final boolean cull;
        private final int textureId;
        private final int blendSrcRgb;
        private final int blendDstRgb;
        private final int blendSrcAlpha;
        private final int blendDstAlpha;
        private final boolean lineSmooth;
        private final float lineWidth;

        private GlState() {
            depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
            colorMaterial = GL11.glIsEnabled(GL11.GL_COLOR_MATERIAL);
            texture2D = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
            blend = GL11.glIsEnabled(GL11.GL_BLEND);
            alphaTest = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
            cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            textureId = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            blendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            blendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            blendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            blendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            lineSmooth = GL11.glIsEnabled(GL11.GL_LINE_SMOOTH);
            lineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH);
        }

    }

    public static GlState saveGlState() {
        return new GlState();
    }

    public static void restoreGlState(GlState state) {
        if (state == null) return;

        // Through GlStateManager, never raw GL: its cache has to agree with what is set, or
        // the next enable/disable becomes a no-op against the real state.
        if (state.depthTest) GlStateManager.enableDepth();
        else GlStateManager.disableDepth();
        GlStateManager.depthMask(state.depthMask);
        if (state.lighting) GlStateManager.enableLighting();
        else GlStateManager.disableLighting();
        if (state.colorMaterial) GlStateManager.enableColorMaterial();
        else GlStateManager.disableColorMaterial();
        if (state.texture2D) GlStateManager.enableTexture2D();
        else GlStateManager.disableTexture2D();
        if (state.blend) GlStateManager.enableBlend();
        else GlStateManager.disableBlend();
        if (state.alphaTest) GlStateManager.enableAlpha();
        else GlStateManager.disableAlpha();
        if (state.cull) GlStateManager.enableCull();
        else GlStateManager.disableCull();
        GlStateManager.tryBlendFuncSeparate(state.blendSrcRgb, state.blendDstRgb,
                state.blendSrcAlpha, state.blendDstAlpha);
        if (state.lineSmooth) GL11.glEnable(GL11.GL_LINE_SMOOTH);
        else GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(state.lineWidth);
        GlStateManager.bindTexture(state.textureId);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    /**
     * Soft drop shadow behind a HUD element. The outermost layers fade into the world and
     * the inner plate keeps the text readable over bright grass, sky or water. Only the HUD
     * uses this; the ClickGUI keeps its own solid panels.
     */
    public static void drawHudShadow(float x, float y, float w, float h) {
        if (w <= 0f || h <= 0f) return;
        int pad = 2;

        // The three fade layers used to be three Gui.drawRect calls, each one turning texture
        // off and on again and flushing its own draw. They are one batch now.
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
        shadowQuad(wr, x - pad - 2, y - pad + 1, w + (pad + 2) * 2f, h + (pad + 2) * 2f, 0x0C000000);
        shadowQuad(wr, x - pad - 1, y - pad + 1, w + (pad + 1) * 2f, h + (pad + 1) * 2f, 0x14000000);
        shadowQuad(wr, x - pad, y - pad, w + pad * 2f, h + pad * 2f, 0x34000000);
        tessellator.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    /** Rounded version of the HUD plate; the three layers follow the same corners. */
    public static void drawHudShadow(float x, float y, float w, float h, float radius) {
        if (radius <= 0.5f) {
            drawHudShadow(x, y, w, h);
            return;
        }
        int pad = 2;
        drawRoundedRect(x - pad - 2, y - pad + 1, w + (pad + 2) * 2f,
                h + (pad + 2) * 2f, radius + 2f, 0x0C000000);
        drawRoundedRect(x - pad - 1, y - pad + 1, w + (pad + 1) * 2f,
                h + (pad + 1) * 2f, radius + 1f, 0x14000000);
        drawRoundedRect(x - pad, y - pad, w + pad * 2f, h + pad * 2f,
                radius, 0x34000000);
    }

    private static void shadowQuad(WorldRenderer wr, float x, float y, float w, float h, int color) {
        float a = ((color >>> 24) & 0xFF) / 255f;
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        wr.pos(x, y, 0.0D).color(r, g, b, a).endVertex();
        wr.pos(x, y + h, 0.0D).color(r, g, b, a).endVertex();
        wr.pos(x + w, y + h, 0.0D).color(r, g, b, a).endVertex();
        wr.pos(x + w, y, 0.0D).color(r, g, b, a).endVertex();
    }

    /**
     * Clips all following drawing to the given rectangle in scaled GUI coordinates.
     * Scissor works in framebuffer pixels, so the rectangle is scaled and flipped
     * against the scaled height. Always pair with {@link #disableScissor()}.
     */
    public static void enableScissor(float x, float y, float w, float h) {
        ScaledResolution sr = new ScaledResolution(mc);
        int scale = sr.getScaleFactor();
        int sx = (int) (x * scale);
        int sy = sr.getScaledHeight() * scale - (int) ((y + h) * scale);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(sx, sy, Math.max(0, (int) Math.ceil(w * scale)),
                Math.max(0, (int) Math.ceil(h * scale)));
    }

    /**
     * The same clip for a screen that draws at its own pixels-per-unit instead of the GUI
     * scale (the ClickGUI), so the rectangle goes straight to framebuffer pixels.
     */
    public static void enableScissor(float x, float y, float w, float h, float pixelsPerUnit) {
        if (uiScale != 1f || uiOffsetX != 0f || uiOffsetY != 0f) {
            x = uiCenterX + (x - uiCenterX) * uiScale + uiOffsetX;
            y = uiCenterY + (y - uiCenterY) * uiScale + uiOffsetY;
            w *= uiScale;
            h *= uiScale;
        }
        int fbHeight = mc.displayHeight;
        int sx = (int) (x * pixelsPerUnit);
        int sy = fbHeight - (int) ((y + h) * pixelsPerUnit);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(sx, sy, Math.max(0, (int) Math.ceil(w * pixelsPerUnit)),
                Math.max(0, (int) Math.ceil(h * pixelsPerUnit)));
    }

    public static void disableScissor() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    /** Multiplies a colour's existing alpha by the given factor, used by fading overlays. */
    public static int withAlpha(int color, float factor) {
        float clamped = Math.max(0.0f, Math.min(1.0f, factor));
        int alpha = Math.round(((color >>> 24) & 0xFF) * clamped);
        return (alpha << 24) | (color & 0xFFFFFF);
    }

    /** Red at zero health, amber at half and green at full; shared by the target HUD bars. */
    public static int healthColor(float fraction) {
        float t = Math.max(0.0f, Math.min(1.0f, fraction));
        int red = t < 0.5f ? 255 : Math.round(510.0f * (1.0f - t));
        int green = t < 0.5f ? Math.round(510.0f * t) : 255;
        return 0xFF000000 | (red << 16) | (green << 8);
    }

    public static void drawBatchedRects(float[] quads, int count, int color) {
        if (count == 0) return;
        float a = (color >> 24 & 255) / 255.0F;
        float r = (color >> 16 & 255) / 255.0F;
        float g = (color >> 8 & 255) / 255.0F;
        float b = (color & 255) / 255.0F;

        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < count; i++) {
            int o = i << 2;
            int x1 = (int) quads[o];
            int y1 = (int) quads[o + 1];
            int x2 = (int) (quads[o] + quads[o + 2]);
            int y2 = (int) (quads[o + 1] + quads[o + 3]);
            if (x1 == x2 || y1 == y2) continue;
            wr.pos(x1, y1, 0.0D).color(r, g, b, a).endVertex();
            wr.pos(x1, y2, 0.0D).color(r, g, b, a).endVertex();
            wr.pos(x2, y2, 0.0D).color(r, g, b, a).endVertex();
            wr.pos(x2, y1, 0.0D).color(r, g, b, a).endVertex();
        }
        tessellator.draw();

        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    /**
     * Filled rounded rectangle built as one triangle fan. A fan is enough because the shape
     * is convex, and it keeps the widget and HUD call sites to one draw instead of a center
     * cross plus four corner pieces.
     */
    public static void drawRoundedRect(float x, float y, float w, float h, float r, int color) {
        drawRoundedRect(x, y, w, h, r, color, true, true, true, true);
    }

    /**
     * Same shape with per-corner control. A panel header joined to a body only rounds its top
     * corners; a standalone plate rounds all four. Square corners are emitted as one point, so
     * the fan still closes and the straight edge between them stays straight.
     */
    public static void drawRoundedRect(float x, float y, float w, float h, float r, int color,
                                       boolean topLeft, boolean topRight,
                                       boolean bottomLeft, boolean bottomRight) {
        if (w <= 0.0f || h <= 0.0f) return;
        float radius = Math.max(0.0f, Math.min(r, Math.min(w, h) * 0.5f));
        if (radius < 0.5f) {
            drawRect(x, y, w, h, color);
            return;
        }
        color = withUiAlpha(color, false);

        float a = ((color >>> 24) & 0xFF) / 255.0f;
        float red = ((color >> 16) & 0xFF) / 255.0f;
        float green = ((color >> 8) & 0xFF) / 255.0f;
        float blue = (color & 0xFF) / 255.0f;
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);

        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        if (cull) GlStateManager.disableCull();

        int steps = 6;
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_TRIANGLE_FAN, DefaultVertexFormats.POSITION_COLOR);
        wr.pos(x + w * 0.5f, y + h * 0.5f, 0.0D).color(red, green, blue, a).endVertex();
        if (topLeft) {
            arc(wr, x + radius, y + radius, Math.PI, Math.PI * 1.5, steps, radius,
                    red, green, blue, a);
        } else {
            corner(wr, x, y, red, green, blue, a);
        }
        if (topRight) {
            arc(wr, x + w - radius, y + radius, Math.PI * 1.5, Math.PI * 2.0, steps, radius,
                    red, green, blue, a);
        } else {
            corner(wr, x + w, y, red, green, blue, a);
        }
        if (bottomRight) {
            arc(wr, x + w - radius, y + h - radius, 0.0, Math.PI * 0.5, steps, radius,
                    red, green, blue, a);
        } else {
            corner(wr, x + w, y + h, red, green, blue, a);
        }
        if (bottomLeft) {
            arc(wr, x + radius, y + h - radius, Math.PI * 0.5, Math.PI, steps, radius,
                    red, green, blue, a);
        } else {
            corner(wr, x, y + h, red, green, blue, a);
        }
        // The fan does not close itself, so repeat the first perimeter point.
        corner(wr, x, topLeft ? y + radius : y, red, green, blue, a);
        tessellator.draw();

        if (cull) GlStateManager.enableCull();
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    private static void corner(WorldRenderer wr, float x, float y,
                               float r, float g, float b, float a) {
        wr.pos(x, y, 0.0D).color(r, g, b, a).endVertex();
    }

    private static void arc(WorldRenderer wr, float cx, float cy, double start, double end,
                            int steps, float radius, float r, float g, float b, float a) {
        for (int i = 0; i <= steps; i++) {
            double angle = start + (end - start) * i / steps;
            wr.pos(cx + Math.cos(angle) * radius, cy + Math.sin(angle) * radius, 0.0D)
                    .color(r, g, b, a).endVertex();
        }
    }

    public static void drawString(String text, float x, float y, int color) {
        FontRenderer fr = mc.fontRendererObj;
        fr.drawStringWithShadow(text, (int) x, (int) y, withUiAlpha(color, true));
    }

    public static int getTextWidth(String text) {
        return mc.fontRendererObj.getStringWidth(text);
    }

    /**
     * Size of the text inside an expanded module, as a fraction of the module rows. The
     * reference client's config list sets its settings in a face one step smaller than the
     * module names, and this reproduces that ratio.
     */
    public static final float SETTINGS_TEXT_SCALE = 0.83f;

    /** Scale the ClickGUI text helpers draw at; the settings column lowers it. */
    private static float guiTextScale = 1f;
    /** Temporary opacity applied to every ClickGUI colour while its opening animation runs. */
    private static float uiAlpha = 1f;
    /** The ClickGUI's opening transform, used to move its scissor rectangles with it. */
    private static float uiScale = 1f;
    private static float uiOffsetX;
    private static float uiOffsetY;
    private static float uiCenterX;
    private static float uiCenterY;

    public static float getGuiTextScale() {
        return guiTextScale;
    }

    public static void setGuiTextScale(float scale) {
        guiTextScale = scale > 0f ? scale : 1f;
    }

    /** Sets the opacity used by the ClickGUI's opening animation. */
    public static void setUiAlpha(float alpha) {
        uiAlpha = Math.max(0f, Math.min(1f, alpha));
    }

    public static void resetUiAlpha() {
        uiAlpha = 1f;
    }

    /** Records the transform the ClickGUI is drawing with, so its scissor follows the panels. */
    public static void setUiTransform(float centerX, float centerY, float scale,
                                      float offsetX, float offsetY) {
        uiCenterX = centerX;
        uiCenterY = centerY;
        uiScale = scale > 0f ? scale : 1f;
        uiOffsetX = offsetX;
        uiOffsetY = offsetY;
    }

    public static void clearUiTransform() {
        uiCenterX = 0f;
        uiCenterY = 0f;
        uiScale = 1f;
        uiOffsetX = 0f;
        uiOffsetY = 0f;
    }

    private static int withUiAlpha(int color, boolean text) {
        if (uiAlpha >= 1f) return color;
        int alpha = (color >>> 24) & 0xFF;
        int faded = Math.round(alpha * uiAlpha);
        // Minecraft's font renderer treats zero alpha as opaque; keep faded text at least
        // one step visible so it disappears instead of flipping to fully opaque.
        if (text) faded = Math.max(1, faded);
        return (faded << 24) | (color & 0xFFFFFF);
    }

    /** Query drawn as a highlight behind every matching label while the panels are drawn. */
    private static String highlightQuery;

    /** Sets (or clears, with null) the substring the ClickGUI highlights in panel text. */
    public static void setSearchHighlight(String query) {
        highlightQuery = query == null || query.isEmpty()
                ? null : query.toLowerCase(java.util.Locale.ROOT);
    }

    /** Tahoma text for the ClickGUI, matching Adjust's UI face. */
    public static void drawGuiString(String text, float x, float y, int color) {
        if (highlightQuery == null || text == null || text.isEmpty()) {
            GuiFont.drawString(text, x, y, withUiAlpha(color, true), false, guiTextScale);
            return;
        }

        // A translucent band behind every occurrence, measured with the same face and scale
        // the text itself uses, so the highlight lines up at both row sizes.
        float height = GuiFont.height(guiTextScale) + 2f;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        int from = 0;
        while (true) {
            int index = lower.indexOf(highlightQuery, from);
            if (index < 0) break;
            float start = x + GuiFont.width(text.substring(0, index), false, guiTextScale);
            float width = GuiFont.width(text.substring(index, index + highlightQuery.length()),
                    false, guiTextScale);
            drawRect(start - 1f, y - 1f, width + 2f, height, 0x45FFFFFF);
            from = index + highlightQuery.length();
        }
        GuiFont.drawString(text, x, y, withUiAlpha(color, true), false, guiTextScale);
    }

    /** HUD text with a drop shadow. Kept separate from the flat ClickGUI text. */
    public static void drawGuiStringShadow(String text, float x, float y, int color) {
        GuiFont.drawStringWithShadow(text, x, y, withUiAlpha(color, true), false, guiTextScale);
    }

    /** Tahoma bold, used by the ClickGUI category headers. */
    public static void drawGuiStringBold(String text, float x, float y, int color) {
        GuiFont.drawString(text, x, y, withUiAlpha(color, true), true, guiTextScale);
    }

    public static float getGuiTextWidth(String text) {
        return GuiFont.width(text, false, guiTextScale);
    }

    public static float getGuiTextHeight() {
        return GuiFont.height(guiTextScale);
    }

    /** Whole-pixel Tahoma measurements for HUD elements, which are laid out on an int grid. */
    public static int getGuiTextWidthInt(String text) {
        return (int) Math.ceil(GuiFont.width(text, false));
    }

    public static int getGuiTextHeightInt() {
        return (int) Math.ceil(GuiFont.height());
    }

    /** Top of a text line centred in a row of the given height. */
    public static float guiTextY(float rowTop, float rowHeight) {
        return rowTop + (rowHeight - GuiFont.height(guiTextScale)) * 0.5f;
    }
}