package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.module.Module;
import com.twocrit.util.BindKeys;
import com.twocrit.util.RenderUtil;

public class BindWidget extends Widget {

    /** The bind row listening for a key, if any; the mouse poller reads it each tick. */
    private static BindWidget listening;

    private final Module module;
    private boolean capturing;

    public BindWidget(Module module) {
        this.module = module;
    }

    @Override
    public void draw(float mx, float my) {
        if (ImGuiTheme.active()) {
            drawImGui(mx, my);
            return;
        }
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

    /** ImGui bind row: a label, a mode button and a key button. */
    private void drawImGui(float mx, float my) {
        boolean hovered = contains(mx, my);
        RenderUtil.drawGuiString("Keybind", x + 6, RenderUtil.guiTextY(y, height),
                ImGuiTheme.TEXT);

        String mode = module.isHoldBind() ? "Hold" : "Toggle";
        float modeWidth = chipWidth();
        float modeX = chipX();
        boolean modeHovered = mx >= modeX && mx <= modeX + modeWidth
                && my >= y && my <= y + height;
        RenderUtil.drawRect(modeX, y + 1f, modeWidth, height - 2f,
                modeHovered ? ImGuiTheme.BUTTON_HOVERED : ImGuiTheme.BUTTON);
        RenderUtil.drawGuiString(mode, modeX + 6f, RenderUtil.guiTextY(y, height),
                ImGuiTheme.TEXT);

        String key = capturing ? "Press a key" : keyName();
        float keyWidth = Math.max(52f, RenderUtil.getGuiTextWidth(key) + 12f);
        float keyX = modeX - 4f - keyWidth;
        RenderUtil.drawRect(keyX, y + 1f, keyWidth, height - 2f,
                capturing ? ImGuiTheme.BUTTON_ACTIVE
                        : (hovered ? ImGuiTheme.BUTTON_HOVERED : ImGuiTheme.BUTTON));
        RenderUtil.drawGuiString(key,
                keyX + (keyWidth - RenderUtil.getGuiTextWidth(key)) / 2f,
                RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (button != 0) return false;
        if (mx >= chipX() && mx <= chipX() + chipWidth()) {
            module.setHoldBind(!module.isHoldBind());
            TwoCrit.scheduleSave();
            return true;
        }
        KeyWidget.clearCapture();
        if (listening != null && listening != this) listening.capturing = false;
        listening = this;
        capturing = true;
        return true;
    }

    /** The bind row waiting for a key or mouse button, or null. */
    public static BindWidget capturing() {
        return listening;
    }

    public static void clearCapture() {
        if (listening != null) {
            listening.capturing = false;
            listening = null;
        }
    }

    /**
     * Binds a listening row from a GUI mouse press. Buttons 2-4 are MB3-MB5; the press is
     * consumed so the same click cannot also toggle a module or a favourite.
     */
    public static boolean bindMouseButton(int button) {
        if (button < 2 || button > 4) return false;
        if (listening != null) {
            listening.setBind(-100 + button);
            return true;
        }
        KeyWidget key = KeyWidget.capturing();
        if (key != null) {
            key.setKey(-100 + button);
            return true;
        }
        return false;
    }

    private float chipX() {
        if (ImGuiTheme.active()) {
            return x + width - 6f - chipWidth();
        }
        return x + 6 + RenderUtil.getGuiTextWidth("Keybind") + 6;
    }

    private float chipWidth() {
        return RenderUtil.getGuiTextWidth(module.isHoldBind() ? "Hold" : "Toggle")
                + (ImGuiTheme.active() ? 12f : 8f);
    }

    public boolean isCapturing() {
        return capturing;
    }

    public void setBind(int key) {
        module.setKey(key);
        capturing = false;
        if (listening == this) listening = null;
        TwoCrit.scheduleSave();
    }

    public String keyName() {
        int key = module.getKey();
        if (!BindKeys.isBound(key)) return "None";
        String name = BindKeys.name(key);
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