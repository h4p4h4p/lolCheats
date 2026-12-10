package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;

/** The server ping counter, toggled by the HUD module's Ping setting. */
public class PingHudElement extends HudElement {

    private final Minecraft mc = Minecraft.getMinecraft();

    public PingHudElement() {
        x = 2;
        y = 44;
    }

    @Override
    public String getId() {
        return "ping";
    }

    @Override
    public String getDisplayName() {
        return "Ping";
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
        return hud != null && hud.isEnabled() && hud.shouldShowPing();
    }

    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowPing();
    }

    @Override
    public void render(int x, int y) {
        String ping = Integer.toString(ping());
        RenderUtil.drawGuiStringShadow(ping, x, y, Theme.ACCENT);
        RenderUtil.drawGuiStringShadow(" ms", x + RenderUtil.getGuiTextWidth(ping), y,
                Theme.TEXT_GRAY);
    }

    private int ping() {
        if (mc.thePlayer == null || mc.getNetHandler() == null) return 0;
        NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(mc.thePlayer.getUniqueID());
        return info == null ? 0 : Math.max(0, info.getResponseTime());
    }

    private String label() {
        return ping() + " ms";
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
