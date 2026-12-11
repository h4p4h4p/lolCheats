package com.twocrit.util;

import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * Small cached-glyph renderer for the bundled Inter Medium face.
 *
 * <p>The face is rasterised once into a 16 by 16 cell atlas at startup. Every later draw is
 * one textured quad per character, with no per-frame image work. Widths come from the cached
 * metrics, so layout code does not need to know which face is active.</p>
 */
public final class InterFont {

    private static final String RESOURCE = "/assets/twocrit/font/Inter-Medium.ttf";
    private static final int FIRST = 0;
    private static final int LAST = 255;
    private static final int COLUMNS = 16;
    private static final int PAD = 2;
    /** Height of one line at size factor 1, in scaled pixels. Matches the old font rows. */
    private static final float BASE_HEIGHT = 9.0f;

    private static final Glyph[] GLYPHS = new Glyph[LAST + 1];
    private static boolean ready;
    private static float lineHeight;
    private static int cellWidth;
    private static int cellHeight;
    private static BufferedImage atlas;
    private static int textureId = -1;
    private static boolean textureFailed;

    static {
        load();
    }

    private InterFont() {
    }

    /** True when the bundled face is readable; callers fall back to Minecraft's font otherwise. */
    public static boolean isReady() {
        return ready;
    }

    /** Pixel height of one line at the given size factor. */
    public static float height(float sizeFactor) {
        return BASE_HEIGHT * sizeFactor;
    }

    /** Advance width of a string at the given size factor. */
    public static float width(String text, float sizeFactor) {
        if (!ready || text == null || text.isEmpty()) return 0.0f;
        float scale = scale(sizeFactor);
        float total = 0.0f;
        for (int i = 0; i < text.length(); i++) {
            Glyph glyph = glyph(text.charAt(i));
            total += glyph.advance * scale;
        }
        return total;
    }

    /** Draws one string. Bold is a one pixel second pass, like the old font helper. */
    public static void draw(String text, float x, float y, int color, boolean bold,
                            float sizeFactor) {
        if (!ready || text == null || text.isEmpty() || !ensureTexture()) return;
        int alpha = (color >>> 24) & 255;
        if (alpha == 0) return;

        float scale = scale(sizeFactor);
        float drawY = y - PAD * scale;
        float boldOffset = bold ? 1.0f : 0.0f;

        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableCull();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.bindTexture(textureId);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer renderer = tessellator.getWorldRenderer();
        renderer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        drawRun(renderer, text, x, drawY, color, scale);
        if (bold) drawRun(renderer, text, x + boldOffset, drawY, color, scale);
        tessellator.draw();

        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static void drawRun(WorldRenderer renderer, String text, float startX, float y,
                                int color, float scale) {
        int red = (color >>> 16) & 255;
        int green = (color >>> 8) & 255;
        int blue = color & 255;
        int alpha = (color >>> 24) & 255;
        float cursor = startX;
        float height = cellHeight * scale;
        for (int i = 0; i < text.length(); i++) {
            Glyph glyph = glyph(text.charAt(i));
            if (glyph.advance <= 0.0f) {
                cursor += glyph.advance * scale;
                continue;
            }
            float right = cursor + cellWidth * scale;
            renderer.pos(cursor, y + height, 0.0D).tex(glyph.u0, glyph.v1)
                    .color(red, green, blue, alpha).endVertex();
            renderer.pos(cursor, y, 0.0D).tex(glyph.u0, glyph.v0)
                    .color(red, green, blue, alpha).endVertex();
            renderer.pos(right, y, 0.0D).tex(glyph.u1, glyph.v0)
                    .color(red, green, blue, alpha).endVertex();
            renderer.pos(right, y + height, 0.0D).tex(glyph.u1, glyph.v1)
                    .color(red, green, blue, alpha).endVertex();
            cursor += glyph.advance * scale;
        }
    }

    private static float scale(float sizeFactor) {
        return sizeFactor * BASE_HEIGHT / lineHeight;
    }

    private static Glyph glyph(char character) {
        int index = character;
        if (index < FIRST || index > LAST) index = '?';
        Glyph glyph = GLYPHS[index];
        if (glyph == null) glyph = GLYPHS['?'];
        return glyph == null ? Glyph.EMPTY : glyph;
    }

    private static boolean ensureTexture() {
        if (textureId != -1) return true;
        if (textureFailed) return false;
        try {
            textureId = TextureUtil.uploadTextureImageAllocate(GL11.glGenTextures(), atlas,
                    true, false);
            return textureId != 0;
        } catch (Throwable ignored) {
            textureFailed = true;
            return false;
        }
    }

    private static void load() {
        try (InputStream input = InterFont.class.getResourceAsStream(RESOURCE)) {
            if (input == null) return;
            Font base = Font.createFont(Font.TRUETYPE_FONT, input);
            Font font = base.deriveFont(Font.PLAIN, 32.0f);

            BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D probeGraphics = probe.createGraphics();
            probeGraphics.setFont(font);
            FontMetrics metrics = probeGraphics.getFontMetrics();
            lineHeight = metrics.getHeight();
            int widest = 1;
            for (int character = 32; character <= LAST; character++) {
                widest = Math.max(widest, metrics.charWidth((char) character));
            }
            cellWidth = widest + PAD * 2;
            cellHeight = Math.max(1, metrics.getHeight()) + PAD * 2;
            int rows = (LAST - FIRST + COLUMNS) / COLUMNS;
            atlas = new BufferedImage(cellWidth * COLUMNS, cellHeight * rows,
                    BufferedImage.TYPE_INT_ARGB);

            Graphics2D graphics = atlas.createGraphics();
            graphics.setFont(font);
            graphics.setColor(Color.WHITE);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            for (int character = FIRST; character <= LAST; character++) {
                int column = (character - FIRST) % COLUMNS;
                int row = (character - FIRST) / COLUMNS;
                int cellX = column * cellWidth;
                int cellY = row * cellHeight;
                int advance = character < 32 || character == 127
                        ? 0 : metrics.charWidth((char) character);
                if (advance > 0) {
                    graphics.drawString(String.valueOf((char) character), cellX + PAD,
                            cellY + PAD + metrics.getAscent());
                }
                GLYPHS[character] = new Glyph(advance,
                        cellX / (float) atlas.getWidth(),
                        cellY / (float) atlas.getHeight(),
                        (cellX + cellWidth) / (float) atlas.getWidth(),
                        (cellY + cellHeight) / (float) atlas.getHeight());
            }

            graphics.dispose();
            probeGraphics.dispose();
            ready = true;
        } catch (Throwable ignored) {
            ready = false;
        }
    }

    private static final class Glyph {

        private static final Glyph EMPTY = new Glyph(0.0f, 0.0f, 0.0f, 0.0f, 0.0f);

        private final float advance;
        private final float u0;
        private final float v0;
        private final float u1;
        private final float v1;

        private Glyph(float advance, float u0, float v0, float u1, float v1) {
            this.advance = advance;
            this.u0 = u0;
            this.v0 = v0;
            this.u1 = u1;
            this.v1 = v1;
        }
    }
}
