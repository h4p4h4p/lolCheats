package com.twocrit.gui;

import com.twocrit.module.HUD;

/**
 * Shared size unit for the menu screens. The interface is authored at a 2 px/unit design scale
 * and drawn at 80% of it; the HUD's GUI Scale setting multiplies this value, so the menu can be
 * made larger without touching Minecraft's own setting.
 */
final class GuiMetrics {

    /** Physical pixels per menu unit at 100% GUI Scale. */
    private static final float BASE_PIXELS_PER_UNIT = 1.6f;

    private GuiMetrics() {
    }

    /** The active scale, from the HUD's GUI Scale setting. */
    static float pixelsPerUnit() {
        HUD hud = HUD.get();
        return hud == null ? BASE_PIXELS_PER_UNIT : BASE_PIXELS_PER_UNIT * hud.getGuiScale();
    }
}
