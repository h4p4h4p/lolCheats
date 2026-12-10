package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;

/** The four equipped armor pieces with their vanilla durability bars. */
public class ArmorHudElement extends HudElement {

    private static final int SLOT = 16;

    private final Minecraft mc = Minecraft.getMinecraft();

    public ArmorHudElement() {
        x = 2;
        y = 38;
    }

    @Override
    public String getId() {
        return "armor";
    }

    @Override
    public String getDisplayName() {
        return "Armor";
    }

    @Override
    public int getWidth() {
        return SLOT * 4;
    }

    @Override
    public int getHeight() {
        return SLOT;
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowArmor() && hasAnyArmor();
    }

    /**
     * The editor only shows the row while Armor is selected in the HUD Elements dropdown.
     * Being selected is enough to position it before the player has any armor; isVisible()
     * still requires actual armor for normal play.
     */
    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowArmor();
    }

    @Override
    public void render(int x, int y) {
        boolean drew = false;
        if (mc.thePlayer != null) {
            RenderUtil.GlState state = RenderUtil.saveGlState();
            try {
                GlStateManager.enableDepth();
                RenderHelper.enableGUIStandardItemLighting();
                for (int slot = 0; slot < 4; slot++) {
                    ItemStack stack = armor(slot);
                    if (stack == null) continue;
                    int px = x + slot * SLOT;
                    mc.getRenderItem().renderItemAndEffectIntoGUI(stack, px, y);
                    mc.getRenderItem().renderItemOverlayIntoGUI(
                            mc.fontRendererObj, stack, px, y, null);
                    drew = true;
                }
                RenderHelper.disableStandardItemLighting();
            } finally {
                RenderUtil.restoreGlState(state);
            }
        }
        if (!drew) {
            // Normal play never draws an empty armor row; this is the editor's grab handle.
            RenderUtil.drawGuiString(getDisplayName(), x, y, Theme.TEXT_FAINT);
        }
    }

    /** Slot 0 is the helmet, matching the left-to-right order the element draws. */
    private ItemStack armor(int slot) {
        if (mc.thePlayer == null) return null;
        ItemStack[] armor = mc.thePlayer.inventory.armorInventory;
        if (armor == null || armor.length < 4) return null;
        return armor[3 - slot];
    }

    private boolean hasAnyArmor() {
        for (int slot = 0; slot < 4; slot++) {
            if (armor(slot) != null) return true;
        }
        return false;
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
