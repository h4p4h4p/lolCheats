package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;

import java.util.Locale;

/** The measured client tick rate, toggled by the HUD module's TPS setting. */
public class TpsHudElement extends HudElement {

    private final HudManager manager;

    public TpsHudElement(HudManager manager) {
        this.manager = manager;
        x = 2;
        y = 54;
    }

    @Override
    public String getId() {
        return "tps";
    }

    @Override
    public String getDisplayName() {
        return "TPS";
    }

    @Override
    public int getWidth() {
        return RenderUtil.getGuiTextWidthInt(label());
    }

    @Override
    public int getHeight() {
        return RenderUtil.getGuiTextHeightInt();
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowTps();
    }

    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowTps();
    }

    @Override
    public void render(int x, int y) {
        String tps = String.format(Locale.ROOT, "%.1f", manager.getTicksPerSecond());
        RenderUtil.drawGuiStringShadow(tps, x, y, Theme.ACCENT);
        RenderUtil.drawGuiStringShadow(" TPS", x + RenderUtil.getGuiTextWidth(tps), y,
                Theme.TEXT_GRAY);
    }

    private String label() {
        return String.format(Locale.ROOT, "%.1f", manager.getTicksPerSecond()) + " TPS";
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
