package com.twocrit.module.scaffold;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;

import java.util.ArrayList;
import java.util.List;

/**
 * Coolware's Scaffold settings surface, group for group and row for row.
 *
 * <p>The module used to expose OpenAdjust's and Rise's option sets at once. This is the
 * replacement: the same six groups, the same option names and defaults, and only the child
 * rows Coolware shows for the selected mode are visible.</p>
 */
public final class ScaffoldSettings {

    public static final String TOWER_NONE = "None";
    public static final String TOWER_LEGIT = "Legit";
    public static final String TOWER_VANILLA = "Vanilla";

    public static final String SPRINT_NORMAL = "Normal";
    public static final String SPRINT_NONE = "None";

    public static final String SWAP_SILENT = "Silent";
    public static final String SWAP_LEGIT = "Legit";

    public static final String KEEP_Y_NONE = "None";
    public static final String KEEP_Y_VANILLA = "Vanilla";
    public static final String KEEP_Y_EXTRA = "Extra";
    public static final String KEEP_Y_TELLY = "Telly";
    public static final String KEEP_Y_EXTRA_TELLY = "ExtraTelly";

    public static final String ROTATION_NORMAL = "Normal";
    public static final String ROTATION_WATCHDOG = "Watchdog";
    public static final String ROTATION_TELLY_PLUS = "Telly_Plus";

    public static final String TELLY_HYPIXEL = "Hypixel";
    public static final String TELLY_GRIM = "Grim";
    public static final String TELLY_CUSTOM = "Custom";

    public static final String EASING_NORMAL = "Normal";
    public static final String EASING_IN_SINE = "Ease_In_Sine";
    public static final String EASING_OUT_SINE = "Ease_Out_Sine";
    public static final String EASING_IN_OUT_SINE = "Ease_In_Out_Sine";
    public static final String EASING_IN_QUAD = "Ease_In_Quad";
    public static final String EASING_OUT_QUAD = "Ease_Out_Quad";
    public static final String EASING_IN_OUT_QUAD = "Ease_In_Out_Quad";
    public static final String EASING_IN_CUBIC = "Ease_In_Cubic";
    public static final String EASING_OUT_CUBIC = "Ease_Out_Cubic";
    public static final String EASING_IN_OUT_CUBIC = "Ease_In_Out_Cubic";
    public static final String EASING_IN_QUART = "Ease_In_Quart";
    public static final String EASING_OUT_QUART = "Ease_Out_Quart";
    public static final String EASING_IN_OUT_QUART = "Ease_In_Out_Quart";
    public static final String EASING_IN_QUINT = "Ease_In_Quint";
    public static final String EASING_OUT_QUINT = "Ease_Out_Quint";
    public static final String EASING_IN_OUT_QUINT = "Ease_In_Out_Quint";
    public static final String EASING_IN_EXPO = "Ease_In_Expo";
    public static final String EASING_OUT_EXPO = "Ease_Out_Expo";
    public static final String EASING_IN_OUT_EXPO = "Ease_In_Out_Expo";
    public static final String EASING_IN_CIRC = "Ease_In_Circ";
    public static final String EASING_OUT_CIRC = "Ease_Out_Circ";
    public static final String EASING_IN_OUT_CIRC = "Ease_In_Out_Circ";
    public static final String EASING_IN_BACK = "Ease_In_Back";
    public static final String EASING_OUT_BACK = "Ease_Out_Back";
    public static final String EASING_IN_OUT_BACK = "Ease_In_Out_Back";
    public static final String EASING_IN_ELASTIC = "Ease_In_Elastic";
    public static final String EASING_OUT_ELASTIC = "Ease_Out_Elastic";
    public static final String EASING_IN_OUT_ELASTIC = "Ease_In_Out_Elastic";
    public static final String EASING_IN_BOUNCE = "Ease_In_Bounce";
    public static final String EASING_OUT_BOUNCE = "Ease_Out_Bounce";
    public static final String EASING_IN_OUT_BOUNCE = "Ease_In_Out_Bounce";

