package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.ColorSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Colour row with a full picker popup.
 *
 * <p>The row keeps the swatch and the hex value, and the swatch opens a picker with a
 * saturation/value square, a hue strip, an alpha strip and an editable AARRGGBB field. The
 * popup is drawn after every panel, the same way the mode and select lists are, so settings
 * below it cannot paint over it.</p>
 */
public class ColorWidget extends Widget implements TextInput, Popups.Popup {

    private static final int MAX_CHARS = 8;
    private static final float SWATCH = 7f;
    private static final float GAP = 4f;

    private static final float POPUP_PAD = 6f;
    private static final float SV_SIZE = 62f;
    private static final float STRIP_W = 9f;
    private static final float STRIP_GAP = 4f;
    private static final float STRIP_GAP2 = 3f;
    private static final float HEX_GAP = 5f;
    private static final float HEX_H = 13f;

    private static final int HANDLE = 0xFFFFFFFF;

    private enum Drag {
        NONE, SATURATION, HUE, ALPHA
    }

    private final ColorSetting setting;

    private boolean capturing;
    /** First hex digit after focusing replaces the whole value, like selecting the field. */
    private boolean replaceOnType;
    private final StringBuilder buffer = new StringBuilder();
    private Drag drag = Drag.NONE;
    /** Last hue with colour in it, so dragging saturation up from grey does not jump to red. */
    private float lastHue = Float.NaN;
    private float bottomLimit = Float.MAX_VALUE;

    public ColorWidget(ColorSetting setting) {
        this.setting = setting;
    }

    @Override
    public void draw(float mx, float my) {
        boolean imGui = ImGuiTheme.active();
        boolean hovered = contains(mx, my);
        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6,
                RenderUtil.guiTextY(y, height), imGui ? ImGuiTheme.TEXT
                        : (hovered ? Theme.TEXT : Theme.TEXT_GRAY));

        int shown = currentColor();
        String hex = text();

        float textW = RenderUtil.getGuiTextWidth(hex);
        float textX = x + width - 6 - textW;
        float swatchX = textX - GAP - SWATCH;
        float swatchY = y + height / 2f - SWATCH / 2f;

        if (capturing) {
            RenderUtil.drawRect(textX - 3, y + 1, textW + 6, height - 2,
                    imGui ? ImGuiTheme.FRAME_BG_ACTIVE : Theme.accentField());
        }

        RenderUtil.drawRect(swatchX - 1, swatchY - 1, SWATCH + 2, SWATCH + 2,
                imGui ? (Popups.isOpen(this) ? ImGuiTheme.CHECK : ImGuiTheme.BORDER)
                        : (Popups.isOpen(this) ? Theme.ACCENT : Theme.SWATCH_RING));
        drawChecker(swatchX, swatchY, SWATCH, SWATCH, 2f);
        RenderUtil.drawRect(swatchX, swatchY, SWATCH, SWATCH, shown);

        if (imGui) {
            RenderUtil.drawGuiString(hex, textX, RenderUtil.guiTextY(y, height),
                    ImGuiTheme.TEXT);
        } else {
            drawLegible(hex, textX, RenderUtil.guiTextY(y, height), shown);
        }

