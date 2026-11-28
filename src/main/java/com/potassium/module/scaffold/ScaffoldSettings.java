package com.potassium.module.scaffold;

import com.potassium.module.Scaffold;
import com.potassium.settings.BooleanSetting;
import com.potassium.settings.KeySetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.RangeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;

import java.util.ArrayList;
import java.util.List;

/**
 * OpenAdjust's {@code ScaffoldSettings}: the same options in the same groups, with the four
 * modes it ships. A mode's capability mask hides the options that would do nothing on it.
 */
public final class ScaffoldSettings {

    public static final String MODE_NORMAL = "Normal";
    public static final String MODE_HYPIXEL = "Hypixel";
    public static final String MODE_REWOUND = "Rewound";
    public static final String MODE_NCP = "NCP";

    public static final String ROTATION_STEP = "Step";
    public static final String ROTATION_LINEAR = "Linear";
    public static final String ROTATION_INSTANT = "Instant";
    public static final String ROTATION_ORGANIC = "Organic";

    public static final String KEEP_Y_NONE = "None";
    public static final String KEEP_Y_ON = "On";
    public static final String KEEP_Y_JUMP_KEY = "Jump Key";

    public static final String TOWER_NORMAL = "Normal";
    public static final String TOWER_STOP = "Stop";
    public static final String TOWER_CENTER = "Center";

    private static final String ROTATIONS_GROUP = "Rotations";
    private static final String ADDONS_GROUP = "Addons";
    private static final String CLIENTSIDE_GROUP = "Clientside";
    private static final String RENDER_GROUP = "Render";
    private static final String SNEAKING_GROUP = "Sneaking";
    private static final String SPRINT_GROUP = "Allow sprint";
    private static final String KEEP_Y_GROUP = "Keep Y";
    private static final String TOWER_GROUP = "Tower";
    private static final String PREDICTION_GROUP = "Prediction";

    private final List<Setting> settings = new ArrayList<>();
    private final Scaffold module;

    public final ScaffoldMode normal;
    public final ScaffoldMode hypixel;
    public final ScaffoldMode rewound;
    public final ScaffoldMode ncp;

    public final ModeSetting mode;
    public final RangeSetting cps;
    public final BooleanSetting rotationsEnabled;
    public final ModeSetting rotationMode;
    public final RangeSetting horizontalSpeed;
    public final RangeSetting verticalSpeed;
    public final SliderSetting organicSpeed;
    public final SliderSetting organicDrift;
    public final SliderSetting organicJitter;
    public final BooleanSetting snap;
    public final BooleanSetting stableYaw;
    public final BooleanSetting raycast;
    public final BooleanSetting swing;
    public final BooleanSetting clientsideSwap;
    public final BooleanSetting changeSlot;
    public final BooleanSetting waitForClick;
    public final SliderSetting extend;
    public final BooleanSetting safeWalkSneak;
    public final SliderSetting unsneakDelay;
    public final SliderSetting earlySneak;
    public final SliderSetting sneakSpeed;
    public final BooleanSetting allowSprint;
    public final ModeSetting keepY;
    public final BooleanSetting autoJump;
    public final BooleanSetting ascendOnJump;
    public final BooleanSetting towerEnabled;
    public final KeySetting towerBind;
    public final ModeSetting towerMovement;
    public final BooleanSetting prediction;
    public final SliderSetting bootstrapBackoff;
    public final SliderSetting predictionCutoff;
    public final SliderSetting warmupPlacements;
    public final BooleanSetting blockPlacements;
    public final BooleanSetting blockCountHud;
    public final SliderSetting blockBudget;

