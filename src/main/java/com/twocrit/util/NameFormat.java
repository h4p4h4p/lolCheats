package com.twocrit.util;

import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.settings.Setting;

/**
 * Display-only names for the ClickGUI and HUD. The HUD's Space Names group decides whether
 * setting and module names are drawn with spaces; the stored names and config keys never change.
 */
public final class NameFormat {

    private NameFormat() {
    }

    public static String setting(Setting setting) {
        return setting(setting.getName());
    }

    public static String setting(String name) {
        HUD hud = HUD.get();
        return hud == null || hud.shouldSpaceSettingNames() ? addSpaces(name) : joinWords(name);
    }

    public static String module(Module module) {
        return module(module.getName());
    }

    /** Module name with spaces, independent of the HUD's name style setting. */
    public static String moduleSpaced(Module module) {
        return addSpaces(module.getName());
    }

    public static String module(String name) {
        HUD hud = HUD.get();
        return hud == null || hud.shouldSpaceModuleNames() ? addSpaces(name) : name;
    }

    /** Inserts a space at camel-case boundaries and leaves names that already have them alone. */
    static String addSpaces(String name) {
        if (name == null || name.isEmpty()) return name;
        String spaced = name.trim().replaceAll("\\s+", " ");
        spaced = spaced.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        spaced = spaced.replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        return spaced;
    }

    /**
     * The old unspaced style. A trailing unit such as "(ms)" is dropped, then the words are
     * joined and each one capitalised: "Delay (ms)" becomes "Delay", "Auto Jump" becomes
     * "AutoJump".
     */
    static String joinWords(String name) {
        if (name == null || name.isEmpty()) return name;
        String base = name.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
        String[] words = base.split("\\s+");
        StringBuilder out = new StringBuilder(base.length());
        for (String word : words) {
            if (word.isEmpty()) continue;
            out.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) out.append(word.substring(1));
        }
        return out.toString();
    }
}
