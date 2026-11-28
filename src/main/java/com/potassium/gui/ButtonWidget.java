package com.potassium.gui;

import com.potassium.Potassium;
import com.potassium.settings.ButtonSetting;
import com.potassium.util.RenderUtil;

/** A full-width settings row that performs its action when clicked. */
public class ButtonWidget extends Widget {

    private final ButtonSetting setting;

    public ButtonWidget(ButtonSetting setting) {
        this.setting = setting;
    }

    @Override
    public void draw(float mx, float my) {
        boolean hovered = contains(mx, my);
        float boxHeight = height - 3f;
        RenderUtil.drawRoundedRect(x + 6, y + 1, Math.max(4f, width - 12), boxHeight, 2.5f,
                hovered ? Theme.HOVER : Theme.TOGGLE_OFF);

        String label = setting.getName();
        RenderUtil.drawGuiString(label,
                x + width / 2f - RenderUtil.getGuiTextWidth(label) / 2f,
                RenderUtil.guiTextY(y + 1, boxHeight),
                hovered ? Theme.TEXT : Theme.TEXT_GRAY);
    }

    @Override
    public float getPreferredWidth() {
        return Math.max(110, RenderUtil.getGuiTextWidth(setting.getName()) + 20);
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0) return false;
        setting.run();
        Potassium.scheduleSave();
        return true;
    }
}