    public ScaffoldSettings(Scaffold module) {
        this.module = module;

        normal = new NormalScaffoldMode();
        hypixel = new HypixelScaffoldMode();
        rewound = new RewoundScaffoldMode();
        ncp = new NcpScaffoldMode();
        normal.attach(module, MODE_NORMAL, 62);
        hypixel.attach(module, MODE_HYPIXEL, 14);
        rewound.attach(module, MODE_REWOUND, 62);
        ncp.attach(module, MODE_NCP, 62);

        mode = new ModeSetting("Mode",
                new String[]{MODE_NORMAL, MODE_HYPIXEL, MODE_REWOUND, MODE_NCP}, 0);
        add(mode);

        cps = new RangeSetting("CPS", 9, 13, 1, 20, 1);
        add(cps);

        rotationsEnabled = grouped(new BooleanSetting("Rotations", true), ROTATIONS_GROUP);
        rotationMode = grouped(new ModeSetting("Rotation Mode",
                new String[]{ROTATION_STEP, ROTATION_LINEAR, ROTATION_INSTANT, ROTATION_ORGANIC}, 0),
                ROTATIONS_GROUP);
        horizontalSpeed = grouped(new RangeSetting("Horizontal Speed", 180, 180, 0, 180, 1),
                ROTATIONS_GROUP);
        verticalSpeed = grouped(new RangeSetting("Vertical Speed", 180, 180, 0, 180, 1),
                ROTATIONS_GROUP);
        // OpenAdjust's Organic hand model, as a rotation mode of its own: speed limit, sine
        // drift and jitter instead of the linear/step caps.
        organicSpeed = grouped(new SliderSetting("Organic Speed", 60, 10, 180, 1), ROTATIONS_GROUP);
        organicDrift = grouped(new SliderSetting("Organic Drift", 1.2, 0.5, 2.0, 0.1),
                ROTATIONS_GROUP);
        organicJitter = grouped(new SliderSetting("Organic Jitter", 0.12, 0.0, 0.3, 0.01),
                ROTATIONS_GROUP);
        snap = grouped(new BooleanSetting("Snap", false), ROTATIONS_GROUP);
        stableYaw = grouped(new BooleanSetting("Stable Yaw", true), ROTATIONS_GROUP);
        raycast = grouped(new BooleanSetting("Raycast", true), ROTATIONS_GROUP);

        swing = grouped(new BooleanSetting("Swing", true), CLIENTSIDE_GROUP);
        clientsideSwap = grouped(new BooleanSetting("Clientside Swap", false), CLIENTSIDE_GROUP);
        changeSlot = grouped(new BooleanSetting("Change Slot", true), ADDONS_GROUP);
        waitForClick = grouped(new BooleanSetting("Wait for Click", false), ADDONS_GROUP);
        extend = grouped(new SliderSetting("Extend", 0, 0, 3, 1), ADDONS_GROUP);

        safeWalkSneak = grouped(new BooleanSetting("Sneak", false), SNEAKING_GROUP);
        unsneakDelay = grouped(new SliderSetting("Un-sneak Delay", 0, 0, 5, 1), SNEAKING_GROUP);
        earlySneak = grouped(new SliderSetting("Early Sneak", 0, 0, 5, 1), SNEAKING_GROUP);
        // Walk speed while the module holds the sneak key: vanilla's 0.3 fraction is divided
        // out and this one applied instead, so 1 walks at full speed and 0.2 creeps.
        sneakSpeed = grouped(new SliderSetting("Sneak Speed", 0.2, 0.2, 1.0, 0.05),
                SNEAKING_GROUP);

        allowSprint = grouped(new BooleanSetting("Allow Sprint", true), SPRINT_GROUP);

        // Keep Y holds the bridge on the level it started on. Jump Key lets go of that level
        // while the jump key is down, so a step up is a deliberate jump.
        keepY = grouped(new ModeSetting("Keep Y",
                new String[]{KEEP_Y_NONE, KEEP_Y_ON, KEEP_Y_JUMP_KEY}, 0), KEEP_Y_GROUP);
        autoJump = grouped(new BooleanSetting("Auto Jump", true), KEEP_Y_GROUP);
        ascendOnJump = grouped(new BooleanSetting("Ascend on Jump", true), KEEP_Y_GROUP);

        towerEnabled = grouped(new BooleanSetting("Tower", false), TOWER_GROUP);
        towerBind = grouped(new KeySetting("Tower Bind", KeySetting.NONE), TOWER_GROUP);
        towerMovement = grouped(new ModeSetting("Tower Movement",
                new String[]{TOWER_NORMAL, TOWER_STOP, TOWER_CENTER}, 0), TOWER_GROUP);

        // The position prediction from the older Scaffold: lead the feet by the part of a tick
        // the placement is still in flight, with a cutoff and a warmup so a fresh bridge does
        // not guess too far on its first blocks.
        prediction = grouped(new BooleanSetting("Prediction", true), PREDICTION_GROUP);
        bootstrapBackoff = grouped(new SliderSetting("Bootstrap Backoff", 0.2, 0.0, 0.4, 0.05),
                PREDICTION_GROUP);
        predictionCutoff = grouped(new SliderSetting("Prediction Cutoff Distance",
                0.05, 0.0, 0.3, 0.01), PREDICTION_GROUP);
        warmupPlacements = grouped(new SliderSetting("Warmup Placements", 2, 0, 4, 1),
                PREDICTION_GROUP);

        blockPlacements = grouped(new BooleanSetting("Block Placements", false), RENDER_GROUP);
        blockCountHud = grouped(new BooleanSetting("Block Count HUD", true), RENDER_GROUP);
        blockBudget = grouped(new SliderSetting("Block Budget", 0, 0, 512, 1), RENDER_GROUP);
    }

