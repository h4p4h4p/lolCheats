package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.module.Module;
import com.twocrit.module.PacketGraph;

/** The PacketGraph panel as a normal draggable and scalable HUD row. */
public class PacketGraphHudElement extends HudElement {

    public PacketGraphHudElement() {
        x = 2;
        y = 62;
    }

    @Override
    public String getId() {
        return "packetGraph";
    }

    @Override
    public String getDisplayName() {
        return "PacketGraph";
    }

    @Override
    public int getWidth() {
        PacketGraph module = module();
        return module == null ? 0 : module.getPanelWidth();
    }

    @Override
    public int getHeight() {
        PacketGraph module = module();
        return module == null ? 0 : module.getPanelHeight();
    }

    @Override
    public boolean isVisible() {
        PacketGraph module = module();
        return module != null && module.isEnabled();
    }

    /** The editor can pick the panel up while its module is switched on. */
    @Override
    public boolean isEnabled() {
        return isVisible();
    }

    @Override
    public boolean drawsOwnBackground() {
        return true;
    }

    @Override
    public void render(int x, int y) {
        PacketGraph module = module();
        if (module != null && module.isEnabled()) module.renderAt(x, y);
    }

    private PacketGraph module() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("PacketGraph");
        return module instanceof PacketGraph ? (PacketGraph) module : null;
    }
}