    private static final String CONDITIONS_GROUP = "Conditions";
    private static final String BASICS_GROUP = "Basics";
    private static final String TOWER_GROUP = "Tower";
    private static final String VISUALS_GROUP = "Visuals";
    private static final String SWAPPING_GROUP = "Swapping";
    private static final String BYPASS_GROUP = "Bypass";

    private final List<Setting> settings = new ArrayList<>();

    public final BooleanSetting blocksOnly;
    public final BooleanSetting movingBackwards;
    public final BooleanSetting rightClickOnly;
    public final BooleanSetting crouchDownOnly;
    public final BooleanSetting uncrouchAuto;
    public final BooleanSetting pitchRange;
    public final SliderSetting minPitch;
    public final SliderSetting maxPitch;

    public final SliderSetting blockReach;
    public final BooleanSetting prediction;
    public final SliderSetting expand;
    public final BooleanSetting useLargestStack;
    public final SliderSetting swapTime;
    public final BooleanSetting sameY;

    public final ModeSetting towerMode;
    public final ModeSetting sprintMode;
    public final ModeSetting keepY;
    public final BooleanSetting keepYonPress;
    public final BooleanSetting disableWhileJumpActive;
    public final BooleanSetting onlyOffGround;
    public final BooleanSetting onlyIfSpaceDown;
    public final BooleanSetting onlyTowerLookingUp;
    public final SliderSetting towerMinPitch;
    public final SliderSetting towerMaxPitch;

    public final BooleanSetting autoF5;
    public final BooleanSetting showTargetBlock;
    public final ColorSetting targetBlockColour;
    public final BooleanSetting showPreviousBlocks;
    public final SliderSetting showPreviousBlocksTime;
    public final BooleanSetting blockCounter;
    public final ModeSetting swapMode;

    public final BooleanSetting crouchOnEdge;
    public final BooleanSetting crouchInAir;
    public final BooleanSetting manualPlace;
    public final BooleanSetting rotate;
    public final ModeSetting bridgingMode;
    public final BooleanSetting onlyPlaceBest;
    public final BooleanSetting noDuplicateRot;
    public final BooleanSetting spaceDownOnly;
    public final ModeSetting tellyMode;
    public final BooleanSetting smoothRotationTelly;
    public final ModeSetting easingFunction;
    public final SliderSetting rotationTicks;
    public final SliderSetting tellyTicks;
    public final SliderSetting tellyPlaceDelay;
    public final SliderSetting tellyForwardTicks;

