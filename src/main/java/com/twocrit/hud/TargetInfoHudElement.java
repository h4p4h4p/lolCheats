package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.module.Module;
import com.twocrit.module.TargetInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.EntityLivingBase;

/**
 * The TargetInfo panel as a normal HUD row. Until the user drags it, the card follows the
 * centre of the screen with the same offset Raven bS uses.
 */
public class TargetInfoHudElement extends HudElement {

    private static final int DEFAULT_OFFSET_X = 70;
    private static final int DEFAULT_OFFSET_Y = 45;

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean positioned;

    @Override
    public String getId() {
        return "targetInfo";
    }

    @Override
    public String getDisplayName() {
        return "TargetInfo";
    }

    @Override
    public int getWidth() {
        TargetInfo module = module();
        return module == null ? 0 : Math.round(module.getPanelWidth(module.getHeldTarget()));
    }

    @Override
    public int getHeight() {
        TargetInfo module = module();
        return module == null ? 0 : Math.round(module.getPanelHeight());
    }

    @Override
    public boolean isVisible() {
        TargetInfo module = module();
        return module != null && module.isEnabled() && module.getHeldTarget() != null;
    }

    /** The editor can pick the panel up while its module is switched on. */
    @Override
    public boolean isEnabled() {
        TargetInfo module = module();
        return module != null && module.isEnabled();
    }

    @Override
    public boolean drawsOwnBackground() {
        return true;
    }

    @Override
    public boolean hasStoredPosition() {
        return positioned;
    }

    @Override
    public int getX() {
        if (positioned) return x;
        ScaledResolution resolution = new ScaledResolution(mc);
        int left = (resolution.getScaledWidth() - getHitWidth()) / 2 + DEFAULT_OFFSET_X;
        return Math.max(0, Math.min(resolution.getScaledWidth() - getHitWidth(), left));
    }

    @Override
    public int getY() {
        if (positioned) return y;
        ScaledResolution resolution = new ScaledResolution(mc);
        int top = resolution.getScaledHeight() / 2 + DEFAULT_OFFSET_Y;
        return Math.max(0, Math.min(resolution.getScaledHeight() - getHitHeight(), top));
    }

    @Override
    public int getStoredX() {
        return positioned ? x : getX();
    }

    @Override
    public int getStoredY() {
        return positioned ? y : getY();
    }

    @Override
    public void setX(int value) {
        if (!positioned) {
            y = getY();
            positioned = true;
        }
        x = value;
    }

    @Override
    public void setY(int value) {
        if (!positioned) {
            x = getX();
            positioned = true;
        }
        y = value;
    }

    /** Restores both axes together so a config load cannot leave one side on its default. */
    public void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
        this.positioned = true;
    }

    @Override
    public void render(int x, int y) {
        TargetInfo module = module();
        if (module == null) return;

        EntityLivingBase target = module.getHeldTarget();
        if (target == null) {
            // The placeholder is an editor-only grab handle; normal play hides the panel.
            if (mc.currentScreen instanceof GuiChat) module.renderPlaceholder(x, y);
        } else {
            module.renderAt(target, x, y, module.getAlpha());
        }
    }

    private TargetInfo module() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("TargetInfo");
        return module instanceof TargetInfo ? (TargetInfo) module : null;
    }
}
