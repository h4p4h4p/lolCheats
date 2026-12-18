package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.command.CommandManager;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.renderer.GlStateManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the HUD elements that modules draw: the Array List, TargetInfo, Hotkeys,
 * Scaffold's block counter and the PacketGraph panel. Every element has its own position,
 * which on-canvas editing moves and the config persists.
 */
public class HudManager {

    private final HotkeysHudElement hotkeys = new HotkeysHudElement();
    private final ScaffoldBlocksHudElement scaffoldBlocks = new ScaffoldBlocksHudElement();
    private final ArrayListHudElement arrayList = new ArrayListHudElement();
    private final TargetInfoHudElement targetInfo = new TargetInfoHudElement();
    private final PacketGraphHudElement packetGraph = new PacketGraphHudElement();
    private final List<HudElement> elements = new ArrayList<>();
    /** One visibility read per element per frame; the draw pass used to repeat it. */
    private boolean[] visibleCache = new boolean[0];

    public HudManager() {
        elements.add(hotkeys);
        elements.add(scaffoldBlocks);
        elements.add(arrayList);
        elements.add(targetInfo);
        elements.add(packetGraph);
    }

    public HotkeysHudElement getHotkeys() {
        return hotkeys;
    }

    public ScaffoldBlocksHudElement getScaffoldBlocks() {
        return scaffoldBlocks;
    }

    public ArrayListHudElement getArrayList() {
        return arrayList;
    }

    public TargetInfoHudElement getTargetInfo() {
        return targetInfo;
    }

    public PacketGraphHudElement getPacketGraph() {
        return packetGraph;
    }

    public List<HudElement> getElements() {
        return elements;
    }

    public void render() {
        HUD hud = hudModule();
        if (hud != null && !CommandManager.rainbow) hud.applyAccent();

        // One state snapshot for the whole HUD instead of one per text string; the per-string
        // glGet snapshot was the largest frame cost with OptiFine installed.
        if (visibleCache.length != elements.size()) visibleCache = new boolean[elements.size()];
        for (int i = 0; i < visibleCache.length; i++) {
            visibleCache[i] = elements.get(i).isVisible();
        }

        GuiFont.beginBatch();
        try {
            // Shadows first, then all text, so one element's shadow can never cover another
            // element's text when the user places two HUD rows close together.
            for (int i = 0; i < visibleCache.length; i++) {
                if (visibleCache[i]) drawScaledShadow(elements.get(i));
            }
            for (int i = 0; i < visibleCache.length; i++) {
                if (visibleCache[i]) renderScaled(elements.get(i));
            }
        } finally {
            GuiFont.endBatch();
        }
    }

    /** Called while editing, which draws hidden elements too so they can be positioned. */
    public void renderEditable(HudElement element) {
        drawScaledShadow(element);
        renderScaled(element);
    }

    private void drawScaledShadow(HudElement element) {
        float scale = element.getScale();
        if (scale == 1.0f) {
            drawShadow(element);
            return;
        }
        pushScale(element, scale);
        try {
            drawShadow(element);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void renderScaled(HudElement element) {
        float scale = element.getScale();
        if (scale == 1.0f) {
            element.render(element.getX(), element.getY());
            return;
        }
        pushScale(element, scale);
        try {
            element.render(element.getX(), element.getY());
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void pushScale(HudElement element, float scale) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(element.getX(), element.getY(), 0.0F);
        GlStateManager.scale(scale, scale, 1.0F);
        GlStateManager.translate(-element.getX(), -element.getY(), 0.0F);
    }

    /**
     * Puts the configured plate behind the element's text. None draws no backing at all.
     */
    private void drawShadow(HudElement element) {
        if (element.drawsOwnBackground()) return;
        int w = element.getWidth();
        int h = element.getHeight();
        if (w <= 0 || h <= 0) return;

        HUD hud = hudModule();
        if (hud != null && !hud.showsPanelBackground()) return;
        RenderUtil.drawHudShadow(element.getX(), element.getY(), w, h);
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
