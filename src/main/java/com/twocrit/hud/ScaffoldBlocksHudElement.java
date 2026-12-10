package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.Module;
import com.twocrit.module.Scaffold;
import com.twocrit.util.RenderUtil;

/** The Scaffold block counter: blocks placed and blocks left in the hotbar. */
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
        if (!isVisible()) return 0;
        Scaffold scaffold = scaffold();
        return RenderUtil.getGuiTextWidthInt(
                scaffold.getPlacedBlocks() + suffix(scaffold));
    }

    @Override
    public int getHeight() {
        return isVisible() ? lineHeight() : 0;
    }

    @Override
    public boolean isVisible() {
        Scaffold scaffold = scaffold();
        return scaffold != null && scaffold.isEnabled() && scaffold.showsBlockCounter();
    }

    @Override
    public boolean isEnabled() {
        return isVisible();
    }

    @Override
    public void render(int x, int y) {
        if (!isVisible()) return;
        Scaffold scaffold = scaffold();

        String placed = Integer.toString(scaffold.getPlacedBlocks());
        RenderUtil.drawGuiStringShadow(placed, x, y, Theme.ACCENT);
        RenderUtil.drawGuiStringShadow(suffix(scaffold),
                x + RenderUtil.getGuiTextWidth(placed), y, Theme.TEXT_GRAY);
    }

    private int lineHeight() {
        return RenderUtil.getGuiTextHeightInt() + 1;
    }

    private String suffix(Scaffold scaffold) {
        int remaining = scaffold.placeableBlocks();
        String left = remaining == Integer.MAX_VALUE ? "inf" : Integer.toString(remaining);
        return " placed \u00b7 " + left + " left";
    }

    private Scaffold scaffold() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("Scaffold");
        return module instanceof Scaffold ? (Scaffold) module : null;
    }
}
