package com.twocrit.module.scaffold;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;

import java.util.ArrayList;
import java.util.List;

/**
 * Moon Client 4.1.1's ScaffoldWalk settings.
 *
 * <p>The rows, defaults, ranges, group order and visibility rules are the source's. Moon's
 * integer rows are sliders here because this client has no integer setting; the effective
 * value is rounded to the same whole number Moon uses.</p>
 *
 * <p>The Mode row is this client's addition. Normal keeps Moon's walk bridging; Telly adds
 * sprint-jump bridging on top of it.</p>
 */
public final class ScaffoldSettings {

    public static final String MODE_NORMAL = "Normal";
    public static final String MODE_TELLY = "Telly";

    public static final String EDGE_SIMPLE = "Simple";
    public static final String EDGE_BOX = "Box";

    public static final String TOWER_HYPIXEL = "Hypixel";
    public static final String TOWER_NCP = "NCP";

    public static final String TOWER_WHEN_MOVING = "Moving";
    public static final String TOWER_WHEN_JUMPING = "Jumping";

    public static final String SPRINT_NORMAL = "Normal";
    public static final String SPRINT_HYPIXEL = "Hypixel";

    public static final String SAFE_NONE = "None";
    public static final String SAFE_NORMAL = "Normal";
    public static final String SAFE_JUMP = "Jump";

    public static final String ROTATION_BRUTEFORCE = "Bruteforce";
    public static final String ROTATION_CALCULATED = "Calculated";
    public static final String ROTATION_BACKWARDS = "Backwards (180\u00b0)";
    public static final String ROTATION_STATIC = "Static";
    public static final String ROTATION_ECONOMIC = "Economic";

    public static final String SNEAK_EDGE = "Edge";
    public static final String SNEAK_DISTANCE = "Traveled distance";
    public static final String SNEAK_DELAY = "Delay";

    private final List<Setting> settings = new ArrayList<Setting>();

    public final ModeSetting mode;
    public final ModeSetting edgeDetection;
    public final SliderSetting edgeBoxSize;
    public final SliderSetting searchRadius;
    public final BooleanSetting switchToBlock;
    public final BooleanSetting switchSilently;

    public final BooleanSetting tower;
    public final ModeSetting towerMode;
    public final ModeSetting towerWhen;

    public final BooleanSetting keepY;
    public final BooleanSetting allowSprinting;
    public final BooleanSetting slowSprint;
    public final BooleanSetting unSprintOnPlace;
    public final BooleanSetting breezlyPattern;
    public final SliderSetting breezlyDelay;
    public final BooleanSetting limitSpeed;
    public final SliderSetting speedLimit;
    public final ModeSetting sprintMode;
    public final ModeSetting safeWalkMode;

    public final SelectSetting sneakMethods;
    public final SliderSetting minSneakDuration;
    public final SliderSetting maxSneakDuration;
    public final SliderSetting sneakActivationDelay;
    public final SliderSetting sneakActivationDistance;

    public final BooleanSetting swingAfterPlace;
    public final BooleanSetting raytrace;
    public final SliderSetting missClickChance;
    public final SliderSetting doubleClickChance;

    public final BooleanSetting rotate;
    public final BooleanSetting backOnStart;
    public final BooleanSetting keepRotation;
    public final BooleanSetting onlyRotateIfRequired;
    public final BooleanSetting middlePoint;
    public final BooleanSetting useSensitivity;
    public final ModeSetting rotationMode;
    public final SliderSetting rotationSpeed;

    public final BooleanSetting blockCounter;

