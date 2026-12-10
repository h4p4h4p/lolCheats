package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.SelectSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;

/**
 * Multi-select dropdown. The list is drawn after every panel, the same way the mode
 * dropdown is, so it is not covered by the settings rows below it.
 */
public class SelectWidget extends Widget implements Popups.Popup {

    private static final float ROW = 13f;
    private static final float CARET_W = 4f;
    private static final float CARET_H = 3f;
    private static final float FIELD_PAD = 4f;
    private static final int MAX_ROWS = 8;

    private final SelectSetting setting;
    private int firstVisible;
    private float bottomLimit = Float.MAX_VALUE;

    public SelectWidget(SelectSetting setting) {
        this.setting = setting;
    }

    @Override
    public void draw(float mx, float my) {
        boolean hovered = contains(mx, my) || (Popups.isOpen(this) && insideList(mx, my));
        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6, RenderUtil.guiTextY(y, height), hovered ? Theme.TEXT : Theme.TEXT_GRAY);

        float fieldX = x + width - 6 - fieldW();
        int fieldColor = Popups.isOpen(this) ? Theme.accentField() : Theme.FIELD_BG;
        RenderUtil.drawRect(fieldX, y + 1, fieldW(), height - 2, fieldColor);

        String value = setting.getDisplayValue();
        int valueColor = setting.getSelectedCount() == 0 ? Theme.TEXT_GRAY
                : (hovered ? Theme.ACCENT : Theme.TEXT);
        RenderUtil.drawGuiString(value, fieldX + FIELD_PAD, RenderUtil.guiTextY(y, height), valueColor);

        float caretX = fieldX + fieldW() - FIELD_PAD - CARET_W;
        float caretY = y + height / 2f - CARET_H / 2f;
        int caretColor = hovered ? Theme.ACCENT : Theme.TEXT_GRAY;
        if (Popups.isOpen(this)) {
            RenderUtil.drawRect(caretX, caretY + 2, CARET_W, 1, caretColor);
        } else {
            RenderUtil.drawRect(caretX, caretY, CARET_W, 1, caretColor);
            RenderUtil.drawRect(caretX + 1, caretY + 1, CARET_W - 2, 1, caretColor);
        }
    }

    private float fieldW() {
        return Math.max(38f, RenderUtil.getGuiTextWidth(setting.getDisplayValue())
                + 10 + CARET_W + FIELD_PAD);
    }

    private int visibleRows() {
        return Math.min(setting.getOptions().length, MAX_ROWS);
    }

    private int maxFirstVisible() {
        return Math.max(0, setting.getOptions().length - visibleRows());
    }

    private float listW() {
        float widest = 0;
        for (String option : setting.getOptions()) {
            widest = Math.max(widest, RenderUtil.getGuiTextWidth(option));
        }
        return Math.min(230f, Math.max(fieldW(), widest + 20));
    }

    private float listH() {
        return visibleRows() * ROW;
    }

    private float listX() {
        return x + width - 6 - listW();
    }

    /** Opens upward when the list would run off the bottom of the screen. */
    private float listY() {
        float below = y + height;
        float ly = below + listH() <= bottomLimit ? below : y - listH();
        return Math.max(4f, ly);
    }

    private boolean insideList(float mx, float my) {
        return mx >= listX() && mx <= listX() + listW()
                && my >= listY() && my <= listY() + listH();
    }

    @Override
    public boolean popupScroll(float mx, float my, int wheel) {
        if (!insideList(mx, my)) return false;
        if (wheel == 0) return true;
        firstVisible += wheel > 0 ? -1 : 1;
        firstVisible = Math.max(0, Math.min(maxFirstVisible(), firstVisible));
        return true;
    }

    @Override
    public void drawPopup(float mx, float my, float bottomLimit) {
        this.bottomLimit = bottomLimit;

        float lx = listX();
        float ly = listY();
        float lw = listW();
        float lh = listH();
        String[] options = setting.getOptions();

        RenderUtil.drawRect(lx - 1, ly - 1, lw + 2, lh + 2, Theme.POPUP_BORDER);
        RenderUtil.drawRect(lx, ly, lw, lh, Theme.POPUP_BG);

        int rows = visibleRows();
        for (int row = 0; row < rows; row++) {
            int index = firstVisible + row;
            if (index >= options.length) break;

            float rowY = ly + row * ROW;
            boolean selected = setting.isSelected(options[index]);
            boolean hovered = mx >= lx && mx <= lx + lw && my >= rowY && my <= rowY + ROW;
            if (hovered) {
                RenderUtil.drawRect(lx + 1, rowY + 1, lw - 2, ROW - 2, Theme.HOVER);
            }

            float boxX = lx + 5;
            RenderUtil.drawRect(boxX, rowY + 3, 7, 7, selected ? Theme.ACCENT : Theme.TOGGLE_OFF);
            if (selected) RenderUtil.drawRect(boxX + 2, rowY + 5, 3, 3, Theme.KNOB);

            int color = selected ? Theme.ACCENT : (hovered ? Theme.TEXT : Theme.TEXT_GRAY);
            RenderUtil.drawGuiString(trimToWidth(options[index], lw - 22), lx + 15, RenderUtil.guiTextY(rowY, ROW), color);
        }

        if (options.length > rows) {
            float trackX = lx + lw - 4;
            float trackY = ly + 2;
            float trackH = lh - 4;
            RenderUtil.drawRect(trackX, trackY, 2, trackH, Theme.SCROLL_TRACK);
            float thumbH = Math.max(10f, trackH * rows / options.length);
            float maxScroll = maxFirstVisible();
            float t = maxScroll == 0 ? 0f : firstVisible / maxScroll;
            RenderUtil.drawRect(trackX, trackY + t * (trackH - thumbH), 2, thumbH,
                    Theme.accentScrollStrong());
        }
    }

    private String trimToWidth(String text, float maxWidth) {
        if (RenderUtil.getGuiTextWidth(text) <= maxWidth) return text;
        String ellipsis = "...";
        while (text.length() > 0 && RenderUtil.getGuiTextWidth(text + ellipsis) > maxWidth) {
            text = text.substring(0, text.length() - 1);
        }
        return text + ellipsis;
    }

    @Override
    public boolean popupClick(float mx, float my, int button) {
        if (button != 0) {
            Popups.close();
            return true;
        }
        if (insideList(mx, my)) {
            float lx = listX();
            float lw = listW();
            // Leave the scrollbar strip alone; scrolling is done with the mouse wheel.
            if (mx < lx + lw - 5) {
                int row = (int) ((my - listY()) / ROW);
                int index = firstVisible + row;
                if (row >= 0 && row < visibleRows() && index < setting.getOptions().length) {
                    setting.toggle(setting.getOptions()[index]);
                    // A selection can reveal or hide other settings (ESP's Show ESP).
                    if (setting.isLayoutAffecting() && TwoCrit.INSTANCE != null
                            && TwoCrit.INSTANCE.clickGui != null) {
                        TwoCrit.INSTANCE.clickGui.invalidateLayout();
                    }
                    TwoCrit.scheduleSave();
                }
            }
            return true;
        }
        Popups.close();
        return true;
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0) return false;
        if (Popups.isOpen(this)) {
            Popups.close();
            return true;
        }
        firstVisible = 0;
        Popups.open(this);
        return true;
    }

    @Override
    public float getPreferredWidth() {
        return Math.max(120, RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 14 + fieldW());
    }
}
