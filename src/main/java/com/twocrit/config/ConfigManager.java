package com.twocrit.config;

import com.twocrit.TwoCrit;
import com.twocrit.command.CommandManager;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.hud.HudElement;
import com.twocrit.hud.HudManager;
import com.twocrit.hud.TextHudElement;
import com.twocrit.module.Module;
import com.twocrit.module.ModuleManager;
import com.twocrit.module.scaffold.ScaffoldSettings;
import com.twocrit.settings.Setting;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ConfigManager {

    private static final String CONFIG_VERSION_KEY = "twocrit.configVersion";
    private static final String CONFIG_VERSION = "33";

    private final File file;
    private final File legacyFile;

    public ConfigManager() {
        this.file = new File(Minecraft.getMinecraft().mcDataDir, "config/twocrit.cfg");
        this.legacyFile = new File(Minecraft.getMinecraft().mcDataDir, "config/potassium.cfg");
    }

    /**
     * Applies a config downloaded from the Configurations panel.
     *
     * <p>The previous file is kept as {@code twocrit.cfg.bak}: an online config replaces
     * every module state at once, so there has to be a way back without rebuilding the setup
     * by hand. The text is written through the normal file path and then loaded by the same
     * code as a startup config, so version migrations and HUD positions behave identically.</p>
     */
    public boolean importText(String text, ModuleManager modules, HudManager hud) {
        if (text == null || text.trim().isEmpty()) return false;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (file.exists()) {
                File backup = new File(parent, "twocrit.cfg.bak");
                Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.write(file.toPath(), text.getBytes(Charset.forName("UTF-8")));
            load(modules, hud);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public void save(ModuleManager modules, HudManager hud) {
        List<String> lines = new ArrayList<>();
        lines.add(CONFIG_VERSION_KEY + "=" + CONFIG_VERSION);
        lines.add("twocrit.accent=" + String.format("%06X", Theme.ACCENT & 0xFFFFFF));
        lines.add("twocrit.rainbow=" + CommandManager.rainbow);
        for (Module module : modules.getModules()) {
            lines.add(module.getName() + ".enabled="
                    + (module.isPersistentEnabled() && module.isEnabled()));
            lines.add(module.getName() + ".key=" + module.getKey());
            lines.add(module.getName() + ".bindMode=" + (module.isHoldBind() ? "hold" : "toggle"));
            lines.add(module.getName() + ".favorite=" + module.isFavorite());
            for (Setting setting : module.getSettings()) {
                lines.add(module.getName() + "." + setting.getConfigKey() + "=" + setting.toConfigString());
            }
        }
        for (Setting setting : Targets.settings()) {
            lines.add("Targets." + setting.getConfigKey() + "=" + setting.toConfigString());
        }
        if (hud != null) saveHud(lines, hud);
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            Files.write(file.toPath(), lines, Charset.forName("UTF-8"));
        } catch (IOException ignored) {
        }
    }

    private static void saveHud(List<String> lines, HudManager hud) {
        lines.add("Hud.watermark.x=" + hud.getWatermark().getStoredX());
        lines.add("Hud.watermark.y=" + hud.getWatermark().getStoredY());
        if (hud.getHotkeys().hasStoredPosition()) {
            lines.add("Hud.keybinds.x=" + hud.getHotkeys().getStoredX());
            lines.add("Hud.keybinds.y=" + hud.getHotkeys().getStoredY());
        }
        lines.add("Hud.fps.x=" + hud.getFps().getStoredX());
        lines.add("Hud.fps.y=" + hud.getFps().getStoredY());
        lines.add("Hud.bps.x=" + hud.getBps().getStoredX());
        lines.add("Hud.bps.y=" + hud.getBps().getStoredY());
        lines.add("Hud.ping.x=" + hud.getPing().getStoredX());
        lines.add("Hud.ping.y=" + hud.getPing().getStoredY());
        lines.add("Hud.tps.x=" + hud.getTps().getStoredX());
        lines.add("Hud.tps.y=" + hud.getTps().getStoredY());
        lines.add("Hud.scaffoldBlocks.x=" + hud.getScaffoldBlocks().getStoredX());
        lines.add("Hud.scaffoldBlocks.y=" + hud.getScaffoldBlocks().getStoredY());
        lines.add("Hud.blinkText.x=" + hud.getBlinkText().getStoredX());
        lines.add("Hud.blinkText.y=" + hud.getBlinkText().getStoredY());
        lines.add("Hud.armor.x=" + hud.getArmor().getStoredX());
        lines.add("Hud.armor.y=" + hud.getArmor().getStoredY());
        lines.add("Hud.potions.x=" + hud.getPotions().getStoredX());
        lines.add("Hud.potions.y=" + hud.getPotions().getStoredY());
        lines.add("Hud.keystrokes.x=" + hud.getKeystrokes().getStoredX());
        lines.add("Hud.keystrokes.y=" + hud.getKeystrokes().getStoredY());
        if (hud.getTargetInfo().hasStoredPosition()) {
            lines.add("Hud.targetInfo.x=" + hud.getTargetInfo().getStoredX());
            lines.add("Hud.targetInfo.y=" + hud.getTargetInfo().getStoredY());
        }
        for (HudElement element : hud.getElements()) {
            if (element.getScale() != 1.0f) {
                lines.add("Hud." + element.getId() + ".scale=" + element.getScale());
            }
        }
        lines.add("Hud.textCount=" + hud.getTexts().size());
        for (int i = 0; i < hud.getTexts().size(); i++) {
            TextHudElement text = hud.getTexts().get(i);
            lines.add("Hud.text." + i + ".value=" + text.getText());
            lines.add("Hud.text." + i + ".x=" + text.getX());
            lines.add("Hud.text." + i + ".y=" + text.getY());
            lines.add("Hud.text." + i + ".padding=" + text.getPadding());
        }
    }

    private static void loadHud(Map<String, String> values, HudManager hud) {
        hud.getWatermark().setX(intValue(values, "Hud.watermark.x", hud.getWatermark().getX()));
        hud.getWatermark().setY(intValue(values, "Hud.watermark.y", hud.getWatermark().getY()));
        if (values.containsKey("Hud.keybinds.x")) {
            hud.getHotkeys().setX(intValue(values, "Hud.keybinds.x",
                    hud.getHotkeys().getX()));
        }
        if (values.containsKey("Hud.keybinds.y")) {
            hud.getHotkeys().setY(intValue(values, "Hud.keybinds.y",
                    hud.getHotkeys().getY()));
        }
        hud.getFps().setX(intValue(values, "Hud.fps.x", hud.getFps().getX()));
        hud.getFps().setY(intValue(values, "Hud.fps.y", hud.getFps().getY()));
        hud.getBps().setX(intValue(values, "Hud.bps.x", hud.getBps().getX()));
        hud.getBps().setY(intValue(values, "Hud.bps.y", hud.getBps().getY()));
        hud.getPing().setX(intValue(values, "Hud.ping.x", hud.getPing().getX()));
        hud.getPing().setY(intValue(values, "Hud.ping.y", hud.getPing().getY()));
        hud.getTps().setX(intValue(values, "Hud.tps.x", hud.getTps().getX()));
        hud.getTps().setY(intValue(values, "Hud.tps.y", hud.getTps().getY()));
        hud.getScaffoldBlocks().setX(intValue(values, "Hud.scaffoldBlocks.x",
                hud.getScaffoldBlocks().getX()));
        hud.getScaffoldBlocks().setY(intValue(values, "Hud.scaffoldBlocks.y",
                hud.getScaffoldBlocks().getY()));
        hud.getArmor().setX(intValue(values, "Hud.armor.x", hud.getArmor().getX()));
        hud.getArmor().setY(intValue(values, "Hud.armor.y", hud.getArmor().getY()));
        hud.getPotions().setX(intValue(values, "Hud.potions.x", hud.getPotions().getX()));
        hud.getPotions().setY(intValue(values, "Hud.potions.y", hud.getPotions().getY()));
        hud.getKeystrokes().setX(intValue(values, "Hud.keystrokes.x", hud.getKeystrokes().getX()));
        hud.getKeystrokes().setY(intValue(values, "Hud.keystrokes.y", hud.getKeystrokes().getY()));
        if (values.containsKey("Hud.targetInfo.x") || values.containsKey("Hud.targetInfo.y")) {
            hud.getTargetInfo().setPosition(
                    intValue(values, "Hud.targetInfo.x", hud.getTargetInfo().getX()),
                    intValue(values, "Hud.targetInfo.y", hud.getTargetInfo().getY()));
        }
        if (values.containsKey("Hud.blinkText.x")) {
            hud.getBlinkText().setX(intValue(values, "Hud.blinkText.x",
                    hud.getBlinkText().getX()));
        }
        if (values.containsKey("Hud.blinkText.y")) {
            hud.getBlinkText().setY(intValue(values, "Hud.blinkText.y",
                    hud.getBlinkText().getY()));
        }

        hud.clearTexts();
        int count = Math.max(0, intValue(values, "Hud.textCount", 0));
        for (int i = 0; i < count; i++) {
            String text = values.get("Hud.text." + i + ".value");
            int x = intValue(values, "Hud.text." + i + ".x", 2);
            int y = intValue(values, "Hud.text." + i + ".y", 2 + i * 10);
            TextHudElement element = hud.addText(text == null ? "" : text, x, y);
            element.setPadding(intValue(values, "Hud.text." + i + ".padding", 0));
        }
        // Scale is generic, and custom text rows only exist after the count above is read.
        // A profile without a scale key resets to 1, so loading an old profile does not keep
        // the previous profile's size.
        for (HudElement element : hud.getElements()) {
            element.setScale(1.0F);
            String scale = values.get("Hud." + element.getId() + ".scale");
            if (scale != null) {
                try {
                    element.setScale(Float.parseFloat(scale));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    private static int intValue(Map<String, String> values, String key, int fallback) {
        String raw = values.get(key);
        if (raw == null) return fallback;
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** CPS used to be a single number; the range slider stores "low-high". */
    private static void migrateSingleToRange(Map<String, String> values, String key) {
        String raw = values.get(key);
        if (raw == null || raw.indexOf('-') >= 0) return;
        try {
            double value = Double.parseDouble(raw);
            values.put(key, value + "-" + value);
        } catch (NumberFormatException ignored) {
        }
    }

    private static void copyValue(Map<String, String> values, String from, String to) {
        String value = values.get(from);
        if (value != null) values.putIfAbsent(to, value);
    }

    /**
     * The per-module target rows are one shared Targets section now. KillAura had every row,
     * so it is the source for the ones AimAssist and the others also kept; the old keys are
     * dropped because no module owns them any more.
     */
    private static void migrateTargets(Map<String, String> values) {
        String[][] legacy = {
                {"KillAura.Players", "Targets.Players"},
                {"KillAura.Passive", "Targets.Passive"},
                {"KillAura.Hostile", "Targets.Hostile"},
                {"KillAura.Invisibles", "Targets.Invisibles"},
                {"KillAura.Teammates", "Targets.Teammates"},
                {"AimAssist.Players", "Targets.Players"},
                {"AimAssist.Passive", "Targets.Passive"},
                {"AimAssist.Hostile", "Targets.Hostile"},
                {"AimAssist.Invisibles", "Targets.Invisibles"}
        };
        for (String[] row : legacy) copyValue(values, row[0], row[1]);

        String[] modules = {"KillAura", "AimAssist", "AutoBlock"};
        String[] rows = {"Players", "Passive", "Hostile", "Teammates", "Invisibles",
                "Mobs", "Non Players"};
        for (String module : modules) {
            for (String row : rows) values.remove(module + "." + row);
        }
    }

    /** Loads the shared target filters, which are not owned by a module. */
    private static void loadTargets(Map<String, String> values) {
        // A config without Targets keys must not inherit the previous profile's filters.
        Targets.resetToDefaults();
        for (Setting setting : Targets.settings()) {
            String value = values.get("Targets." + setting.getConfigKey());
            if (value != null) setting.fromConfigString(value);
        }
    }

    /** Carries settings from a config written before the client was renamed to TwoCrit. */
    private static void migrateLegacyBrandKeys(Map<String, String> values) {
        moveKey(values, "potassium.configVersion", "twocrit.configVersion");
        moveKey(values, "potassium.accent", "twocrit.accent");
        moveKey(values, "potassium.rainbow", "twocrit.rainbow");
    }

    private static void moveKey(Map<String, String> values, String from, String to) {
        String value = values.remove(from);
        if (value != null) values.putIfAbsent(to, value);
    }

    /** HackerDetector is Anticheat now; carry its settings and add the new checks once. */
    private static void migrateAnticheat(Map<String, String> values) {
        boolean legacy = values.containsKey("HackerDetector.Checks")
                || values.containsKey("HackerDetector.enabled")
                || values.containsKey("HackerDetector.key");
        migrateLegacyHackerDetectorSelf(values);
        if (legacy && !values.containsKey("Anticheat.Checks")) {
            String checks = values.get("HackerDetector.Checks");
            if (checks != null) {
                if (checks.isEmpty()) {
                    // An empty old list means the user selected nothing; keep it empty.
                    values.put("Anticheat.Checks", "");
                } else {
                    StringBuilder out = new StringBuilder(checks);
                    for (String check : new String[]{
                            "Hitbox", "Wall", "NoSwing", "NoSlowdown", "Sprint", "BadPackets"}) {
                        if (("," + checks + ",").contains("," + check + ",")) continue;
                        if (out.length() > 0) out.append(',');
                        out.append(check);
                    }
                    values.put("Anticheat.Checks", out.toString());
                }
            }
        }
        moveRenamedModule(values, "HackerDetector", "Anticheat");
    }

    /** HackerDetector's Self was a Checks option; it is now a separate toggle. */
    private static void migrateLegacyHackerDetectorSelf(Map<String, String> values) {
        if (values.containsKey("HackerDetector.Self")) return;
        String checks = values.get("HackerDetector.Checks");
        if (checks == null) return;
        boolean self = false;
        for (String check : checks.split(",")) {
            if (check.trim().equals("Self")) {
                self = true;
                break;
            }
        }
        values.put("HackerDetector.Self", Boolean.toString(self));
    }

    /** Carries a renamed module's settings over to its new config keys. */
    private static void migrateRenamedModule(Map<String, String> values, String from, String to) {
        for (Map.Entry<String, String> entry : new ArrayList<>(values.entrySet())) {
            String key = entry.getKey();
            if (!key.startsWith(from + ".")) continue;
            values.putIfAbsent(to + key.substring(from.length()), entry.getValue());
        }
    }

    /** Moves a renamed module's keys and clears the old prefix for a module taking that name. */
    private static void moveRenamedModule(Map<String, String> values, String from, String to) {
        migrateRenamedModule(values, from, to);
        values.keySet().removeIf(key -> key.startsWith(from + "."));
    }

    /**
     * Animations, ViewModel and NoHurtCam became Tweaks, and Tweaks is now split back into
     * Viewmodel and Hurt Camera. Configs can carry either layout, so both the three legacy
     * prefixes and the merged Tweaks section map onto the new modules. CameraView is gone;
     * its distance and offset keys have no replacement and are dropped.
     *
     * <p>The merged section is copied first so a config that somehow has both layouts keeps
     * its newest values. A hidden Tweaks hides both replacement modules, while the legacy
     * names hide only the module they belonged to.</p>
     */
    private static void migrateTweaksModules(Map<String, String> values) {
        // The merged module's keys win over the older three when both are present.
        copyValue(values, "Tweaks.Animations", "Viewmodel.Animations");
        copyValue(values, "Tweaks.Size", "Viewmodel.Size");
        copyValue(values, "Tweaks.Blockhitting", "Viewmodel.Blockhitting");
        copyValue(values, "Tweaks.Hand X Offset", "Viewmodel.Hand X Offset");
        copyValue(values, "Tweaks.Hand Y Offset", "Viewmodel.Hand Y Offset");
        copyValue(values, "Tweaks.Hand Z Offset", "Viewmodel.Hand Z Offset");
        copyValue(values, "Tweaks.Hand Rotation X", "Viewmodel.Hand Rotation X");
        copyValue(values, "Tweaks.Hand Rotation Y", "Viewmodel.Hand Rotation Y");
        copyValue(values, "Tweaks.Hand Rotation Z", "Viewmodel.Hand Rotation Z");
        copyValue(values, "Tweaks.Grip X", "Viewmodel.Grip X");
        copyValue(values, "Tweaks.Grip Y", "Viewmodel.Grip Y");
        copyValue(values, "Tweaks.Grip Z", "Viewmodel.Grip Z");
        copyValue(values, "Tweaks.Aspect", "Viewmodel.Aspect");
        copyValue(values, "Tweaks.Hurt Strength", "HurtCamera.Strength");
        copyValue(values, "Tweaks.Hurt Speed", "HurtCamera.Speed");
        copyValue(values, "Tweaks.enabled", "Viewmodel.enabled");
        copyValue(values, "Tweaks.enabled", "HurtCamera.enabled");
        copyValue(values, "Tweaks.key", "Viewmodel.key");
        copyValue(values, "Tweaks.bindMode", "Viewmodel.bindMode");
        copyValue(values, "Tweaks.favorite", "Viewmodel.favorite");
        copyValue(values, "Tweaks.favorite", "HurtCamera.favorite");

        // ViewModel had the plain offset names before the merge.
        copyValue(values, "ViewModel.Size", "Viewmodel.Size");
        copyValue(values, "ViewModel.Blockhitting", "Viewmodel.Blockhitting");
        copyValue(values, "ViewModel.X Offset", "Viewmodel.Hand X Offset");
        copyValue(values, "ViewModel.Y Offset", "Viewmodel.Hand Y Offset");
        copyValue(values, "ViewModel.Z Offset", "Viewmodel.Hand Z Offset");
        copyValue(values, "ViewModel.Rotation X", "Viewmodel.Hand Rotation X");
        copyValue(values, "ViewModel.Rotation Y", "Viewmodel.Hand Rotation Y");
        copyValue(values, "ViewModel.Rotation Z", "Viewmodel.Hand Rotation Z");
        copyModuleState(values, "ViewModel", "Viewmodel");

        // Animations was the other pre-merge hand module.
        copyValue(values, "Animations.Animations", "Viewmodel.Animations");
        copyValue(values, "Animations.Size", "Viewmodel.Size");
        copyValue(values, "Animations.Blockhitting", "Viewmodel.Blockhitting");
        copyValue(values, "Animations.X Offset", "Viewmodel.Hand X Offset");
        copyValue(values, "Animations.Y Offset", "Viewmodel.Hand Y Offset");
        copyValue(values, "Animations.Z Offset", "Viewmodel.Hand Z Offset");
        copyValue(values, "Animations.Rotation X", "Viewmodel.Hand Rotation X");
        copyValue(values, "Animations.Rotation Y", "Viewmodel.Hand Rotation Y");
        copyValue(values, "Animations.Rotation Z", "Viewmodel.Hand Rotation Z");
        copyModuleState(values, "Animations", "Viewmodel");
        // If both legacy hand modules existed, either one being on kept the merged module on.
        if (!values.containsKey("Tweaks.enabled")
                && ("true".equalsIgnoreCase(values.get("Animations.enabled"))
                || "true".equalsIgnoreCase(values.get("ViewModel.enabled")))) {
            values.put("Viewmodel.enabled", "true");
        }

        // NoHurtCam had no strength or speed; its defaults are the full suppression.
        copyValue(values, "NoHurtCam.Strength", "HurtCamera.Strength");
        copyValue(values, "NoHurtCam.Speed", "HurtCamera.Speed");
        copyModuleState(values, "NoHurtCam", "HurtCamera");

        String[] legacy = {"Animations", "CameraView", "NoHurtCam", "ViewModel", "Tweaks"};
        for (String name : legacy) {
            values.keySet().removeIf(key -> key.startsWith(name + "."));
        }
    }

    private static void copyModuleState(Map<String, String> values, String from, String to) {
        copyValue(values, from + ".enabled", to + ".enabled");
        copyValue(values, from + ".key", to + ".key");
        copyValue(values, from + ".bindMode", to + ".bindMode");
        copyValue(values, from + ".favorite", to + ".favorite");
    }

    /** LeftClicker's Trigger mode is a toggle now; the old modes were Normal and Trigger. */
    private static void migrateLeftClickerTrigger(Map<String, String> values) {
        if (values.containsKey("LeftClicker.Trigger Mode")) return;
        String oldMode = values.get("LeftClicker.Mode");
        if (oldMode == null) return;
        String mode = oldMode.trim();
        values.put("LeftClicker.Trigger Mode",
                Boolean.toString("1".equals(mode) || "Trigger".equalsIgnoreCase(mode)));
    }

    /** The HUD's separate element toggles are one whitelist now. */
    private static void migrateHudElements(Map<String, String> values) {
        if (values.containsKey("HUD.Elements")) return;
        String[][] legacy = {
                {"HUD.Keybind Viewer", HUD.ELEMENT_HOTKEYS},
                {"HUD.FPS Counter", HUD.ELEMENT_FPS},
                {"HUD.BPS Counter", HUD.ELEMENT_BPS},
                {"HUD.Ping", HUD.ELEMENT_PING},
                {"HUD.TPS", HUD.ELEMENT_TPS},
                {"HUD.Armor", HUD.ELEMENT_ARMOR},
                {"HUD.Potions", HUD.ELEMENT_POTIONS},
                {"HUD.Keystrokes", HUD.ELEMENT_KEYSTROKES}
        };
        StringBuilder selected = new StringBuilder();
        boolean hadLegacy = false;
        for (String[] entry : legacy) {
            String raw = values.get(entry[0]);
            if (raw == null) continue;
            hadLegacy = true;
            if (!Boolean.parseBoolean(raw)) continue;
            if (selected.length() > 0) selected.append(',');
            selected.append(entry[1]);
        }
        if (hadLegacy) values.put("HUD.Elements", selected.toString());
    }

    /** Keybind Viewer is Hotkeys now; keep an existing HUD whitelist entry selected. */
    private static void migrateHotkeysName(Map<String, String> values) {
        String elements = values.get("HUD.Elements");
        if (elements == null || elements.isEmpty()) return;
        StringBuilder out = new StringBuilder();
        boolean changed = false;
        for (String name : elements.split(",")) {
            String entry = name.trim();
            if (entry.equals("Keybind Viewer")) {
                entry = HUD.ELEMENT_HOTKEYS;
                changed = true;
            }
            if (out.length() > 0) out.append(',');
            out.append(entry);
        }
        if (changed) values.put("HUD.Elements", out.toString());
    }

    /**
     * Module List left the HUD and is the Array List module now. Its toggle, filters and saved
     * corner move to the module's own keys, and the old HUD keys are dropped.
     */
    private static void migrateArrayList(Map<String, String> values) {
        String enabled = values.get("HUD.Module List");
        if (enabled != null) values.putIfAbsent("Array List.enabled", enabled);
        String[] filters = {"Hide Tags", "Hide Render Modules", "Hide Player Modules", "DumbNames"};
        for (String filter : filters) {
            copyValue(values, "HUD." + filter, "Array List." + filter);
            values.remove("HUD." + filter);
        }
        values.remove("HUD.Module List");

        String right = values.get("Hud.moduleList.right");
        if (right != null) {
            // X is the distance from the right screen edge, so the saved corner follows a
            // different GUI scale instead of pointing at a fixed pixel column.
            try {
                int width = new ScaledResolution(Minecraft.getMinecraft()).getScaledWidth();
                int offset = Math.max(0, width - Integer.parseInt(right));
                values.putIfAbsent("Array List.X", Integer.toString(offset));
            } catch (NumberFormatException ignored) {
            }
        }
        copyValue(values, "Hud.moduleList.y", "Array List.Y");
        values.keySet().removeIf(key -> key.startsWith("Hud.moduleList."));
    }

    /** Scaffold.Tower was a boolean before the Tower mode setting existed. */
    private static void migrateScaffoldTower(Map<String, String> values) {
        String raw = values.get("Scaffold.Tower");
        if (raw == null) return;
        if (raw.equalsIgnoreCase("true")) values.put("Scaffold.Tower", "1");
        else if (raw.equalsIgnoreCase("false")) values.put("Scaffold.Tower", "0");
    }

    /**
     * Scaffold was recoded to OpenAdjust's settings. The old mode indices meant Normal/Legit,
     * which do not line up with the current Normal mode, so any saved non-zero index is reset.
     * The old Tower switch becomes the option that replaced it.
     */
    private static void migrateScaffoldOptions(Map<String, String> values) {
        String mode = values.get("Scaffold.Mode");
        if (mode != null && !"0".equals(mode)) values.put("Scaffold.Mode", "0");
        String tower = values.get("Scaffold.Tower");
        if (tower != null) {
            values.put("Scaffold.Tower", "0".equals(tower) ? "false" : "true");
        }
    }

    /** Item Spoof became the Swapping dropdown; its two states map one to one. */
    private static void migrateScaffoldSwap(Map<String, String> values) {
        String raw = values.get("Scaffold.ItemSpoof");
        if (raw == null) return;
        values.remove("Scaffold.ItemSpoof");
        if (values.containsKey("Scaffold.Swapping.Mode")) return;
        values.put("Scaffold.Swapping.Mode", Boolean.parseBoolean(raw)
                ? ScaffoldSettings.SWAP_SILENT : ScaffoldSettings.SWAP_LEGIT);
    }

    /** The recode briefly exposed Sprint as an Allow Sprint boolean; the dropdown is back. */
    private static void migrateScaffoldSprint(Map<String, String> values) {
        String allow = values.get("Scaffold.Allow Sprint");
        if (allow == null) return;
        if (!values.containsKey("Scaffold.Sprint")) {
            values.put("Scaffold.Sprint", Boolean.parseBoolean(allow)
                    ? ScaffoldSettings.SPRINT_NORMAL : ScaffoldSettings.SPRINT_NONE);
        }
        values.remove("Scaffold.Allow Sprint");
    }

    /**
     * Telly was removed from Scaffold. In the old list Telly was index 1 and Expand index 2;
     * after removal Expand is index 1, so old Telly must become Normal rather than silently
     * loading as Expand.
     */
    private static void migrateScaffoldRemoveTelly(Map<String, String> values) {
        String mode = values.get("Scaffold.Mode");
        if (mode == null) return;
        try {
            int index = Integer.parseInt(mode);
            if (index == 2) values.put("Scaffold.Mode", "1");
            else if (index != 0) values.put("Scaffold.Mode", "0");
        } catch (NumberFormatException ignored) {
        }
    }

    /** Converts legacy 0..100 knockback sliders to the current -1..1 multipliers. */
    private static void migrateVelocityScale(Map<String, String> values, String key) {
        String raw = values.get(key);
        if (raw == null) return;
        try {
            double old = Double.parseDouble(raw);
            if (Math.abs(old) <= 1.0D) return;
            double scaled = old / 100.0D;
            double snapped = Math.round(scaled * 10.0D) / 10.0D;
            values.put(key, Double.toString(Math.max(-1.0D, Math.min(1.0D, snapped))));
        } catch (NumberFormatException ignored) {
        }
    }

    /**
     * AimAssist lost a middle smoothing entry. Its old slot becomes Linear; a config that had
     * the removed mode falls back to Linear rather than silently selecting a different mode.
     */
    private static void migrateRemovedSmoothingModes(Map<String, String> values) {
        String aimAssist = values.get("AimAssist.Smoothing");
        if ("2".equals(aimAssist)) values.put("AimAssist.Smoothing", "1");
    }

    /**
     * AutoBlock lost Watchdog 1.12, and Watchdog 2 is Hypixel now. A config may store the old
     * name or its slot number, so map both to the new name before the mode setting loads.
     */
    private static void migrateAutoBlockModes(Map<String, String> values) {
        String raw = values.get("AutoBlock.Block Mode");
        if (raw == null) return;
        String[] oldModes = {"None", "Fake", "Vanilla", "Vanilla ReBlock", "Legit", "Blink",
                "Grim", "Old Intave", "Watchdog", "Watchdog 2", "Watchdog 1.12"};
        String mode = raw;
        try {
            int index = Integer.parseInt(raw);
            if (index >= 0 && index < oldModes.length) mode = oldModes[index];
        } catch (NumberFormatException ignored) {
        }
        if ("Watchdog 1.12".equals(mode)) mode = "Watchdog";
        else if ("Watchdog 2".equals(mode)) mode = "Hypixel";
        values.put("AutoBlock.Block Mode", mode);
    }

    /**
     * Speed's Fake Strafe entry and NoFall's Rettungsplatform and Spartan-Phase524 entries were
     * removed. ModeSetting stores the selected index, so every entry after a removed one shifts;
     * a saved config would otherwise load a different mode without saying so.
     */
    private static void migrateRemovedModeEntries(Map<String, String> values) {
        String speedMode = values.get("Speed.Mode");
        if (speedMode != null) {
            try {
                int index = Integer.parseInt(speedMode);
                if (index == 5) values.put("Speed.Mode", "0");
                else if (index >= 6) values.put("Speed.Mode", Integer.toString(index - 1));
            } catch (NumberFormatException ignored) {
            }
        }

        String noFallMode = values.get("NoFall.Mode");
        if (noFallMode != null) {
            try {
                int index = Integer.parseInt(noFallMode);
                if (index == 7) values.put("NoFall.Mode", "5");
                else if (index == 8) values.put("NoFall.Mode", "3");
                else if (index >= 9) values.put("NoFall.Mode", Integer.toString(index - 2));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    public void load(ModuleManager modules, HudManager hud) {
        File source = file.exists() ? file : legacyFile;
        if (!source.exists()) return;
        Map<String, String> values = new HashMap<>();
        try {
            for (String line : Files.readAllLines(source.toPath(), Charset.forName("UTF-8"))) {
                int idx = line.indexOf('=');
                if (idx < 0) continue;
                values.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
            }
        } catch (IOException e) {
            return;
        }

        migrateLegacyBrandKeys(values);

        int configVersion = 0;
        String version = values.get(CONFIG_VERSION_KEY);
        if (version != null) {
            try {
                configVersion = Integer.parseInt(version);
            } catch (NumberFormatException ignored) {
            }
        }

        String accent = values.get("twocrit.accent");
        // The default accent moved from the old blue to red; only carry configs that never
        // changed it. Saving with the new version stops a deliberate 1B395C from being reset.
        if (accent != null && configVersion < 2 && accent.equalsIgnoreCase("1B395C")) {
            accent = "FF5555";
            values.put("twocrit.accent", accent);
        }
        // The shipped accent then moved from red to the reference menu's periwinkle. Follow it
        // only for configs still on the old default; a deliberately chosen colour is kept.
        if (accent != null && configVersion < 6 && accent.equalsIgnoreCase("FF5555")) {
            accent = "425AD2";
            values.put("twocrit.accent", accent);
        }
        // And now to banana amber, the client's own gold. Same rule: only configs that never
        // changed the shipped default follow it, so a hand-picked colour stays put.
        if (accent != null && configVersion < 7 && accent.equalsIgnoreCase("425AD2")) {
            accent = "F0A612";
            values.put("twocrit.accent", accent);
        }
        if (accent != null) {
            try {
                Theme.ACCENT = 0xFF000000 | (Integer.parseInt(accent, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
            }
        }
        String rainbow = values.get("twocrit.rainbow");
        if (rainbow != null) {
            CommandManager.rainbow = rainbow.equalsIgnoreCase("true");
        }

        // Renamed modules keep their old settings and binds.
        // AutoSprint is the current name after the rename, so it must overwrite stale Sprint
        // keys from before that rename. Sprint-only settings AutoSprint never had are kept.
        for (Map.Entry<String, String> entry : new ArrayList<>(values.entrySet())) {
            if (entry.getKey().startsWith("AutoSprint.")) {
                values.put("Sprint." + entry.getKey().substring("AutoSprint.".length()),
                        entry.getValue());
            }
        }
        // NoClickDelay is a DelayRemovers toggle now. Carry its toggle, bind, favourite and
        // click setting to the new module, then drop the old keys.
        migrateRenamedModule(values, "No Click Delay", "NoClickDelay");
        copyModuleState(values, "NoClickDelay", "DelayRemovers");
        if ("true".equalsIgnoreCase(values.get("NoClickDelay.enabled"))) {
            values.putIfAbsent("DelayRemovers.No Click Delay", "true");
        }
        values.keySet().removeIf(key -> key.startsWith("NoClickDelay."));
        migrateRenamedModule(values, "Internet", "Blink");
        migrateRenamedModule(values, "NoSlow", "NoSlowdown");
        // TargetHUD is TargetInfo now. Keep its toggle, bind and saved HUD position.
        copyValue(values, "Hud.targetHud.x", "Hud.targetInfo.x");
        copyValue(values, "Hud.targetHud.y", "Hud.targetInfo.y");
        copyValue(values, "TargetHUD.Scale", "Hud.targetInfo.scale");
        moveRenamedModule(values, "TargetHUD", "TargetInfo");
        // Chams is part of ESP now; carry its old toggle and colour into the merged module.
        copyValue(values, "Chams.enabled", "ESP.Chams");
        copyValue(values, "Chams.Color", "ESP.Chams Color");
        values.keySet().removeIf(key -> key.startsWith("Chams."));
        // The Interface module became GUI, then HUD. Both old prefixes still populate the
        // HUD settings; GUI wins if a config happens to contain both.
        migrateRenamedModule(values, "GUI", "HUD");
        migrateRenamedModule(values, "Interface", "HUD");
        migrateTweaksModules(values);
        migrateAnticheat(values);
        // Hotkeys (formerly Keybind Viewer) used to be its own module; it is a HUD toggle now.
        if ("true".equalsIgnoreCase(values.get("Keybind Viewer.enabled"))) {
            values.putIfAbsent("HUD.Keybind Viewer", "true");
        }
        // The HUD's Panel Mode dropdown was renamed to Background; keep the saved choice.
        copyValue(values, "HUD.Panel Mode", "HUD.Background");
        // Backtrack briefly carried the KBDelay name; those keys belong to Backtrack again.
        if (configVersion < 5) {
            moveRenamedModule(values, "KBDelay", "Backtrack");
        }
        // Eagle's edge guard is now Scaffold's Legit mode; carry the gates over. Its Distance
        // measured from the player, while Legit now sneaks at the block edge, so it has no
        // equivalent and the new Edge Lookahead keeps its default.
        migrateRenamedModule(values, "LegitScaffold", "Eagle");
        // BlockOverlay is Block ESP now, and BedESP is gone because the overlay's Beds toggle
        // draws it. Carry an enabled BedESP over as Beds before the overlay's keys move, so
        // its old Beds value cannot turn the carried toggle back off.
        if ("true".equalsIgnoreCase(values.get("BedESP.enabled"))) {
            values.putIfAbsent("BlockESP.Beds", "true");
        }
        values.keySet().removeIf(key -> key.startsWith("BedESP."));
        moveRenamedModule(values, "BlockOverlay", "BlockESP");

        // Speed's mode slot 2 held the removed HurtBoost; LowHop was added there in v3.
        if (configVersion < 3 && "2".equals(values.get("Speed.Mode"))) {
            values.put("Speed.Mode", "0");
        }

        // KillAura's Rotations lost the Off entry, so its indices shift for configs
        // written before version 4.
        if (configVersion < 4) {
            String rotations = values.get("KillAura.Rotations");
            if ("1".equals(rotations)) values.put("KillAura.Rotations", "0");
            else if ("2".equals(rotations)) values.put("KillAura.Rotations", "1");
            if ("2".equals(values.get("KillAura.Mode"))) values.put("KillAura.Mode", "0");
        }

        // KillAura now ships with Silent rotations: the camera stays free while the server
        // receives the aim. Configs still on the old camera default follow it; Lock View can
        // be selected again afterwards, and saving with the new version keeps that choice.
        if (configVersion < 8 && "0".equals(values.get("KillAura.Rotations"))) {
            values.put("KillAura.Rotations", "1");
        }

        // Flight's removed NCP and Vulcan entries used to clamp to Packet at slots 2 and 3.
        // Rewound now takes slot 2, so keep configs written before it existed on Packet.
        if (configVersion < 9) {
            String flightMode = values.get("Flight.Mode");
            if ("2".equals(flightMode) || "3".equals(flightMode)) {
                values.put("Flight.Mode", "1");
            }
        }
        // Flight's Damage mode became Adjust's Rewound mode; carry its speed over. The old
        // knockback boost has no equivalent in Adjust's staged speed profile.
        if (configVersion < 10) {
            copyValue(values, "Flight.Damage Speed", "Flight.Speed");
        }

        // Players Only became independent target filters. An old all-entities setting
        // should still include passive and hostile mobs on the next load.
        if ("false".equalsIgnoreCase(values.get("KillAura.Players Only"))) {
            values.putIfAbsent("KillAura.Players", "true");
            values.putIfAbsent("KillAura.Passive", "true");
            values.putIfAbsent("KillAura.Hostile", "true");
        }

        // AntiKnockback is now Velocity. Carry its settings, bind, HUD visibility and old
        // Edit mode name across before applying the multiplier migration.
        moveRenamedModule(values, "AntiKnockback", "Velocity");
        if ("Edit".equals(values.get("Velocity.Mode"))) {
            values.put("Velocity.Mode", "Standard");
        }
        // Velocity's knockback multipliers used to be stored as 0..100 percentages.
        migrateVelocityScale(values, "Velocity.Horizontal");
        migrateVelocityScale(values, "Velocity.Vertical");
        // Vertical no longer accepts negative multipliers; an old value that slipped
        // through would turn a downward push into an upward launch.
        String velocityVertical = values.get("Velocity.Vertical");
        if (velocityVertical != null) {
            try {
                if (Double.parseDouble(velocityVertical) < 0.0D) {
                    values.put("Velocity.Vertical", "0.0");
                }
            } catch (NumberFormatException ignored) {
            }
        }
        // Only pre-v12 configs stored the old Tower index; current configs store a boolean.
        if (configVersion < 12) migrateScaffoldTower(values);
        if (configVersion < 12) migrateScaffoldOptions(values);
        if (configVersion < 15) migrateScaffoldRemoveTelly(values);
        if (configVersion < 24) migrateRemovedSmoothingModes(values);
        if (configVersion < 23) migrateLeftClickerTrigger(values);
        if (configVersion < 22) migrateHudElements(values);
        migrateHotkeysName(values);
        migrateArrayList(values);
        if (configVersion < 18) migrateRemovedModeEntries(values);
        // The module is Scaffold again. Move everything written under Bridge, including the
        // block-counter HUD position, so a config keeps working.
        if (configVersion < 21) {
            moveRenamedModule(values, "Bridge", "Scaffold");
            moveRenamedModule(values, "Hud.bridgeBlocks", "Hud.scaffoldBlocks");
        }
        // Run after the Bridge rename so a config that predates it still finds the old key.
        migrateScaffoldSprint(values);
        migrateScaffoldSwap(values);
        // Eagle's edge guard is now Scaffold's Legit mode. Fill these after Bridge's keys
        // have moved, so a config that already had its own gates keeps them.
        copyValue(values, "Eagle.While Sneaking", "Scaffold.While Sneaking");
        copyValue(values, "Eagle.While In Air", "Scaffold.While In Air");
        // KillAura and LeftClicker use a CPS range instead of a single number; RightClicker's
        // CPS control is now the same two-handle slider. A single CPS becomes a range whose
        // ends meet, which preserves its old fixed value.
        migrateSingleToRange(values, "KillAura.CPS");
        migrateSingleToRange(values, "LeftClicker.CPS");
        migrateSingleToRange(values, "RightClicker.CPS");
        // Timer's single Speed is Classic mode's speed now. The module used to have no mode
        // choice, so a config written before v14 keeps its number in Classic.
        if (configVersion < 14) {
            copyValue(values, "Timer.Speed", "Timer.Classic.Speed");
            copyValue(values, "NoFall.Fall Distance", "NoFall.FallDistance");

            // NoFall's old list was Packet, Spoof. Both indices moved into the 0.43.0 list.
            String oldNoFallMode = values.get("NoFall.Mode");
            if ("0".equals(oldNoFallMode)) values.put("NoFall.Mode", "3");
            else if ("1".equals(oldNoFallMode)) values.put("NoFall.Mode", "0");

            // NoSlowdown's old Vanilla/NCP switch became the Blocking mode tree. NCP was a
            // sword-release bypass, so it maps to Reuse; the item toggles map to the trees.
            String oldNoSlowMode = values.get("NoSlowdown.Mode");
            if ("1".equals(oldNoSlowMode)) values.putIfAbsent("NoSlowdown.Blocking.Mode", "1");
            String oldItems = values.get("NoSlowdown.Items");
            if ("false".equalsIgnoreCase(oldItems)) {
                values.putIfAbsent("NoSlowdown.Blocking.Enabled", "false");
                values.putIfAbsent("NoSlowdown.Consume.Enabled", "false");
                values.putIfAbsent("NoSlowdown.Bow.Enabled", "false");
            }
            String oldSoulSand = values.get("NoSlowdown.Soul Sand");
            if ("false".equalsIgnoreCase(oldSoulSand)) {
                values.putIfAbsent("NoSlowdown.Soulsand.Enabled", "false");
            }
        }

        if (configVersion < 33) migrateAutoBlockModes(values);
        if (configVersion < 30) migrateTargets(values);
        // Shared filters are ready before any module's onEnable runs.
        loadTargets(values);

        for (Module module : modules.getModules()) {
            String bindMode = values.get(module.getName() + ".bindMode");
            module.setHoldBind("hold".equalsIgnoreCase(bindMode));
            module.setFavorite(Boolean.parseBoolean(values.get(module.getName() + ".favorite")));

            String enabled = values.get(module.getName() + ".enabled");
            // A hold bind is only meant to be on while its key is down, so never restore it as on.
            if (enabled != null && module.isPersistentEnabled()
                    && !(module.isHoldBind() && enabled.equalsIgnoreCase("true"))) {
                module.setEnabled(enabled.equalsIgnoreCase("true"));
            }
            String key = values.get(module.getName() + ".key");
            if (key != null) {
                try {
                    module.setKey(Integer.parseInt(key));
                } catch (NumberFormatException ignored) {
                }
            }
            for (Setting setting : module.getSettings()) {
                String value = values.get(module.getName() + "." + setting.getConfigKey());
                if (value != null) setting.fromConfigString(value);
            }
        }

        if (hud != null) loadHud(values, hud);

        // The accent lives on HUD again. Older configs may only have twocrit.accent, and
        // configs written while the row was on ClickGUI have ClickGUI.Accent, so carry either
        // value into the HUD row instead of letting its default overwrite a hand-picked colour.
        HUD hudModule = HUD.get();
        if (hudModule != null && !CommandManager.rainbow) {
            String accentValue = values.get("HUD.Accent");
            if (accentValue == null) accentValue = values.get("ClickGUI.Accent");
            if (values.containsKey("HUD.Accent")) {
                hudModule.applyAccent();
            } else if (accentValue != null) {
                try {
                    hudModule.setAccentValue(Integer.parseInt(accentValue, 16));
                } catch (NumberFormatException ignored) {
                    hudModule.setAccentValue(Theme.ACCENT);
                }
                hudModule.applyAccent();
            } else {
                hudModule.setAccentValue(Theme.ACCENT);
            }
        }
    }
}