    public ScaffoldSettings() {
        // Normal bridges while the player walks. Telly only places during a sprint jump, so
        // the first tick after the jump is empty and every other air tick gets one block.
        mode = add(new ModeSetting("Mode", new String[]{MODE_NORMAL, MODE_TELLY}, 0),
                "General Settings");
        edgeDetection = add(new ModeSetting("Edge detection",
                new String[]{EDGE_SIMPLE, EDGE_BOX}, 0), "General Settings");
        edgeBoxSize = add(new SliderSetting("Edge box size", 0.25D, 0.05D, 0.3D, 0.025D),
                "General Settings");
        searchRadius = add(new SliderSetting("Search radius", 3.5D, 1.0D, 6.0D, 0.5D),
                "General Settings");
        switchToBlock = add(new BooleanSetting("Switch to block", true), "General Settings");
        switchSilently = add(new BooleanSetting("Switch silently", false), "General Settings");

        swingAfterPlace = add(new BooleanSetting("Swing after place", false),
                "Placement Settings");
        raytrace = add(new BooleanSetting("Raytrace", true), "Placement Settings");
        missClickChance = add(new SliderSetting("Miss click chance", 0.0D, 0.0D, 100.0D, 1.0D),
                "Placement Settings");
        doubleClickChance = add(new SliderSetting("Double click chance", 10.0D, 1.0D, 100.0D,
                1.0D), "Placement Settings");

        tower = add(new BooleanSetting("Tower", false), "Movement Settings");
        towerMode = add(new ModeSetting("Tower Mode",
                new String[]{TOWER_HYPIXEL, TOWER_NCP}, 0), "Movement Settings");
        towerWhen = add(new ModeSetting("Tower When",
                new String[]{TOWER_WHEN_MOVING, TOWER_WHEN_JUMPING}, 0),
                "Movement Settings");

        keepY = add(new BooleanSetting("Maintain same y", false), "Movement Settings");
        allowSprinting = add(new BooleanSetting("Allow sprinting", false), "Movement Settings");
        slowSprint = add(new BooleanSetting("Slow Sprint", true), "Movement Settings");
        unSprintOnPlace = add(new BooleanSetting("Un-sprint on place", false),
                "Movement Settings");
        breezlyPattern = add(new BooleanSetting("Breezly pattern", false), "Movement Settings");
        breezlyDelay = add(new SliderSetting("Breezly switch delay", 2.0D, 1.0D, 5.0D, 1.0D),
                "Movement Settings");
        limitSpeed = add(new BooleanSetting("Limit speed", false), "Movement Settings");
        speedLimit = add(new SliderSetting("Speed limit", 0.2D, 0.01D, 0.5D, 0.001D),
                "Movement Settings");
        sprintMode = add(new ModeSetting("Sprint mode",
                new String[]{SPRINT_NORMAL, SPRINT_HYPIXEL}, 0), "Movement Settings");
        safeWalkMode = add(new ModeSetting("Safe-walk mode",
                new String[]{SAFE_NONE, SAFE_NORMAL, SAFE_JUMP}, 1), "Movement Settings");

        sneakMethods = add(new SelectSetting("Sneak methods",
                new String[]{SNEAK_EDGE, SNEAK_DISTANCE, SNEAK_DELAY}).select(SNEAK_EDGE),
                "Sneak Settings");
        minSneakDuration = add(new SliderSetting("Min sneak duration", 1.0D, 1.0D, 10.0D, 1.0D),
                "Sneak Settings");
        maxSneakDuration = add(new SliderSetting("Max sneak duration", 1.0D, 1.0D, 10.0D, 1.0D),
                "Sneak Settings");
        sneakActivationDelay = add(new SliderSetting("Sneak activation delay",
                1.0D, 1.0D, 30.0D, 1.0D), "Sneak Settings");
        sneakActivationDistance = add(new SliderSetting("Sneak activation distance",
                1.5D, 0.075D, 10.0D, 0.075D), "Sneak Settings");

        rotate = add(new BooleanSetting("Rotate", true), "Rotation Settings");
        backOnStart = add(new BooleanSetting("Back on start", true), "Rotation Settings");
        keepRotation = add(new BooleanSetting("Keep rotation", true), "Rotation Settings");
        onlyRotateIfRequired = add(new BooleanSetting("Only rotate if required", false),
                "Rotation Settings");
        middlePoint = add(new BooleanSetting("Middle point", false), "Rotation Settings");
        useSensitivity = add(new BooleanSetting("Use sensitivity", false), "Rotation Settings");
        rotationMode = add(new ModeSetting("Rotation Mode",
                new String[]{ROTATION_BRUTEFORCE, ROTATION_CALCULATED, ROTATION_BACKWARDS,
                        ROTATION_STATIC, ROTATION_ECONOMIC}, 0), "Rotation Settings");
        rotationSpeed = add(new SliderSetting("Rotation Speed", 180.0D, 1.0D, 180.0D, 1.0D),
                "Rotation Settings");

        // The client's own counter, not a Moon row. It stays out of the source groups.
        blockCounter = add(new BooleanSetting("Block Counter", true), "Visuals");
    }

    private <T extends Setting> T add(T setting, String group) {
        setting.setGroup(group);
        settings.add(setting);
        return setting;
    }

    public List<Setting> getSettings() {
        return settings;
    }