    private <T extends Setting> T grouped(T setting, String group) {
        setting.setGroup(group);
        add(setting);
        return setting;
    }

    private void add(Setting setting) {
        settings.add(setting);
    }

    public List<Setting> getSettings() {
        return settings;
    }

    public ScaffoldMode mode() {
        switch (mode.getIndex()) {
            case 1:
                return hypixel;
            case 2:
                return rewound;
            case 3:
                return ncp;
            default:
                return normal;
        }
    }

    /**
     * Rows that would do nothing on the selected mode are hidden, the way OpenAdjust's expand
     * settings grey themselves out for a mode without the matching capability.
     */
    public boolean isVisible(Setting setting) {
        if (setting == rotationMode || setting == horizontalSpeed || setting == verticalSpeed
                || setting == organicSpeed || setting == organicDrift || setting == organicJitter
                || setting == snap || setting == stableYaw || setting == raycast) {
            if (!rotationsEnabled.getValue()) return false;
            if (setting == organicSpeed || setting == organicDrift || setting == organicJitter) {
                return ROTATION_ORGANIC.equals(rotationMode.getValue());
            }
            if (setting == horizontalSpeed || setting == verticalSpeed) {
                return !ROTATION_INSTANT.equals(rotationMode.getValue())
                        && !ROTATION_ORGANIC.equals(rotationMode.getValue());
            }
            if (setting == snap) return mode().canSnap();
            return true;
        }
        if (setting == unsneakDelay || setting == earlySneak || setting == sneakSpeed) {
            return safeWalkSneak.getValue();
        }
        if (setting == allowSprint) return mode().has(ScaffoldMode.CAP_SPRINT);
        if (setting == keepY) return mode().has(ScaffoldMode.CAP_KEEP_Y);
        if (setting == autoJump || setting == ascendOnJump) {
            return isKeepY() && mode().has(ScaffoldMode.CAP_KEEP_Y);
        }
        if (setting == towerEnabled) return mode().has(ScaffoldMode.CAP_TOWER);
        if (setting == towerBind) return towerEnabled.getValue();
        if (setting == towerMovement) {
            return towerEnabled.getValue() && mode().has(ScaffoldMode.CAP_TOWER_MOVEMENT);
        }
        if (setting == extend) return mode().has(ScaffoldMode.CAP_EXTEND);
        if (setting == clientsideSwap) return changeSlot.getValue();
        if (setting == bootstrapBackoff || setting == predictionCutoff
                || setting == warmupPlacements) {
            return prediction.getValue();
        }
        return true;
    }

