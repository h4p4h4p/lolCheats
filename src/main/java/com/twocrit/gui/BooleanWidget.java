package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;

public class BooleanWidget extends Widget {

    private final BooleanSetting setting;

    public BooleanWidget(BooleanSetting setting) {
        this.setting = setting;
    }

    @Override
    public void draw(float mx, float my) {
        if (ImGuiTheme.active()) {
            drawImGui(mx, my);
            return;
        }

        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6, RenderUtil.guiTextY(y, height), Theme.TEXT_GRAY);

        float bx = x + width - CHECK_BOX_SIZE - 6f;
        float by = y + (height - CHECK_BOX_SIZE) / 2f;
        drawClickGuiCheckBox(bx, by, setting.getValue());
    }

    private void drawImGui(float mx, float my) {
        boolean hovered = contains(mx, my);
        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6,
                RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);
        float box = ImGuiTheme.CHECK_SIZE;
        ImGuiTheme.drawCheckBox(x + width - 6f - box, y + (height - box) / 2f, box,
                setting.getValue(), hovered, false);
    }

    @Override
    public float getPreferredWidth() {
        return Math.max(110, RenderUtil.getGuiTextWidth(NameFormat.setting(setting))
                + 6 + CHECK_BOX_SIZE + 6 + 6);
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0) return false;
        setting.toggle();
        TwoCrit.scheduleSave();
        return true;
    }
}