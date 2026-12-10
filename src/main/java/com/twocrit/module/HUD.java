package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.settings.StringSetting;

public class HUD extends Module {

    public static final String PANEL_MODE_PANEL = "Panel";
    public static final String PANEL_MODE_NONE = "None";

    /** ClickGUI opening animations; None keeps the menu's original instant appearance. */
    public static final String ANIMATION_NONE = "None";
    public static final String ANIMATION_FADE = "Fade";
    public static final String ANIMATION_SCALE = "Scale";
    public static final String ANIMATION_SLIDE = "Slide";
    public static final String ANIMATION_SLIDE_RIGHT = "Slide Right";
    public static final String ANIMATION_DROP = "Drop";
    public static final String ANIMATION_POP = "Pop";

    private static final String GENERAL_GROUP = "General";
    /** Stable option names for the HUD element whitelist and its config migration. */
    public static final String ELEMENT_HOTKEYS = "Hotkeys";
    public static final String ELEMENT_FPS = "FPS Counter";
    public static final String ELEMENT_BPS = "BPS Counter";
    public static final String ELEMENT_PING = "Ping";
    public static final String ELEMENT_TPS = "TPS";
    public static final String ELEMENT_ARMOR = "Armor";
    public static final String ELEMENT_POTIONS = "Potions";
    public static final String ELEMENT_KEYSTROKES = "Keystrokes";
    private static final String APPEARANCE_GROUP = "Appearance";
    private static final String SPACE_NAMES_GROUP = "Space Names";

    private final BooleanSetting watermarkSetting = new BooleanSetting("Watermark", true);
    private final StringSetting watermarkTextSetting =
            new StringSetting("Watermark Text", "").withPlaceholder("default");
    private final BooleanSetting moduleListSetting = new BooleanSetting("Module List", true);
    private final BooleanSetting hideTagsSetting = new BooleanSetting("Hide Tags", false);
    private final BooleanSetting dumbNamesSetting = new BooleanSetting("Dumb Names", "DumbNames", false);
    /** Whitelist of optional HUD elements; only selected entries are shown. */
    private final SelectSetting elementsSetting = new SelectSetting("Elements", new String[]{
            ELEMENT_HOTKEYS, ELEMENT_FPS, ELEMENT_BPS, ELEMENT_PING,
            ELEMENT_TPS, ELEMENT_ARMOR, ELEMENT_POTIONS, ELEMENT_KEYSTROKES
    });
    private final ModeSetting panelModeSetting = new ModeSetting("Background",
            new String[]{PANEL_MODE_PANEL, PANEL_MODE_NONE}, 0);
    private final SliderSetting bgDimSetting = new SliderSetting("BG Darkness", "BG Dim", 60, 0, 100, 5);
    private final BooleanSetting spaceSettingNamesSetting =
            new BooleanSetting("Space Setting Names", true);
    private final BooleanSetting spaceModuleNamesSetting =
            new BooleanSetting("Space Module Names", true);
    /** The one accent every menu row, HUD line and ESP uses; edited with the ClickGUI's colour row. */
    private final ColorSetting accentSetting = new ColorSetting("Accent", 0xFFF0A612);
    private final ModeSetting animationSetting = new ModeSetting("Animation",
            new String[]{ANIMATION_NONE, ANIMATION_FADE, ANIMATION_SCALE, ANIMATION_SLIDE,
                    ANIMATION_SLIDE_RIGHT, ANIMATION_DROP, ANIMATION_POP}, 0);
    private final SliderSetting animationTimeSetting =
            new SliderSetting("Animation Time", 220, 80, 600, 10);
    /** Menu scale in percent, so the ClickGUI can be enlarged without Minecraft's GUI Scale. */
    private final SliderSetting guiScaleSetting =
            new SliderSetting("GUI Scale", 100, 80, 150, 5);

    public HUD() {
        super("HUD", Category.RENDER);

        watermarkSetting.setGroup(GENERAL_GROUP);
        watermarkTextSetting.setGroup(GENERAL_GROUP);
        moduleListSetting.setGroup(GENERAL_GROUP);
        hideTagsSetting.setGroup(GENERAL_GROUP);
        dumbNamesSetting.setGroup(GENERAL_GROUP);

        panelModeSetting.setGroup(APPEARANCE_GROUP);
        bgDimSetting.setGroup(APPEARANCE_GROUP);
        accentSetting.setGroup(APPEARANCE_GROUP);
        animationSetting.setGroup(APPEARANCE_GROUP);
        animationTimeSetting.setGroup(APPEARANCE_GROUP);
        guiScaleSetting.setGroup(APPEARANCE_GROUP);

        spaceSettingNamesSetting.setGroup(SPACE_NAMES_GROUP);
        spaceSettingNamesSetting.setLayoutAffecting(true);
        spaceModuleNamesSetting.setGroup(SPACE_NAMES_GROUP);
        spaceModuleNamesSetting.setLayoutAffecting(true);

        // Keep grouped settings next to each other: the ClickGUI folds a run of rows sharing
        // a group title into one dropdown.
        settings.add(watermarkSetting);
        settings.add(watermarkTextSetting);
        settings.add(moduleListSetting);
        settings.add(hideTagsSetting);
        settings.add(dumbNamesSetting);
        settings.add(elementsSetting);
        settings.add(panelModeSetting);
        settings.add(bgDimSetting);
        settings.add(accentSetting);
        settings.add(animationSetting);
        settings.add(animationTimeSetting);
        settings.add(guiScaleSetting);
        settings.add(spaceSettingNamesSetting);
        settings.add(spaceModuleNamesSetting);
    }

