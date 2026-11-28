package com.potassium.hud;

import com.potassium.module.Notepad;
import net.minecraft.client.Minecraft;

/**
 * The Notepad's place on the HUD.
 *
 * <p>It draws in game and on the chat HUD editor's canvas; the ClickGUI paints its own
 * editable copy from the same element position. Other screens hide it, and an empty notepad
 * has nothing to show in game, so it only appears once text exists.</p>
 */
public class NotepadHudElement extends HudElement {

    private final Minecraft mc = Minecraft.getMinecraft();

    public NotepadHudElement() {
        x = 2;
        y = 130;
    }

    @Override
    public String getId() {
        return "notepad";
    }

    @Override
    public String getDisplayName() {
        return "Notepad";
    }

    @Override
    public int getWidth() {
        Notepad notepad = module();
        return notepad == null ? 0 : (int) Math.ceil(notepad.getPanelWidth());
    }

    @Override
    public int getHeight() {
        Notepad notepad = module();
        return notepad == null ? 0 : (int) Math.ceil(notepad.getPanelHeight());
    }

    @Override
    public boolean isVisible() {
        Notepad notepad = module();
        return notepad != null && notepad.isEnabled() && !notepad.getText().isEmpty()
                && mc.currentScreen == null;
    }

    @Override
    public boolean isEnabled() {
        Notepad notepad = module();
        return notepad != null && notepad.isEnabled();
    }

    @Override
    public void render(int x, int y) {
        Notepad notepad = module();
        if (notepad != null) notepad.render(x, y, false);
    }

    private Notepad module() {
        return Notepad.instance();
    }
}