    public ScaffoldSettings() {
        blocksOnly = add(new BooleanSetting("Blocks Only", false), CONDITIONS_GROUP);
        movingBackwards = add(new BooleanSetting("Moving Backwards", false), CONDITIONS_GROUP);
        rightClickOnly = add(new BooleanSetting("Right Click Down", false), CONDITIONS_GROUP);
        crouchDownOnly = add(new BooleanSetting("Crouch Down", false), CONDITIONS_GROUP);
        uncrouchAuto = add(new BooleanSetting("Uncrouch", true), CONDITIONS_GROUP);
        pitchRange = add(new BooleanSetting("Pitch Range", false), CONDITIONS_GROUP);
        minPitch = add(new SliderSetting("Min Pitch", 35, -90, 90, 1), CONDITIONS_GROUP);
        maxPitch = add(new SliderSetting("Max Pitch", 90, -90, 90, 1), CONDITIONS_GROUP);

        blockReach = add(new SliderSetting("Block Place Reach", 4.5, 2, 6, 0.1), BASICS_GROUP);
        prediction = add(new BooleanSetting("Prediction", true), BASICS_GROUP);
        // The look-ahead has to be on by default: with 0 the target rank falls back to the
        // nearest cell around the feet and a side cell can beat the gap the player is walking
        // into, which is the missed-placement pattern this option exists to prevent.
        expand = add(new SliderSetting("Expand", 2.0, 0, 3, 0.5), BASICS_GROUP);
        useLargestStack = add(new BooleanSetting("Use Largest Stack", false), BASICS_GROUP);
        swapTime = add(new SliderSetting("Swap Time", 5, 1, 10, 1), BASICS_GROUP);
        sameY = add(new BooleanSetting("Same Y", false), BASICS_GROUP);

        towerMode = add(new ModeSetting("Tower Mode",
                new String[]{TOWER_NONE, TOWER_LEGIT, TOWER_VANILLA}, 1), TOWER_GROUP);
        onlyOffGround = add(new BooleanSetting("Only Off Ground", true), TOWER_GROUP);
        onlyIfSpaceDown = add(new BooleanSetting("Only If Space Down", true), TOWER_GROUP);
        onlyTowerLookingUp = add(new BooleanSetting("Tower Pitch Range", true), TOWER_GROUP);
        towerMinPitch = add(new SliderSetting("Tower Min Pitch", -90, -90, 90, 1), TOWER_GROUP);
        towerMaxPitch = add(new SliderSetting("Tower Max Pitch", 0, -90, 90, 1), TOWER_GROUP);

        sprintMode = add(new ModeSetting("Sprint",
                new String[]{SPRINT_NORMAL, SPRINT_NONE}, 0), null);

        // Coolware leaves Keep Y at the module's top level, outside the Tower group.
        keepY = add(new ModeSetting("Keep Y",
                new String[]{KEEP_Y_NONE, KEEP_Y_VANILLA, KEEP_Y_EXTRA,
                        KEEP_Y_TELLY, KEEP_Y_EXTRA_TELLY}, 0), null);
        keepYonPress = add(new BooleanSetting("Keep Y On Press", false), null);
        disableWhileJumpActive = add(new BooleanSetting("No Keep Y On Jump Potion", false), null);

        autoF5 = add(new BooleanSetting("Auto F5", true), VISUALS_GROUP);
        showTargetBlock = add(new BooleanSetting("Show Target Block", true), VISUALS_GROUP);
        targetBlockColour = add(new ColorSetting("Target Block Colour", 0xFFE39BF8), VISUALS_GROUP);
        showPreviousBlocks = add(new BooleanSetting("Show Previous Blocks", true), VISUALS_GROUP);
        showPreviousBlocksTime = add(new SliderSetting("Fade Time", 3000, 50, 10000, 50),
                VISUALS_GROUP);
        // The block counter is a HUD row owned by this module; leaving it on keeps the old look.
        blockCounter = add(new BooleanSetting("Block Counter", true), VISUALS_GROUP);
        // Swapping decides how the block slot is chosen: kept off the visible hotbar, or the
        // player's own hotbar slot moved onto it. Legit is the default because the hotbar
        // should show the block that Scaffold is using; Silent is the opt-in server-only swap.
        swapMode = add(new ModeSetting("Swap", "Swapping.Mode",
                new String[]{SWAP_SILENT, SWAP_LEGIT}, 1), SWAPPING_GROUP);

        crouchOnEdge = add(new BooleanSetting("Crouch On Edge", false), BYPASS_GROUP);
        crouchInAir = add(new BooleanSetting("Crouch In Air", false), BYPASS_GROUP);
        manualPlace = add(new BooleanSetting("Manual Place", false), BYPASS_GROUP);
        rotate = add(new BooleanSetting("Rotate", true), BYPASS_GROUP);
        bridgingMode = add(new ModeSetting("Rotation Mode",
                new String[]{ROTATION_NORMAL, ROTATION_WATCHDOG, ROTATION_TELLY_PLUS}, 0),
                BYPASS_GROUP);
        onlyPlaceBest = add(new BooleanSetting("Only Place Best", true), BYPASS_GROUP);
        noDuplicateRot = add(new BooleanSetting("No Duplicate Rot", true), BYPASS_GROUP);
        spaceDownOnly = add(new BooleanSetting("Only When Jumping", true), BYPASS_GROUP);
        tellyMode = add(new ModeSetting("Telly Mode",
                new String[]{TELLY_HYPIXEL, TELLY_GRIM, TELLY_CUSTOM}, 0), BYPASS_GROUP);
        smoothRotationTelly = add(new BooleanSetting("Smooth Rotation", true), BYPASS_GROUP);
        easingFunction = add(new ModeSetting("Easing", new String[]{
                EASING_NORMAL, EASING_IN_SINE, EASING_OUT_SINE, EASING_IN_OUT_SINE,
                EASING_IN_QUAD, EASING_OUT_QUAD, EASING_IN_OUT_QUAD,
                EASING_IN_CUBIC, EASING_OUT_CUBIC, EASING_IN_OUT_CUBIC,
                EASING_IN_QUART, EASING_OUT_QUART, EASING_IN_OUT_QUART,
                EASING_IN_QUINT, EASING_OUT_QUINT, EASING_IN_OUT_QUINT,
                EASING_IN_EXPO, EASING_OUT_EXPO, EASING_IN_OUT_EXPO,
                EASING_IN_CIRC, EASING_OUT_CIRC, EASING_IN_OUT_CIRC,
                EASING_IN_BACK, EASING_OUT_BACK, EASING_IN_OUT_BACK,
                EASING_IN_ELASTIC, EASING_OUT_ELASTIC, EASING_IN_OUT_ELASTIC,
                EASING_IN_BOUNCE, EASING_OUT_BOUNCE, EASING_IN_OUT_BOUNCE
        }, 17), BYPASS_GROUP);
        rotationTicks = add(new SliderSetting("Rotation Ticks", 3, 0, 5, 1), BYPASS_GROUP);
        tellyTicks = add(new SliderSetting("Telly Ticks", 1, 0, 5, 1), BYPASS_GROUP);
        tellyPlaceDelay = add(new SliderSetting("Telly Place Delay", 4, 0, 5, 1), BYPASS_GROUP);
        tellyForwardTicks = add(new SliderSetting("Telly Forward Ticks", 1, 0, 5, 1), BYPASS_GROUP);
    }