    /** Moon's {@code visibleWhen} rules, row by row. */
    public boolean isVisible(Setting setting) {
        if (setting == edgeBoxSize) return is(edgeDetection, EDGE_BOX);
        if (setting == switchSilently) return switchToBlock.getValue();
        if (setting == towerMode || setting == towerWhen) return tower.getValue();
        if (setting == sprintMode) return allowSprinting.getValue();
        if (setting == slowSprint) {
            return allowSprinting.getValue() && is(sprintMode, SPRINT_HYPIXEL);
        }
        if (setting == unSprintOnPlace) return allowSprinting.getValue();
        if (setting == breezlyDelay) return breezlyPattern.getValue();
        if (setting == speedLimit) return limitSpeed.getValue();
        if (setting == minSneakDuration || setting == maxSneakDuration) {
            return anySneakMethod();
        }
        if (setting == sneakActivationDelay) return sneaks(SNEAK_DELAY);
        if (setting == sneakActivationDistance) return sneaks(SNEAK_DISTANCE);
        if (setting == doubleClickChance) return missClickChance() > 0;
        // Telly turns straight to the face, so the step speed cannot apply.
        if (setting == rotationSpeed && telly()) return false;
        if (setting == backOnStart || setting == keepRotation || setting == middlePoint
                || setting == useSensitivity || setting == rotationSpeed
                || setting == rotationMode) {
            return rotate.getValue();
        }
        if (setting == onlyRotateIfRequired) {
            return rotate.getValue() && keepRotation.getValue();
        }
        return true;
    }

    public boolean telly() {
        return is(mode, MODE_TELLY);
    }

    public String edgeDetection() {
        return value(edgeDetection, EDGE_SIMPLE);
    }

    public float edgeBoxSize() {
        return (float) edgeBoxSize.getValue();
    }

    public float searchRadius() {
        return (float) searchRadius.getValue();
    }

    public boolean switchToBlock() {
        return switchToBlock.getValue();
    }

    public boolean switchSilently() {
        return switchSilently.getValue();
    }

    public boolean tower() {
        return tower.getValue();
    }

    public String towerMode() {
        return value(towerMode, TOWER_HYPIXEL);
    }

    /** Moving towers on the walk keys; Jumping towers while the jump key is held. */
    public String towerWhen() {
        return value(towerWhen, TOWER_WHEN_MOVING);
    }

    public boolean keepY() {
        return keepY.getValue();
    }

    public boolean allowSprinting() {
        return allowSprinting.getValue();
    }

    public boolean slowSprint() {
        return slowSprint.getValue();
    }

    public boolean unSprintOnPlace() {
        return unSprintOnPlace.getValue();
    }

    public boolean breezlyPattern() {
        return breezlyPattern.getValue();
    }

    public int breezlyDelay() {
        return whole(breezlyDelay);
    }

    public boolean limitSpeed() {
        return limitSpeed.getValue();
    }

    public float speedLimit() {
        return (float) speedLimit.getValue();
    }

    public String sprintMode() {
        return value(sprintMode, SPRINT_NORMAL);
    }

    public String safeWalkMode() {
        return value(safeWalkMode, SAFE_NORMAL);
    }

    public boolean sneaks(String method) {
        return sneakMethods.isSelected(method);
    }

    public boolean anySneakMethod() {
        return sneakMethods.getSelectedCount() > 0;
    }

    /** Moon clamps the maximum up to the minimum before picking a random duration. */
    public int randomSneakDuration(java.util.Random random) {
        int min = whole(minSneakDuration);
        int max = Math.max(whole(maxSneakDuration), min);
        return min + random.nextInt(max - min + 1);
    }

    public int sneakActivationDelay() {
        return whole(sneakActivationDelay);
    }

    public float sneakActivationDistance() {
        return (float) sneakActivationDistance.getValue();
    }

    public boolean swingAfterPlace() {
        return swingAfterPlace.getValue();
    }

    public boolean raytrace() {
        return raytrace.getValue();
    }

    public int missClickChance() {
        return whole(missClickChance);
    }

    public int doubleClickChance() {
        return whole(doubleClickChance);
    }

    public boolean rotate() {
        return rotate.getValue();
    }

    public boolean backOnStart() {
        return backOnStart.getValue();
    }

    public boolean keepRotation() {
        return keepRotation.getValue();
    }

    public boolean onlyRotateIfRequired() {
        return onlyRotateIfRequired.getValue();
    }

    public boolean middlePoint() {
        return middlePoint.getValue();
    }

    public boolean useSensitivity() {
        return useSensitivity.getValue();
    }

    public String rotationMode() {
        return value(rotationMode, ROTATION_BRUTEFORCE);
    }

    public float rotationSpeed() {
        return (float) whole(rotationSpeed);
    }

    public boolean blockCounter() {
        return blockCounter.getValue();
    }

    private static int whole(SliderSetting setting) {
        return (int) Math.round(setting.getValue());
    }

    private static boolean is(ModeSetting setting, String option) {
        return option.equals(setting.getValue());
    }

    private static String value(ModeSetting setting, String fallback) {
        String value = setting.getValue();
        return value == null ? fallback : value;
    }
}
