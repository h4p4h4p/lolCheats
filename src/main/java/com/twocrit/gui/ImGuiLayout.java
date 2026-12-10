package com.twocrit.gui;

import com.twocrit.util.GuiFont;

/**
 * Geometry for the one-window ClickGUI. All values are ClickGUI units; the screen scales them
 * by {@link ClickGUI#pixelsPerUnit()}. Keeping the maths here leaves {@link ClickGUI} to the
 * input and draw order.
 */
final class ImGuiLayout {

    static final float MAX_WIDTH = 560f;
    static final float MAX_HEIGHT = 380f;
    static final float SIDEBAR = 120f;
    static final float TITLE = 30f;
    static final float PAD = 8f;
    /** The brand is drawn larger than the rows; this is the multiplier on the base face. */
    static final float TITLE_TEXT_SCALE = 1.3f;
    private static final float SIDEBAR_ROW = 20f;

    float x;
    float y;
    float width;
    float height;
    float sidebarX;
    float contentX;
    float contentY;
    float contentWidth;
    float contentHeight;
    float searchX;
    float searchY;
    float searchWidth;

    void compute(float viewWidth, float viewHeight) {
        width = Math.max(240f, Math.min(MAX_WIDTH, viewWidth - 32f));
        height = Math.max(140f, Math.min(MAX_HEIGHT, viewHeight - 48f));
        x = (viewWidth - width) / 2f;
        y = (viewHeight - height) / 2f;

        sidebarX = x + PAD;
        contentX = sidebarX + SIDEBAR + PAD;
        contentY = y + TITLE + PAD;
        contentWidth = x + width - PAD - contentX;
        contentHeight = y + height - PAD - contentY;

        // The search field fills the title bar between the brand and the right padding.
        searchX = x + 10f + GuiFont.width("TwoCrit", true, TITLE_TEXT_SCALE) + 12f;
        searchY = y + (TITLE - SearchField.HEIGHT) / 2f;
        searchWidth = Math.max(80f, x + width - PAD - searchX);
    }

    /** Sidebar rows shrink only on very short screens, so every row stays clickable. */
    float sidebarRow(int count) {
        if (count <= 0) return SIDEBAR_ROW;
        return Math.max(14f, Math.min(SIDEBAR_ROW, (contentHeight - 2f) / count));
    }

    /** The category under the cursor, or -1. */
    int sidebarIndex(float mx, float my, int count) {
        if (mx < sidebarX || mx > sidebarX + SIDEBAR
                || my < contentY || my > contentY + contentHeight) {
            return -1;
        }
        float row = sidebarRow(count);
        int index = (int) ((my - contentY) / row);
        return index >= 0 && index < count ? index : -1;
    }
}
