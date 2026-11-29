package com.potassium.gui;

import com.potassium.Potassium;
import com.potassium.module.Module;
import com.potassium.util.RenderUtil;
import org.lwjgl.input.Keyboard;

public class BindWidget extends Widget {

    private final Module module;
    private boolean capturing;

    public BindWidget(Module module) {
        this.module = module;
    }

    @Override
    public void draw(float mx, float my) {
        RenderUtil.drawGuiString("Keybind", x + 6, RenderUtil.guiTextY(y, height), Theme.TEXT_GRAY);

        // Toggle/Hold switch: the command has always supported hold binds, but the GUI could
        // only show them. Clicking the chip flips the mode without listening for a key.
        String mode = module.isHoldBind() ? "Hold" : "Toggle";
        RenderUtil.drawRect(chipX(), y + 2, chipWidth(), height - 4, Theme.FIELD_BG);
        RenderUtil.drawGuiString(mode, chipX() + 4, RenderUtil.guiTextY(y, height),
                module.isHoldBind() ? Theme.ACCENT : Theme.TEXT_GRAY);

        String value;
        int color;
        if (capturing) {
            boolean blink = (System.currentTimeMillis() / 450L) % 2 == 0;
            value = "Listening...";
            color = blink ? Theme.ACCENT : Theme.TEXT_GRAY;
        } else {
            value = keyName();
            color = module.isEnabled() ? Theme.ACCENT : Theme.TEXT_GRAY;
        }

        float vw = RenderUtil.getGuiTextWidth(value);
        RenderUtil.drawGuiString(value, x + width - 6 - vw, RenderUtil.guiTextY(y, height), color);
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0) return false;
        if (mx >= chipX() && mx <= chipX() + chipWidth()) {
            module.setHoldBind(!module.isHoldBind());
            Potassium.scheduleSave();
            return true;
        }
        capturing = true;
        return true;
    }

    private float chipX() {
        return x + 6 + RenderUtil.getGuiTextWidth("Keybind") + 6;
    }

    private float chipWidth() {
        return RenderUtil.getGuiTextWidth(module.isHoldBind() ? "Hold" : "Toggle") + 8;
    }

    public boolean isCapturing() {
        return capturing;
    }

    public void setBind(int key) {
        module.setKey(key);
        capturing = false;
        Potassium.scheduleSave();
    }

    public void cancelCapture() {
        capturing = false;
    }

    public String keyName() {
        int key = module.getKey();
        if (key <= 0) return "None";
        String name = Keyboard.getKeyName(key);
        if (name == null || name.isEmpty()) name = "Key " + key;
        return module.isHoldBind() ? name + " (Hold)" : name;
    }

    @Override
    public float getPreferredWidth() {
        String longest = "Listening...";
        if (RenderUtil.getGuiTextWidth(keyName()) > RenderUtil.getGuiTextWidth(longest)) {
            longest = keyName();
        }
        float mode = Math.max(RenderUtil.getGuiTextWidth("Toggle"),
                RenderUtil.getGuiTextWidth("Hold")) + 8;
        return Math.max(110, RenderUtil.getGuiTextWidth("Keybind") + mode
                + RenderUtil.getGuiTextWidth(longest) + 32);
    }
}