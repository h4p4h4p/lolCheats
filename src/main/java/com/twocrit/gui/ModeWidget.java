package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.ModeSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;

/**
 * Mode picker as a dropdown. The open list is drawn from {@link #drawOpenPopup} rather than from
 * {@link #draw}, because a widget's own draw happens while the panel is still laying out the rows
 * below it - the list would be painted over by the next setting. ClickGUI runs the popup pass once
 * every panel has drawn, which puts the list on top of everything.
 */
public class ModeWidget extends Widget implements Popups.Popup {

    private static final float ROW = 13f;
    private static final float CARET_W = 4f;
    private static final float CARET_H = 3f;
    private static final float FIELD_PAD = 4f;

    private final ModeSetting setting;

    public ModeWidget(ModeSetting setting) {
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
        int valueColor = setting.isUnset() ? Theme.TEXT_GRAY : (hovered ? Theme.ACCENT : Theme.TEXT);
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

    /** ImGui combo: a sharp blue field with a white down arrow, the label on the left. */
    private void drawImGui(float mx, float my) {
        boolean open = Popups.isOpen(this);
        boolean hovered = contains(mx, my) || (open && insideList(mx, my));
        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6,
                RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);

        float fieldX = imGuiFieldX();
        float fieldW = imGuiFieldW();
        RenderUtil.drawRect(fieldX, y + 1f, fieldW, height - 2f,
                ImGuiTheme.frameBg(hovered, open));

        String value = setting.getDisplayValue();
        RenderUtil.drawGuiString(value, fieldX + FIELD_PAD, RenderUtil.guiTextY(y, height),
                setting.isUnset() ? ImGuiTheme.TEXT_DISABLED : ImGuiTheme.TEXT);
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
        return Math.max(28f, RenderUtil.getGuiTextWidth(setting.getDisplayValue()) + 10 + CARET_W + FIELD_PAD);
    }

    private float listX() {
        return ImGuiTheme.active() ? imGuiFieldX() : x + width - 6 - listW();
    }

    private float listW() {
        if (ImGuiTheme.active()) return imGuiFieldW();
        float widest = RenderUtil.getGuiTextWidth(ModeSetting.UNSET_LABEL);
        for (String option : setting.getOptions()) {
            widest = Math.max(widest, RenderUtil.getGuiTextWidth(option));
        }
        return Math.max(fieldW(), widest + 12);
    }

    private float listH() {
        // One row per option. The unset row is not offered - picking a mode is the point of the list.
        return setting.getOptions().length * rowHeight();
    }

    private boolean insideList(float mx, float my) {
        return mx >= listX() && mx <= listX() + listW() && my >= listY() && my <= listY() + listH();
    }

    /** Opens upward when the list would run off the bottom of the screen. */
    private float listY() {
        float below = y + height;
        return below + listH() <= bottomLimit ? below : y - listH();
    }

    private float bottomLimit = Float.MAX_VALUE;

    @Override
    public void drawPopup(float mx, float my, float bottomLimit) {
        this.bottomLimit = bottomLimit;

        float lx = listX();
        float ly = listY();
        String[] options = setting.getOptions();

        boolean imGui = ImGuiTheme.active();
        float rowHeight = rowHeight();
        RenderUtil.drawRect(lx - 1, ly - 1, listW() + 2, listH() + 2,
                imGui ? ImGuiTheme.BORDER : Theme.POPUP_BORDER);
        RenderUtil.drawRect(lx, ly, listW(), listH(),
                imGui ? ImGuiTheme.POPUP_BG : Theme.POPUP_BG);

        for (int i = 0; i < options.length; i++) {
            float rowY = ly + i * rowHeight;
            boolean selected = setting.getIndex() == i;
            boolean hovered = mx >= lx && mx <= lx + listW()
                    && my >= rowY && my <= rowY + rowHeight;
            if (hovered) {
                if (imGui) {
                    RenderUtil.drawRect(lx, rowY, listW(), rowHeight, ImGuiTheme.HEADER_HOVERED);
                } else {
                    RenderUtil.drawRect(lx + 1, rowY + 1, listW() - 2, rowHeight - 2,
                            Theme.HOVER);
                }
            }
            int color = imGui ? ImGuiTheme.TEXT
                    : (selected ? Theme.ACCENT : (hovered ? Theme.TEXT : Theme.TEXT_GRAY));
            RenderUtil.drawGuiString(options[i], lx + (imGui ? 7 : 5),
                    RenderUtil.guiTextY(rowY, rowHeight), color);
            if (selected && !imGui) {
                RenderUtil.drawRect(lx + listW() - 4, rowY + rowHeight / 2f - 1, 2, 2,
                        Theme.ACCENT);
            }
        }
    }

    @Override
    public boolean popupClick(float mx, float my, int button) {
        if (insideList(mx, my)) {
            int i = (int) ((my - listY()) / rowHeight());
            if (i >= 0 && i < setting.getOptions().length) {
                setting.setIndex(i);
                TwoCrit.scheduleSave();
            }
            Popups.close();
            return true;
        }
        Popups.close();
        return true;
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0 && button != 1) return false;
        if (Popups.isOpen(this)) {
            Popups.close();
            return true;
        }
        Popups.open(this);
        return true;
    }

    @Override
    public float getPreferredWidth() {
        float widest = RenderUtil.getGuiTextWidth(ModeSetting.UNSET_LABEL);
        for (String option : setting.getOptions()) {
            widest = Math.max(widest, RenderUtil.getGuiTextWidth(option));
        }
        // Wide enough for the label, the widest option once opened, and the caret.
        return Math.max(120, RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 14 + widest + 10 + CARET_W);
    }
}
