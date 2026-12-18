package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.Module;
import com.twocrit.module.Scaffold;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;

/** Brutality's Scaffold block counter: the held block icon and the blocks left. */
public class ScaffoldBlocksHudElement extends HudElement {

    private static final int ICON = 16;
    private static final int GAP = 4;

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
        return (scaffold.counterStack() != null ? ICON + GAP : 0)
                + RenderUtil.getGuiTextWidthInt(text(scaffold));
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
        ItemStack stack = scaffold.counterStack();
        int textX = x;
        if (stack != null) {
            RenderUtil.GlState state = RenderUtil.saveGlState();
            try {
                Minecraft.getMinecraft().getRenderItem().renderItemIntoGUI(stack, x, y - 4);
            } finally {
                RenderUtil.restoreGlState(state);
            }
            textX += ICON + GAP;
        }
        RenderUtil.drawGuiStringShadow(text(scaffold), textX, y, Theme.ACCENT);
    }

    private int lineHeight() {
        return RenderUtil.getGuiTextHeightInt() + 1;
    }

    private static String text(Scaffold scaffold) {
        if (scaffold == null) return "Blocks: 0";
        return "Blocks: " + scaffold.placeableBlocks();
    }

    private Scaffold scaffold() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("Scaffold");
        return module instanceof Scaffold ? (Scaffold) module : null;
    }
}
