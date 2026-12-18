package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.ButtonSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;

/** A full-width settings row that performs its action when clicked. */
public class ButtonWidget extends Widget {

    private final ButtonSetting setting;

    public ButtonWidget(ButtonSetting setting) {
        this.setting = setting;
    }

    @Override
    public void draw(float mx, float my) {
        if (ImGuiTheme.active()) {
            boolean imHovered = contains(mx, my);
            RenderUtil.drawRect(x + 6f, y + 1f, Math.max(4f, width - 12f), height - 2f,
                    imHovered ? ImGuiTheme.BUTTON_HOVERED : ImGuiTheme.BUTTON);
            String imLabel = NameFormat.setting(setting);
            RenderUtil.drawGuiString(imLabel,
                    x + (width - RenderUtil.getGuiTextWidth(imLabel)) / 2f,
                    RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);
            return;
        }
        boolean hovered = contains(mx, my);
        float boxHeight = height - 3f;
        RenderUtil.drawRoundedRect(x + 6, y + 1, Math.max(4f, width - 12), boxHeight, 2.5f,
                hovered ? Theme.HOVER : Theme.TOGGLE_OFF);

        String label = NameFormat.setting(setting);
        RenderUtil.drawGuiString(label,
                x + width / 2f - RenderUtil.getGuiTextWidth(label) / 2f,
                RenderUtil.guiTextY(y + 1, boxHeight),
                hovered ? Theme.TEXT : Theme.TEXT_GRAY);
    }

    @Override
    public float getPreferredWidth() {
        return Math.max(110, RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 20);
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0) return false;
        setting.run();
        TwoCrit.scheduleSave();
        return true;
    }
}