    private <T extends Setting> T add(T setting, String group) {
        setting.setGroup(group);
        settings.add(setting);
        return setting;
    }

    public List<Setting> getSettings() {
        return settings;
    }

    public boolean isVisible(Setting setting) {
        if (setting == uncrouchAuto) return crouchDownOnly.getValue();
        if (setting == minPitch || setting == maxPitch) return pitchRange.getValue();
        if (setting == swapTime) return useLargestStack.getValue();
        if (setting == keepYonPress || setting == disableWhileJumpActive) {
            return !KEEP_Y_NONE.equals(keepY.getValue());
        }
        if (setting == onlyOffGround || setting == onlyIfSpaceDown
                || setting == onlyTowerLookingUp) {
            return !TOWER_NONE.equals(towerMode.getValue());
        }
        if (setting == towerMinPitch || setting == towerMaxPitch) {
            return !TOWER_NONE.equals(towerMode.getValue()) && onlyTowerLookingUp.getValue();
        }
        if (setting == targetBlockColour) return showTargetBlock.getValue();
        if (setting == showPreviousBlocksTime) return showPreviousBlocks.getValue();
        if (setting == crouchInAir) return crouchOnEdge.getValue();
        if (setting == bridgingMode || setting == onlyPlaceBest
                || setting == noDuplicateRot) {
            return rotate.getValue();
        }
        if (setting == spaceDownOnly || setting == tellyMode) {
            return rotate.getValue() && isTellyMode();
        }
        if (setting == smoothRotationTelly) {
            return rotate.getValue() && isCustomTelly();
        }
        if (setting == easingFunction || setting == rotationTicks) {
            return rotate.getValue() && isCustomTelly() && smoothRotationTelly.getValue();
        }
        if (setting == tellyTicks || setting == tellyPlaceDelay
                || setting == tellyForwardTicks) {
            return rotate.getValue() && isCustomTelly();
        }
        return true;
    }

