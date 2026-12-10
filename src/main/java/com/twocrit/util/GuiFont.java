package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;

/**
 * Text for the HUD and the ClickGUI. Uses the bundled Lucida Console face and falls back to
 * Minecraft's font if the resource cannot be loaded. The helpers hide whether a batched pass
 * is active, so callers do not need to manage texture state per string.
 */
public final class GuiFont {

    /** Depth of the current batched text pass; one state save is shared by the whole frame. */
    private static int batchDepth;
    private static RenderUtil.GlState batchState;

    private GuiFont() {
    }

    /** Starts a pass of many text draws that shares one state save/restore. */
    public static void beginBatch() {
        if (batchDepth++ == 0) batchState = RenderUtil.saveGlState();
    }

    /** Ends the pass and gives the renderer back the state it had before the first draw. */
    public static void endBatch() {
        if (batchDepth <= 0) return;
        if (--batchDepth == 0) {
            RenderUtil.restoreGlState(batchState);
            batchState = null;
        }
    }

    /** Flat text. Bold is a second pass one pixel to the right. */
    public static void drawString(String text, float x, float y, int color, boolean bold,
                                  float sizeFactor) {
        draw(text, x, y, color, bold, false, sizeFactor);
    }

    /** Text with a dark drop shadow. */
    public static void drawStringWithShadow(String text, float x, float y, int color, boolean bold,
                                            float sizeFactor) {
        draw(text, x, y, color, bold, true, sizeFactor);
    }

    private static void draw(String text, float x, float y, int color, boolean bold,
                             boolean shadow, float sizeFactor) {
        if (text == null || text.isEmpty()) return;

        if (LucidaFont.isReady()) {
            // Outside a batch every string hands the renderer back exactly what it found.
            RenderUtil.GlState state = batchDepth > 0 ? null : RenderUtil.saveGlState();
            if (shadow) {
                int shadowColor = (color & 0xFF000000)
                        | ((color & 0x00FCFCFC) >>> 2);
                LucidaFont.draw(text, x + 1.0f, y + 1.0f, shadowColor, bold, sizeFactor);
            }
            LucidaFont.draw(text, x, y, color, bold, sizeFactor);
            if (state != null) RenderUtil.restoreGlState(state);
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.fontRendererObj == null) return;

        RenderUtil.GlState state = batchDepth > 0 ? null : RenderUtil.saveGlState();
        FontRenderer renderer = mc.fontRendererObj;
        int ix = (int) x;
        int iy = (int) y;
        if (shadow) renderer.drawStringWithShadow(text, ix, iy, color);
        else renderer.drawString(text, ix, iy, color);
        if (bold) {
            if (shadow) renderer.drawStringWithShadow(text, ix + 1, iy, color);
            else renderer.drawString(text, ix + 1, iy, color);
        }
        if (state != null) RenderUtil.restoreGlState(state);
    }

    public static float width(String text, boolean bold) {
        return width(text, bold, 1f);
    }

    public static float width(String text, boolean bold, float sizeFactor) {
        if (text == null || text.isEmpty()) return 0f;
        if (LucidaFont.isReady()) {
            float width = LucidaFont.width(text, sizeFactor);
            return bold ? width + 1f : width;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.fontRendererObj == null) return 0f;
        float width = mc.fontRendererObj.getStringWidth(text);
        return bold ? width + 1f : width;
    }

    public static float height() {
        return height(1f);
    }

    public static float height(float sizeFactor) {
        if (LucidaFont.isReady()) return LucidaFont.height(sizeFactor);
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.fontRendererObj == null) return 9f * sizeFactor;
        return mc.fontRendererObj.FONT_HEIGHT * sizeFactor;
    }
}