    /** Publishes the colour widget's value as the client accent. */
    public void applyAccent() {
        Theme.ACCENT = getAccentColor();
    }

    public int getAccentColor() {
        return 0xFF000000 | (accentSetting.getValue() & 0xFFFFFF);
    }

    /** Writes an accent back into the setting, used by the %color command and config loading. */
    public void setAccentValue(int argb) {
        accentSetting.setValue(0xFF000000 | (argb & 0xFFFFFF));
    }

    /** The ClickGUI opening animation; None is the original instant appearance. */
    public String getAnimationMode() {
        return animationSetting.getValue();
    }

    /** How long the ClickGUI opening animation runs, in milliseconds. */
    public long getAnimationDuration() {
        return Math.round(animationTimeSetting.getValue());
    }

    /** Menu scale as a multiplier on the base ClickGUI size. */
    public float getGuiScale() {
        return (float) (guiScaleSetting.getValue() / 100.0);
    }

    /** The live HUD module, or null when it has not been registered yet. */
    public static HUD get() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }

    public boolean shouldShowWatermark() {
        return watermarkSetting.getValue();
    }

    /** Custom watermark text; empty means keep the default name and version line. */
    public String getWatermarkText() {
        String text = watermarkTextSetting.getValue();
        return text == null ? "" : text.trim();
    }

    public boolean shouldShowModuleList() {
        return moduleListSetting.getValue();
    }

    /** Drops the tag suffix from every module list row, leaving just the module names. */
    public boolean shouldHideTags() {
        return hideTagsSetting.getValue();
    }

    /** Shows each module under a silly alias instead of its real name. */
    public boolean shouldUseDumbNames() {
        return dumbNamesSetting.getValue();
    }

    /** True when the ClickGUI and HUD draw setting names with spaces. */
    public boolean shouldSpaceSettingNames() {
        return spaceSettingNamesSetting.getValue();
    }

    /** True when module rows draw camel-case names with spaces. */
    public boolean shouldSpaceModuleNames() {
        return spaceModuleNamesSetting.getValue();
    }

    /** The hotkey list, formerly the Keybind Viewer module. */
    public boolean shouldShowHotkeys() {
        return elementsSetting.isSelected(ELEMENT_HOTKEYS);
    }

    public boolean shouldShowFps() {
        return elementsSetting.isSelected(ELEMENT_FPS);
    }

    public boolean shouldShowBps() {
        return elementsSetting.isSelected(ELEMENT_BPS);
    }

    public boolean shouldShowPing() {
        return elementsSetting.isSelected(ELEMENT_PING);
    }

    public boolean shouldShowTps() {
        return elementsSetting.isSelected(ELEMENT_TPS);
    }

    public boolean shouldShowArmor() {
        return elementsSetting.isSelected(ELEMENT_ARMOR);
    }

    public boolean shouldShowPotions() {
        return elementsSetting.isSelected(ELEMENT_POTIONS);
    }

    public boolean shouldShowKeystrokes() {
        return elementsSetting.isSelected(ELEMENT_KEYSTROKES);
    }

    /**
     * Panel draws the soft shadow plate behind each HUD element, the default. None draws no
     * backing at all, leaving every element as bare text.
     */
    public boolean showsPanelBackground() {
        return !PANEL_MODE_NONE.equals(panelModeSetting.getValue());
    }

    public int getBgDimAlpha() {
        return (int) (bgDimSetting.getValue() / 100.0 * 255);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == watermarkTextSetting) return watermarkSetting.getValue();
        if (setting == hideTagsSetting || setting == dumbNamesSetting) {
            return moduleListSetting.getValue();
        }
        if (setting == animationTimeSetting) {
            return !ANIMATION_NONE.equals(animationSetting.getValue());
        }
        return super.isSettingVisible(setting);
    }

    @Override
    public boolean canBind() {
        return false;
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}