    private boolean isTellyMode() {
        String mode = bridgingMode.getValue();
        return ROTATION_WATCHDOG.equals(mode) || ROTATION_TELLY_PLUS.equals(mode);
    }

    private boolean isCustomTelly() {
        return isTellyMode() && TELLY_CUSTOM.equals(tellyMode.getValue());
    }

    public boolean isTellyPlus() {
        return ROTATION_TELLY_PLUS.equals(bridgingMode.getValue());
    }

    public boolean isWatchdog() {
        return ROTATION_WATCHDOG.equals(bridgingMode.getValue());
    }

    public boolean isKeepYExtra() {
        return KEEP_Y_EXTRA.equals(keepY.getValue()) || KEEP_Y_EXTRA_TELLY.equals(keepY.getValue());
    }

    public boolean isSprintNone() {
        return SPRINT_NONE.equals(sprintMode.getValue());
    }

    /** True when the block slot is switched on the server only, leaving the hotbar alone. */
    public boolean isSilentSwap() {
        return !SWAP_LEGIT.equals(swapMode.getValue());
    }

    public boolean isTellyKeepY() {
        return KEEP_Y_TELLY.equals(keepY.getValue()) || KEEP_Y_EXTRA_TELLY.equals(keepY.getValue());
    }

    public double blockReach() {
        return blockReach.getValue();
    }

    public int swapTime() {
        return Math.max(1, (int) Math.round(swapTime.getValue()));
    }

    public long previousBlocksTime() {
        return Math.max(0L, Math.round(showPreviousBlocksTime.getValue()));
    }

    public boolean smoothRotation() {
        if (TELLY_CUSTOM.equals(tellyMode.getValue())) return smoothRotationTelly.getValue();
        return TELLY_HYPIXEL.equals(tellyMode.getValue());
    }

    public String easing() {
        String selected = easingFunction.getValue();
        return selected == null ? EASING_OUT_EXPO : selected;
    }

    /** Hypixel and Grim carry their own easing; the menu's row only drives Custom. */
    public String easingForMode() {
        if (TELLY_HYPIXEL.equals(tellyMode.getValue())) return EASING_OUT_QUAD;
        if (TELLY_GRIM.equals(tellyMode.getValue())) return EASING_NORMAL;
        return easing();
    }

    public int tellyRotationTicks() {
        if (TELLY_HYPIXEL.equals(tellyMode.getValue())) return 3;
        if (TELLY_GRIM.equals(tellyMode.getValue())) return 0;
        return Math.max(0, (int) Math.round(rotationTicks.getValue()));
    }

    public int tellyTicksForMode() {
        if (TELLY_HYPIXEL.equals(tellyMode.getValue())) return 1;
        if (TELLY_GRIM.equals(tellyMode.getValue())) return 1;
        return Math.max(0, (int) Math.round(tellyTicks.getValue()));
    }

    public int tellyPlaceDelayForMode() {
        if (TELLY_HYPIXEL.equals(tellyMode.getValue())) return 1;
        if (TELLY_GRIM.equals(tellyMode.getValue())) return 0;
        return Math.max(0, (int) Math.round(tellyPlaceDelay.getValue()));
    }

    public int tellyForwardTicksForMode() {
        if (TELLY_HYPIXEL.equals(tellyMode.getValue())) return 1;
        if (TELLY_GRIM.equals(tellyMode.getValue())) return 0;
        return Math.max(0, (int) Math.round(tellyForwardTicks.getValue()));
    }
}
