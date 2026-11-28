package com.potassium.hud;

import com.potassium.Potassium;
import com.potassium.gui.Theme;
import com.potassium.module.HUD;
import com.potassium.module.Module;
import com.potassium.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Mouse;

/** A WASD block with LMB/RMB below it, lit while each key is held. */
public class KeystrokesHudElement extends HudElement {

    private static final int KEY = 14;
    private static final int GAP = 2;
    private static final int UNIT = KEY + GAP;
    private static final int MOUSE_WIDTH = UNIT * 2 - GAP;

    private final Minecraft mc = Minecraft.getMinecraft();

    public KeystrokesHudElement() {
        x = 2;
        y = 78;
    }

    @Override
    public String getId() {
        return "keystrokes";
    }

    @Override
    public String getDisplayName() {
        return "Keystrokes";
    }

    @Override
    public int getWidth() {
        return UNIT * 4 - GAP;
    }

    @Override
    public int getHeight() {
        return UNIT * 3 - GAP;
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowKeystrokes() && mc.thePlayer != null;
    }

    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowKeystrokes();
    }

    @Override
    public void render(int x, int y) {
        key(x + UNIT, y, KEY, "W", mc.gameSettings.keyBindForward.isKeyDown());
        key(x, y + UNIT, KEY, "A", mc.gameSettings.keyBindLeft.isKeyDown());
        key(x + UNIT, y + UNIT, KEY, "S", mc.gameSettings.keyBindBack.isKeyDown());
        key(x + UNIT * 2, y + UNIT, KEY, "D", mc.gameSettings.keyBindRight.isKeyDown());
        key(x, y + UNIT * 2, MOUSE_WIDTH, "LMB", Mouse.isButtonDown(0));
        key(x + UNIT * 2, y + UNIT * 2, MOUSE_WIDTH, "RMB", Mouse.isButtonDown(1));
    }

    private void key(float kx, float ky, float width, String label, boolean pressed) {
        RenderUtil.drawRoundedRect(kx, ky, width, KEY, 2.5f,
                pressed ? Theme.ACCENT : Theme.TOGGLE_OFF);
        RenderUtil.drawGuiString(label,
                kx + width / 2f - RenderUtil.getGuiTextWidth(label) / 2f,
                RenderUtil.guiTextY(ky, KEY),
                pressed ? Theme.TEXT : Theme.TEXT_GRAY);
    }

    private HUD hudModule() {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return null;
        Module module = Potassium.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
