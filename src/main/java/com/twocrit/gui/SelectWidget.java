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

    private static final float ROW = 16f;
    private static final float ROW_BOX_INSET = 5f;
    private static final float ROW_TEXT_GAP = 5f;
    private static final float ROW_TEXT_RIGHT_PAD = 6f;
    private static final float ROW_TEXT_OFFSET =
            ROW_BOX_INSET + CHECK_BOX_SIZE + ROW_TEXT_GAP;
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
        if (ImGuiTheme.active()) {
            drawImGui(mx, my);
            return;
        }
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

    /** ImGui multi-select combo: the selection text in a sharp frame, the label on the left. */
    private void drawImGui(float mx, float my) {
        boolean open = Popups.isOpen(this);
        boolean hovered = contains(mx, my) || (open && insideList(mx, my));
        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6,
                RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);

        float fieldX = imGuiFieldX();
        float fieldW = imGuiFieldW();
        RenderUtil.drawRect(fieldX, y + 1f, fieldW, height - 2f,
                ImGuiTheme.frameBg(hovered, open));

        String value = trimToWidth(setting.getDisplayValue(), fieldW - 8f - 10f);
        RenderUtil.drawGuiString(value, fieldX + FIELD_PAD, RenderUtil.guiTextY(y, height),
                setting.getSelectedCount() == 0 ? ImGuiTheme.TEXT_DISABLED : ImGuiTheme.TEXT);
        ImGuiTheme.drawComboArrow(fieldX + fieldW - FIELD_PAD - 7f, y + height / 2f,
                ImGuiTheme.TEXT);
    }

    private float imGuiFieldX() {
        return x + 6f + RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 8f;
    }

    private float imGuiFieldW() {
        return Math.max(40f, x + width - 6f - imGuiFieldX());
    }

    private float rowHeight() {
        return ImGuiTheme.active() ? 18f : ROW;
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
        if (ImGuiTheme.active()) return Math.max(imGuiFieldW(), 80f);
        float widest = 0;
        for (String option : setting.getOptions()) {
            widest = Math.max(widest, RenderUtil.getGuiTextWidth(option));
        }
        return Math.min(230f, Math.max(fieldW(), widest + ROW_TEXT_OFFSET
                + ROW_TEXT_RIGHT_PAD));
    }

    private float listH() {
        return visibleRows() * rowHeight();
    }

    private float listX() {
        return ImGuiTheme.active() ? imGuiFieldX() : x + width - 6 - listW();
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

        boolean imGui = ImGuiTheme.active();
        float rowHeight = rowHeight();
        RenderUtil.drawRect(lx - 1, ly - 1, lw + 2, lh + 2,
                imGui ? ImGuiTheme.BORDER : Theme.POPUP_BORDER);
        RenderUtil.drawRect(lx, ly, lw, lh,
                imGui ? ImGuiTheme.POPUP_BG : Theme.POPUP_BG);

        int rows = visibleRows();
        for (int row = 0; row < rows; row++) {
            int index = firstVisible + row;
            if (index >= options.length) break;

            float rowY = ly + row * rowHeight;
            boolean selected = setting.isSelected(options[index]);
            boolean hovered = mx >= lx && mx <= lx + lw
                    && my >= rowY && my <= rowY + rowHeight;
            if (hovered) {
                if (imGui) {
                    RenderUtil.drawRect(lx, rowY, lw, rowHeight, ImGuiTheme.HEADER_HOVERED);
                } else {
                    RenderUtil.drawRect(lx + 1, rowY + 1, lw - 2, rowHeight - 2, Theme.HOVER);
                }
            }

            if (imGui) {
                float box = ImGuiTheme.CHECK_SIZE;
                ImGuiTheme.drawCheckBox(lx + 5f, rowY + (rowHeight - box) / 2f, box,
                        selected, hovered, false);
                RenderUtil.drawGuiString(trimToWidth(options[index], lw - 30f), lx + 27f,
                        RenderUtil.guiTextY(rowY, rowHeight), ImGuiTheme.TEXT);
            } else {
                float boxX = lx + ROW_BOX_INSET;
                float boxY = rowY + (rowHeight - CHECK_BOX_SIZE) / 2f;
                drawClickGuiCheckBox(boxX, boxY, selected);

                int color = selected ? Theme.ACCENT
                        : (hovered ? Theme.TEXT : Theme.TEXT_GRAY);
                RenderUtil.drawGuiString(
                        trimToWidth(options[index], lw - ROW_TEXT_OFFSET - ROW_TEXT_RIGHT_PAD),
                        lx + ROW_TEXT_OFFSET,
                        RenderUtil.guiTextY(rowY, rowHeight), color);
            }
        }

        if (options.length > rows) {
            float trackX = lx + lw - 4;
            float trackY = ly + 2;
            float trackH = lh - 4;
            RenderUtil.drawRect(trackX, trackY, imGui ? 3 : 2, trackH,
                    imGui ? ImGuiTheme.SCROLLBAR_BG : Theme.SCROLL_TRACK);
            float thumbH = Math.max(10f, trackH * rows / options.length);
            float maxScroll = maxFirstVisible();
            float t = maxScroll == 0 ? 0f : firstVisible / maxScroll;
            RenderUtil.drawRect(trackX, trackY + t * (trackH - thumbH), imGui ? 3 : 2,
                    thumbH, imGui ? ImGuiTheme.SCROLLBAR_GRAB : Theme.accentScrollStrong());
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
                int row = (int) ((my - listY()) / rowHeight());
                int index = firstVisible + row;
                if (row >= 0 && row < visibleRows() && index < setting.getOptions().length) {
                    setting.toggle(setting.getOptions()[index]);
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
