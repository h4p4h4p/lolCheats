package com.twocrit.module;

import com.twocrit.settings.ModeSetting;

/**
 * How the walk is kept consistent with a silent rotation.
 *
 * <p>A movement packet carries one position and one rotation. With a silent aim that rotation
 * is the aim, so the walk can only do one of two things: stay on the camera, or follow the
 * aim. Turning the keys into the aim's frame keeps the camera direction, which is the same
 * position untouched keys produce; the server never receives the keys, so that turn changes
 * nothing it can see.</p>
 *
 * <p>None and Silent keep the walk on the camera. Silent is the default and the name a config
 * normally carries; None is kept so an old config that selected it still loads. Strict walks
 * along the aim itself with the keys untouched, which is the mode that visibly changes the
 * direction of travel; with Scaffold that means walking toward the block being aimed at.</p>
 */
public class MoveFix extends Module {

    public static final String MODE_NONE = "None";
    public static final String MODE_SILENT = "Silent";
    public static final String MODE_STRICT = "Strict";

    private static MoveFix instance;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_NONE, MODE_SILENT, MODE_STRICT}, 1);

    public MoveFix() {
        super("MoveFix", Category.MOVEMENT);
        settings.add(modeSetting);
        instance = this;
    }

    /** The walk stays on the camera, but the keys are turned into the aim's frame. */
    public static boolean isSilent() {
        return selected(MODE_SILENT);
    }

    /** The walk itself follows the aim, with the keys untouched. */
    public static boolean isStrict() {
        return selected(MODE_STRICT);
    }

    /** Whether {@link com.twocrit.util.SilentLook} should install a movement window. */
    public static boolean isActive() {
        return isSilent() || isStrict();
    }

    private static boolean selected(String mode) {
        return instance != null && instance.isEnabled()
                && mode.equals(instance.modeSetting.getValue());
    }

    @Override
    public String getTag() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_SILENT : mode;
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
