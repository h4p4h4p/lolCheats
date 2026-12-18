package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.module.ArrayListModule;
import com.twocrit.module.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

/**
 * The enabled-module list as a normal HUD element. Until the user drags it, the list hangs on
 * the top-right corner, right-aligned to the same margin the module used to draw with.
 */
public class ArrayListHudElement extends HudElement {

    private static final int DEFAULT_MARGIN = 2;

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean positioned;

    @Override
    public String getId() {
        return "arraylist";
    }

    @Override
    public String getDisplayName() {
        return "Array List";
    }

    @Override
    public int getWidth() {
        ArrayListModule module = module();
        return module == null ? 0 : module.getListWidth();
    }

    @Override
    public int getHeight() {
        ArrayListModule module = module();
        return module == null ? 0 : module.getListHeight();
    }

    @Override
    public boolean isVisible() {
        ArrayListModule module = module();
        return module != null && module.isEnabled() && module.getListWidth() > 0;
    }

    /** The editor can pick the list up while its module is switched on. */
    @Override
    public boolean isEnabled() {
        ArrayListModule module = module();
        return module != null && module.isEnabled();
    }

    /** The rows paint no plate of their own; the HUD's generic plate is skipped too. */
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
        return Math.max(0, resolution.getScaledWidth() - getHitWidth() - DEFAULT_MARGIN);
    }

    @Override
    public int getY() {
        if (positioned) return y;
        return DEFAULT_MARGIN;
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
        ArrayListModule module = module();
        if (module != null) module.renderList(x, y);
    }

    private ArrayListModule module() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("Array List");
        return module instanceof ArrayListModule ? (ArrayListModule) module : null;
    }
}
