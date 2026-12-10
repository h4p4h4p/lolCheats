package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;

/** The client watermark, optionally replaced by the HUD's custom text. */
public class WatermarkHudElement extends HudElement {

    private final Minecraft mc = Minecraft.getMinecraft();

    public WatermarkHudElement() {
        x = 2;
        y = 2;
    }

    @Override
    public String getId() {
        return "watermark";
    }

    @Override
    public String getDisplayName() {
        return "Watermark";
    }

    @Override
    public int getWidth() {
        HUD hud = hudModule();
        String custom = hud == null ? "" : hud.getWatermarkText();
        if (!custom.isEmpty()) return RenderUtil.getGuiTextWidthInt(custom);
        return RenderUtil.getGuiTextWidthInt("[" + TwoCrit.NAME + " v" + TwoCrit.VERSION
                + " - " + playerName() + "]");
    }

    @Override
    public int getHeight() {
        return RenderUtil.getGuiTextHeightInt();
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowWatermark();
    }

    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowWatermark();
    }

    @Override
    public void render(int x, int y) {
        HUD hud = hudModule();
        String custom = hud == null ? "" : hud.getWatermarkText();
        if (!custom.isEmpty()) {
            RenderUtil.drawGuiStringShadow(custom, x, y, Theme.ACCENT);
            return;
        }

        String prefix = "[";
        String suffix = " v" + TwoCrit.VERSION + " - " + playerName() + "]";
        RenderUtil.drawGuiStringShadow(prefix, x, y, 0xFFFFFFFF);
        float cursor = x + RenderUtil.getGuiTextWidth(prefix);
        RenderUtil.drawGuiStringShadow(TwoCrit.NAME, cursor, y, Theme.ACCENT);
        cursor += RenderUtil.getGuiTextWidth(TwoCrit.NAME);
        RenderUtil.drawGuiStringShadow(suffix, cursor, y, 0xFFFFFFFF);
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }

    private String playerName() {
        return mc.thePlayer != null ? mc.thePlayer.getName() : mc.getSession().getUsername();
    }
}
