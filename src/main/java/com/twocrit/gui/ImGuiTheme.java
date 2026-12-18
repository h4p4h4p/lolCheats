package com.twocrit.gui;

import com.twocrit.util.RenderUtil;

/**
 * Dear ImGui's default dark theme, copied from {@code ImGui::StyleColorsDark} in
 * {@code imgui_draw.cpp}, and the small shapes its widgets use.
 *
 * <p>The default style has square window and frame corners, a near-black window, a slate-blue
 * title bar and blue-tinted frames. The {@link #active} flag makes the shared settings widget
 * draw and hit-test as ImGui controls while the ImGui screen is open; every other menu keeps
 * its own look.</p>
 */
final class ImGuiTheme {

    private ImGuiTheme() {
    }

    /* ImGuiCol values, alpha included. */
    static final int WINDOW_BG = 0xFF262626;          // WindowBg       0.15 0.15 0.15 1.00
    static final int TITLE_BG = 0xFF0A0A0A;           // TitleBg        0.04 0.04 0.04 1.00
    static final int TITLE_BG_ACTIVE = 0xFF294A7A;    // TitleBgActive  0.16 0.29 0.48 1.00
    static final int POPUP_BG = 0xF0242424;           // PopupBg        0.14 0.14 0.14 0.94
    static final int BORDER = 0x806E6E80;             // Border         0.43 0.43 0.50 0.50
    static final int TEXT = 0xFFFFFFFF;               // Text
    static final int TEXT_DISABLED = 0xFF949494;      // TextDisabled   0.58 0.58 0.58
    static final int FRAME_BG = 0xFF1A1A1A;           // FrameBg        0.10 0.10 0.10 1.00
    static final int FRAME_BG_HOVERED = 0xFF303F4F;   // FrameBgHovered 0.19 0.25 0.31 1.00
    static final int FRAME_BG_ACTIVE = 0xFF365478;    // FrameBgActive  0.21 0.33 0.47 1.00
    static final int CHECKBOX_SELECTED_BG = 0xFF282F3C; // CheckboxSelectedBg
    static final int CHECK = 0xFF4296FA;              // CheckMark
    static final int SLIDER_GRAB = 0xFF3D85E0;        // SliderGrab     0.24 0.52 0.88 1.00
    static final int SLIDER_GRAB_ACTIVE = 0xFF4296FA; // SliderGrabActive
    static final int BUTTON = 0x664296FA;             // Button         0.26 0.59 0.98 0.40
    static final int BUTTON_HOVERED = 0xFF4296FA;     // ButtonHovered
    static final int BUTTON_ACTIVE = 0xFF0F87FA;      // ButtonActive   0.06 0.53 0.98 1.00
    static final int HEADER = 0x4F4296FA;             // Header         0.26 0.59 0.98 0.31
    static final int HEADER_HOVERED = 0xCC4296FA;     // HeaderHovered  0.26 0.59 0.98 0.80
    static final int HEADER_ACTIVE = 0xFF4296FA;      // HeaderActive
    static final int SEPARATOR = 0x806E6E80;          // Separator
    static final int SCROLLBAR_BG = 0x87050505;       // ScrollbarBg    0.02 0.02 0.02 0.53
    static final int SCROLLBAR_GRAB = 0xFF4F4F4F;     // ScrollbarGrab  0.31 0.31 0.31 1.00
    static final int SCROLLBAR_GRAB_HOVERED = 0xFF696969;
    static final int SCROLLBAR_GRAB_ACTIVE = 0xFF828282;
    static final int TAB = 0xDC2E5994;                // Tab            lerp(Header, TitleBgActive, 0.80)
    static final int TAB_HOVERED = 0xCC4296FA;        // TabHovered
    static final int TAB_ACTIVE = 0xFF3369AD;         // TabSelected    lerp(HeaderActive, TitleBgActive, 0.60)
    static final int TAB_OVERLINE = 0xFF4296FA;       // TabSelectedOverline

    /** Frame height of the default style: font height plus FramePadding.y twice. */
    static final float FRAME_H = 18f;
    static final float CHECK_SIZE = 15f;
    static final float ITEM_SPACING = 4f;
    static final float INDENT = 21f;
    static final float SCROLLBAR_W = 14f;
    static final float TAB_ROUNDING = 5f;
    static final float TAB_H = 20f;
    static final float TITLE_H = 22f;

    private static boolean active;

    static boolean active() {
        return active;
    }

    static void setActive(boolean value) {
        active = value;
    }

    static int frameBg(boolean hovered, boolean held) {
        if (held) return FRAME_BG_ACTIVE;
        return hovered ? FRAME_BG_HOVERED : FRAME_BG;
    }

    /** An ImGui checkbox: square frame, then a two-stroke pixel check in the CheckMark blue. */
    static void drawCheckBox(float x, float y, float size, boolean checked,
                             boolean hovered, boolean held) {
        RenderUtil.drawRect(x, y, size, size,
                checked && !hovered && !held ? CHECKBOX_SELECTED_BG : frameBg(hovered, held));
        if (!checked) return;
        Widget.drawCheckmark(x, y, size, CHECK);
    }

    /** A filled collapsing-header arrow: down when open, right when closed. */
    static void drawArrow(float x, float centerY, boolean open, int color) {
        if (open) {
            for (int i = 0; i < 4; i++) {
                RenderUtil.drawRect(x + i, centerY - 2f + i, 7f - i * 2f, 1f, color);
            }
        } else {
            for (int i = 0; i < 4; i++) {
                RenderUtil.drawRect(x + i, centerY - 3f + i, 1f, 7f - i * 2f, color);
            }
        }
    }

    /** The small down arrow of a combo box. */
    static void drawComboArrow(float x, float centerY, int color) {
        for (int i = 0; i < 4; i++) {
            RenderUtil.drawRect(x + i, centerY - 2f + i, 7f - i * 2f, 1f, color);
        }
    }

    /** ImGui 1.89's SeparatorText: a grey label with a rule running to the right. */
    static void drawSeparatorText(String label, float x, float y, float width) {
        float height = RenderUtil.getGuiTextHeight();
        RenderUtil.drawGuiString(label, x, y + (FRAME_H - height) / 2f, TEXT);
        float lineX = x + RenderUtil.getGuiTextWidth(label) + 6f;
        RenderUtil.drawRect(lineX, y + FRAME_H / 2f, Math.max(0f, x + width - lineX),
                1f, SEPARATOR);
    }
}