        if (capturing && (System.currentTimeMillis() / 450L) % 2 == 0) {
            RenderUtil.drawRect(textX + textW + 1, RenderUtil.guiTextY(y, height), 1,
                    RenderUtil.getGuiTextHeight(), imGui ? ImGuiTheme.TEXT : MARKER);
        }
    }

    @Override
    public void drawPopup(float mx, float my, float bottomLimit) {
        this.bottomLimit = bottomLimit;
        if (drag != Drag.NONE) {
            if (!Mouse.isButtonDown(0)) {
                drag = Drag.NONE;
                TwoCrit.scheduleSave();
            } else {
                updateDrag(mx, my);
            }
        }

        int color = setting.getValue();
        float alpha = ((color >>> 24) & 0xFF) / 255f;
        float[] hsv = rgbToHsv(color);
        float hue = hsv[1] > 0.001f ? hsv[0]
                : (Float.isNaN(lastHue) ? 0f : lastHue);
        if (hsv[1] > 0.001f) lastHue = hsv[0];

        float px = popupX();
        float py = popupY();
        float pw = popupW();
        float ph = popupH();
        boolean imGui = ImGuiTheme.active();
        RenderUtil.drawRect(px - 1, py - 1, pw + 2, ph + 2,
                imGui ? ImGuiTheme.BORDER : Theme.POPUP_BORDER);
        RenderUtil.drawRect(px, py, pw, ph, imGui ? ImGuiTheme.POPUP_BG : Theme.POPUP_BG);

        float sx = svX();
        float sy = svY();

        // Saturation/value square: white to hue horizontally, then a black vertical veil.
        fillHorizontal(sx, sy, SV_SIZE, SV_SIZE, 0xFFFFFFFF, opaque(hsvToRgb(hue, 1f, 1f)));
        fillVertical(sx, sy, SV_SIZE, SV_SIZE, 0x00000000, 0xFF000000);

        float cursorX = sx + hsv[1] * SV_SIZE;
        float cursorY = sy + (1f - hsv[2]) * SV_SIZE;
        drawHandle(cursorX, cursorY, 5f);

        // Hue strip, six segments from red back to red.
        float hx = hueX();
        for (int i = 0; i < 6; i++) {
            float segmentY = sy + i * (SV_SIZE / 6f);
            fillVertical(hx, segmentY, STRIP_W, SV_SIZE / 6f,
                    hsvToRgb(i * 60f, 1f, 1f), hsvToRgb((i + 1) * 60f, 1f, 1f));
        }
        float hueY = sy + (hue / 360f) * SV_SIZE;
        RenderUtil.drawRect(hx - 1, Math.min(hueY, sy + SV_SIZE - 1f) - 1,
                STRIP_W + 2, 2, HANDLE);

        // Alpha strip over a checkerboard, opaque at the top and transparent at the bottom.
        float ax = alphaX();
        drawChecker(ax, sy, STRIP_W, SV_SIZE, 3f);
        fillVertical(ax, sy, STRIP_W, SV_SIZE,
                opaque(color), color & 0xFFFFFF);
        float alphaY = sy + (1f - alpha) * SV_SIZE;
        RenderUtil.drawRect(ax - 1, Math.min(alphaY, sy + SV_SIZE - 1f) - 1,
                STRIP_W + 2, 2, HANDLE);

        // Hex field with a live preview swatch on the right.
        float hexX = hexX();
        float hexY = hexY();
        float hexW = hexW();
        if (capturing) {
            RenderUtil.drawRect(hexX - 1, hexY - 1, hexW + 2, HEX_H + 2,
                    imGui ? ImGuiTheme.FRAME_BG_ACTIVE : Theme.accentFieldStrong());
        }
        RenderUtil.drawRect(hexX, hexY, hexW, HEX_H,
                imGui ? ImGuiTheme.FRAME_BG : Theme.FIELD_BG);

        float previewX = hexX + hexW - SWATCH - 3f;
        float previewY = hexY + (HEX_H - SWATCH) * 0.5f;
        drawChecker(previewX, previewY, SWATCH, SWATCH, 2f);
        RenderUtil.drawRect(previewX, previewY, SWATCH, SWATCH, setting.getValue());

        String hex = text();
        RenderUtil.drawGuiString(hex, hexX + 4f, RenderUtil.guiTextY(hexY, HEX_H),
                ImGuiTheme.TEXT);
        if (capturing && (System.currentTimeMillis() / 450L) % 2 == 0) {
            RenderUtil.drawRect(hexX + 4f + RenderUtil.getGuiTextWidth(hex),
                    RenderUtil.guiTextY(hexY, HEX_H), 1, RenderUtil.getGuiTextHeight(),
                    imGui ? ImGuiTheme.TEXT : MARKER);
        }
    }

    @Override
    public boolean popupClick(float mx, float my, int button) {
        if (button != 0) {
            Popups.close();
            return true;
        }
        if (!inside(popupX(), popupY(), popupW(), popupH(), mx, my)) {
            Popups.close();
            return true;
        }
        if (inside(hexX(), hexY(), hexW(), HEX_H, mx, my)) {
            beginCapture();
            drag = Drag.NONE;
            return true;
        }
        if (inside(svX(), svY(), SV_SIZE, SV_SIZE, mx, my)) {
            drag = Drag.SATURATION;
            updateDrag(mx, my);
            return true;
        }
        if (inside(hueX(), svY(), STRIP_W, SV_SIZE, mx, my)) {
            drag = Drag.HUE;
            updateDrag(mx, my);
            return true;
        }
        if (inside(alphaX(), svY(), STRIP_W, SV_SIZE, mx, my)) {
            drag = Drag.ALPHA;
            updateDrag(mx, my);
            return true;
        }
        return true;
    }

    private void updateDrag(float mx, float my) {
        int color = setting.getValue();
        float[] hsv = rgbToHsv(color);
        float hue = hsv[1] > 0.001f ? hsv[0]
                : (Float.isNaN(lastHue) ? 0f : lastHue);

        if (drag == Drag.SATURATION) {
            float saturation = clamp((mx - svX()) / SV_SIZE);
            float value = 1f - clamp((my - svY()) / SV_SIZE);
            setting.setValue(hsvToRgb(hue, saturation, value, color >>> 24));
        } else if (drag == Drag.HUE) {
            float next = clamp((my - svY()) / SV_SIZE) * 360f;
            lastHue = next;
            setting.setValue(hsvToRgb(next, hsv[1], hsv[2], color >>> 24));
        } else if (drag == Drag.ALPHA) {
            int alpha = Math.round((1f - clamp((my - svY()) / SV_SIZE)) * 255f);
            setting.setValue((alpha << 24) | (color & 0xFFFFFF));
        }
    }

    private float popupW() {
        return POPUP_PAD * 2f + SV_SIZE + STRIP_GAP + STRIP_W + STRIP_GAP2 + STRIP_W;
    }

    private float popupH() {
        return POPUP_PAD * 2f + SV_SIZE + HEX_GAP + HEX_H;
    }

    private float popupX() {
        return Math.max(4f, x + width - popupW());
    }

    private float popupY() {
        float below = y + height + 3f;
        return below + popupH() <= bottomLimit ? below : Math.max(4f, y - 3f - popupH());
    }

    private float svX() {
        return popupX() + POPUP_PAD;
    }

    private float svY() {
        return popupY() + POPUP_PAD;
    }

    private float hueX() {
        return svX() + SV_SIZE + STRIP_GAP;
    }

    private float alphaX() {
        return hueX() + STRIP_W + STRIP_GAP2;
    }

    private float hexX() {
        return svX();
    }

    private float hexY() {
        return svY() + SV_SIZE + HEX_GAP;
    }

    private float hexW() {
        return popupW() - POPUP_PAD * 2f;
    }

    private static boolean inside(float x, float y, float w, float h, float mx, float my) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    /**
     * Starts hex editing from the current value. Reading the value before setting capturing
     * matters: text() pads a partially typed buffer with dots, and the old order copied those
     * dots into the buffer, which then blocked every keystroke at the eight-character limit.
     */
    private void beginCapture() {
        buffer.setLength(0);
        buffer.append(String.format("%08X", setting.getValue()));
        replaceOnType = true;
        capturing = true;
    }

    private int currentColor() {
        if (!capturing) return setting.getValue();
        return parse(buffer.toString(), setting.getValue());
    }

    private String text() {
        int color = currentColor();
        if (!capturing) return String.format("%08X", color);
        if (buffer.length() == 0) return "........";
        StringBuilder shown = new StringBuilder(buffer.toString().toUpperCase());
        while (shown.length() < MAX_CHARS) shown.append('.');
        return shown.toString();
    }

    /** Six digits edit RGB and keep the current alpha; eight digits edit AARRGGBB. */
    private static int parse(String s, int fallback) {
        if (s == null || s.isEmpty()) return fallback;
        String hex = s.trim();
        if (hex.isEmpty()) return fallback;
        try {
            long parsed = Long.parseLong(hex, 16);
            if (hex.length() <= 6) {
                return (fallback & 0xFF000000) | (int) (parsed & 0xFFFFFFL);
            }
            return (int) parsed;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private void drawLegible(String hex, float tx, float ty, int color) {
        float lum = luminance(color);
        if (lum > 0.12F && lum < 0.78F) {
            RenderUtil.drawGuiString(hex, tx, ty, color);
            return;
        }
        int outline = lum < 0.5F ? 0xFFFFFFFF : 0xFF101014;
        RenderUtil.drawGuiString(hex, tx - 1, ty, outline);
        RenderUtil.drawGuiString(hex, tx + 1, ty, outline);
        RenderUtil.drawGuiString(hex, tx, ty - 1, outline);
        RenderUtil.drawGuiString(hex, tx, ty + 1, outline);
        RenderUtil.drawGuiString(hex, tx, ty, color);
    }

    private static float luminance(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        return 0.2126F * r + 0.7152F * g + 0.0722F * b;
    }

    private static void drawHandle(float cx, float cy, float size) {
        // A dark ring under the white one, or the cursor disappears on the white corner of the
        // saturation square and on the light end of the alpha strip.
        drawHandleRing(cx, cy, size + 2f, 0xFF101014);
        drawHandleRing(cx, cy, size, HANDLE);
    }

    private static void drawHandleRing(float cx, float cy, float size, int color) {
        float half = size * 0.5f;
        RenderUtil.drawRect(cx - half, cy - half, size, 1, color);
        RenderUtil.drawRect(cx - half, cy + half - 1, size, 1, color);
        RenderUtil.drawRect(cx - half, cy - half, 1, size, color);
        RenderUtil.drawRect(cx + half - 1, cy - half, 1, size, color);
    }

    private static void drawChecker(float x, float y, float w, float h, float cell) {
        RenderUtil.drawRect(x, y, w, h, 0xFF9A9A9A);
        int rows = (int) Math.ceil(h / cell);
        int columns = (int) Math.ceil(w / cell);
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                if (((row + column) & 1) == 0) continue;
                float cellX = x + column * cell;
                float cellY = y + row * cell;
                float cellW = Math.min(cell, x + w - cellX);
                float cellH = Math.min(cell, y + h - cellY);
                RenderUtil.drawRect(cellX, cellY, cellW, cellH, 0xFF666666);
            }
        }
    }

    /** Opaque version of a packed colour, for swatches that should not show the checkerboard. */
    private static int opaque(int color) {
        return 0xFF000000 | (color & 0xFFFFFF);
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static float[] rgbToHsv(int color) {
        float red = ((color >> 16) & 0xFF) / 255f;
        float green = ((color >> 8) & 0xFF) / 255f;
        float blue = (color & 0xFF) / 255f;
        float max = Math.max(red, Math.max(green, blue));
        float min = Math.min(red, Math.min(green, blue));
        float delta = max - min;

        float hue = 0f;
        if (delta > 0.0001f) {
            if (max == red) hue = 60f * (((green - blue) / delta) % 6f);
            else if (max == green) hue = 60f * (((blue - red) / delta) + 2f);
            else hue = 60f * (((red - green) / delta) + 4f);
        }
        if (hue < 0f) hue += 360f;
        float saturation = max <= 0f ? 0f : delta / max;
        return new float[]{hue, saturation, max};
    }

    private static int hsvToRgb(float hue, float saturation, float value) {
        return hsvToRgb(hue, saturation, value, 0xFF);
    }

    private static int hsvToRgb(float hue, float saturation, float value, int alpha) {
        float chroma = value * saturation;
        float h = (((hue % 360f) + 360f) % 360f) / 60f;
        float x = chroma * (1f - Math.abs(h % 2f - 1f));
        float red = 0f;
        float green = 0f;
        float blue = 0f;
        if (h < 1f) {
            red = chroma;
            green = x;
        } else if (h < 2f) {
            red = x;
            green = chroma;
        } else if (h < 3f) {
            green = chroma;
            blue = x;
        } else if (h < 4f) {
            green = x;
            blue = chroma;
        } else if (h < 5f) {
            red = x;
            blue = chroma;
        } else {
            red = chroma;
            blue = x;
        }
        float match = value - chroma;
        return ((alpha & 0xFF) << 24)
                | (Math.round((red + match) * 255f) << 16)
                | (Math.round((green + match) * 255f) << 8)
                | Math.round((blue + match) * 255f);
    }

    private static void fillHorizontal(float x, float y, float w, float h, int left, int right) {
        drawQuad(x, y, w, h, left, left, right, right);
    }

    private static void fillVertical(float x, float y, float w, float h, int top, int bottom) {
        drawQuad(x, y, w, h, top, bottom, bottom, top);
    }

    /** Corners in order: top-left, bottom-left, bottom-right, top-right. */
    private static void drawQuad(float x, float y, float w, float h,
                                 int topLeft, int bottomLeft, int bottomRight, int topRight) {
        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);

        // GUI drawing can leave the fixed-function pipeline in flat shading. A flat-shaded quad
        // takes the provoking (last) vertex's colour for every fragment, which painted the
        // saturation square solid white, the alpha strip solid and the hue strip in bands. The
        // gradients only exist with smooth shading.
        int previousShade = GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        if (previousShade != GL11.GL_SMOOTH) GlStateManager.shadeModel(GL11.GL_SMOOTH);

        // The GUI's alpha test can still be on here (text drawing enables it, and the popup is
        // drawn after the panels). A gradient starts at alpha 0, so the test dropped its first
        // rows and the saturation square showed an unfaded band along its bright edge, with a
        // hard line where the alpha crossed the threshold. Interpolated alpha needs it off.
        boolean alphaTest = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        if (alphaTest) GL11.glDisable(GL11.GL_ALPHA_TEST);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        vertex(wr, x, y + h, bottomLeft);
        vertex(wr, x + w, y + h, bottomRight);
        vertex(wr, x + w, y, topRight);
        vertex(wr, x, y, topLeft);
        tessellator.draw();

        if (alphaTest) GL11.glEnable(GL11.GL_ALPHA_TEST);
        if (previousShade != GL11.GL_SMOOTH) GlStateManager.shadeModel(previousShade);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
    }

    private static void vertex(WorldRenderer wr, float x, float y, int color) {
        wr.pos(x, y, 0.0D)
                .color(((color >> 16) & 0xFF) / 255f,
                        ((color >> 8) & 0xFF) / 255f,
                        (color & 0xFF) / 255f,
                        ((color >>> 24) & 0xFF) / 255f)
                .endVertex();
    }

    @Override
    public float getPreferredWidth() {
        return Math.max(120, RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 10
                + SWATCH + GAP + RenderUtil.getGuiTextWidth("FFFFFFFF") + 12);
    }

    private float textX() {
        return x + width - 6 - RenderUtil.getGuiTextWidth(text());
    }

    private float swatchX() {
        return textX() - GAP - SWATCH;
    }

    private float swatchY() {
        return y + height / 2f - SWATCH / 2f;
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0 && button != 1) return false;
        if (hitsTextField(mx, my)) {
            beginCapture();
            return true;
        }
        // The rest of the row opens the picker, so the tiny swatch is not the only target.
        if (!contains(mx, my)) return false;
        if (Popups.isOpen(this)) {
            Popups.close();
            return true;
        }
        Popups.open(this);
        return true;
    }

    @Override
    public void onPopupClosed() {
        drag = Drag.NONE;
    }

    @Override
    public boolean isTextCapturing() {
        return capturing;
    }

    @Override
    public boolean hitsTextField(float mx, float my) {
        float tx = textX();
        return mx >= tx - 3 && mx <= x + width - 3 && my >= y && my <= y + height;
    }

    @Override
    public boolean onTextKey(char typedChar, int keyCode) {
        if (!capturing) return false;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            cancelTextInput();
            return true;
        }
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            commitTextInput();
            return true;
        }
        if (keyCode == Keyboard.KEY_BACK) {
            replaceOnType = false;
            if (buffer.length() > 0) buffer.setLength(buffer.length() - 1);
            return true;
        }
        if (isHexDigit(typedChar)) {
            if (replaceOnType) {
                buffer.setLength(0);
                replaceOnType = false;
            }
            if (buffer.length() < MAX_CHARS) buffer.append(Character.toUpperCase(typedChar));
        }
        return true;
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    @Override
    public void commitTextInput() {
        if (!capturing) return;
        capturing = false;
        replaceOnType = false;
        if (buffer.length() > 0) {
            setting.setValue(parse(buffer.toString(), setting.getValue()));
        }
        buffer.setLength(0);
        TwoCrit.scheduleSave();
    }

    @Override
    public void cancelTextInput() {
        capturing = false;
        replaceOnType = false;
        buffer.setLength(0);
    }
}
