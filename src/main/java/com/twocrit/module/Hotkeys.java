package com.twocrit.module;

/**
 * The bound modules and their keys as a HUD element. The element owns the position and the
 * generic HUD scale; this module owns the on/off switch.
 */
public class Hotkeys extends Module {

    public Hotkeys() {
        super("Hotkeys", Category.VISUALS);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
