package com.potassium.hud;

import com.potassium.Potassium;
import com.potassium.gui.Theme;
import com.potassium.module.Module;
import com.potassium.module.Scaffold;
import com.potassium.util.RenderUtil;

/**
 * The Scaffold block counter: how many blocks this bridge has placed, and how many the hotbar
 * can still place. Its toggle lives in Scaffold's Render group rather than the HUD module's,
 * because the number only means anything while the module is on and placing.
 */
public class ScaffoldBlocksHudElement extends HudElement {

    public ScaffoldBlocksHudElement() {
        x = 2;
        y = 44;
    }

    @Override
    public String getId() {
        return "scaffoldBlocks";
    }

    @Override
    public String getDisplayName() {
        return "Scaffold Blocks";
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
        Scaffold scaffold = scaffold();
        return scaffold != null && scaffold.isEnabled() && scaffold.isBlockCountHud();
    }

    @Override
    public boolean isEnabled() {
        Scaffold scaffold = scaffold();
        return scaffold != null && scaffold.isBlockCountHud();
    }

    @Override
    public void render(int x, int y) {
        Scaffold scaffold = scaffold();
        if (scaffold == null) return;
        String placed = Integer.toString(scaffold.getPlacedBlocks());
        RenderUtil.drawGuiStringShadow(placed, x, y, Theme.ACCENT);
        RenderUtil.drawGuiStringShadow(suffix(scaffold),
                x + RenderUtil.getGuiTextWidth(placed), y, Theme.TEXT_GRAY);
    }

    private String label() {
        Scaffold scaffold = scaffold();
        return scaffold == null ? "" : scaffold.getPlacedBlocks() + suffix(scaffold);
    }

    private String suffix(Scaffold scaffold) {
        int remaining = scaffold.placeableBlocks();
        String left = remaining == Integer.MAX_VALUE ? "inf" : Integer.toString(remaining);
        String text = " placed \u00b7 " + left + " left";
        int budget = scaffold.getBlockBudget();
        return budget > 0 ? text + " \u00b7 " + budget : text;
    }

    private Scaffold scaffold() {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return null;
        Module module = Potassium.INSTANCE.moduleManager.getModule("Scaffold");
        return module instanceof Scaffold ? (Scaffold) module : null;
    }
}