    public boolean isRotationsEnabled() {
        return rotationsEnabled.getValue();
    }

    public String getRotationMode() {
        return rotationMode.getValue();
    }

    public double getOrganicSpeed() {
        return organicSpeed.getValue();
    }

    public double getOrganicDrift() {
        return organicDrift.getValue();
    }

    public double getOrganicJitter() {
        return organicJitter.getValue();
    }

    public boolean isSnap() {
        return snap.getValue();
    }

    public boolean isStableYaw() {
        return stableYaw.getValue();
    }

    public boolean isRaycast() {
        return raycast.getValue();
    }

    /** OpenAdjust's clientside swing: the client does the swing, not the placement packet. */
    public boolean isSwing() {
        return swing.getValue();
    }

    public boolean isClientsideSwap() {
        return changeSlot.getValue() && clientsideSwap.getValue();
    }

    public boolean isChangeSlot() {
        return changeSlot.getValue();
    }

    /** Kept for the placement code's older name for the clientside swap. */
    public boolean isSilentSwitch() {
        return isClientsideSwap();
    }

    public boolean isWaitForClick() {
        return waitForClick.getValue();
    }

    public boolean isBlockPlacements() {
        return blockPlacements.getValue();
    }

    public boolean isPrediction() {
        return prediction.getValue();
    }

    public double getBootstrapBackoff() {
        return bootstrapBackoff.getValue();
    }

    public double getPredictionCutoff() {
        return predictionCutoff.getValue();
    }

    public double getWarmupPlacements() {
        return warmupPlacements.getValue();
    }

    public boolean isBlockCountHud() {
        return blockCountHud.getValue();
    }

    /** Blocks the bridge may still place; zero means unlimited. */
    public int getBlockBudget() {
        return (int) Math.round(blockBudget.getValue());
    }

    public int getCpsLow() {
        return (int) Math.round(cps.getLow());
    }

    public int getCpsHigh() {
        return (int) Math.round(cps.getHigh());
    }

    public double getExtend() {
        if (!mode().has(ScaffoldMode.CAP_EXTEND)) return 0.0D;
        if (mode() instanceof RewoundScaffoldMode) {
            return isTower() && isTowerKeyDown() ? 2.0D : 1.0D;
        }
        return extend.getValue();
    }

    public boolean isSafeWalkSneak() {
        return safeWalkSneak.getValue();
    }

    public double getUnsneakDelay() {
        return unsneakDelay.getValue();
    }

    public double getEarlySneak() {
        return earlySneak.getValue();
    }

    public double getSneakSpeed() {
        return sneakSpeed.getValue();
    }

    public boolean isAllowSprint() {
        return allowSprint.getValue() && mode().has(ScaffoldMode.CAP_SPRINT);
    }

    public boolean isKeepY() {
        return !KEEP_Y_NONE.equals(keepY.getValue()) && mode().has(ScaffoldMode.CAP_KEEP_Y);
    }

    public boolean isKeepYJumpKey() {
        return KEEP_Y_JUMP_KEY.equals(keepY.getValue());
    }

    public boolean isAutoJump() {
        return autoJump.getValue();
    }

    public boolean isAscendOnJump() {
        return ascendOnJump.getValue();
    }

    public boolean isTower() {
        return towerEnabled.getValue() && mode().has(ScaffoldMode.CAP_TOWER);
    }

    public boolean isTowerKeyDown() {
        if (towerBind.isBound()) return towerBind.isDown();
        return module.isJumpKeyDown();
    }

    public String getTowerMovement() {
        return towerMovement.getValue();
    }
}
