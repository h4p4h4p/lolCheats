package com.potassium.config;

import com.potassium.Potassium;
import com.potassium.command.CommandManager;
import com.potassium.gui.ClickGUI;
import com.potassium.gui.Panel;
import com.potassium.gui.Theme;
import com.potassium.module.HUD;
import com.potassium.hud.HudManager;
import com.potassium.hud.TextHudElement;
import com.potassium.module.Module;
import com.potassium.module.ModuleManager;
import com.potassium.settings.Setting;
import net.minecraft.client.Minecraft;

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

    private static final String CONFIG_VERSION_KEY = "potassium.configVersion";
    private static final String CONFIG_VERSION = "14";

    private final File file;

    public ConfigManager() {
        this.file = new File(Minecraft.getMinecraft().mcDataDir, "config/potassium.cfg");
    }

    /**
     * Applies a config downloaded from the Configurations panel.
     *
     * <p>The previous file is kept as {@code potassium.cfg.bak}: an online config replaces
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
                File backup = new File(parent, "potassium.cfg.bak");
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
        lines.add("potassium.accent=" + String.format("%06X", Theme.ACCENT & 0xFFFFFF));
        lines.add("potassium.rainbow=" + CommandManager.rainbow);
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
        if (hud != null) saveHud(lines, hud);
        saveGuiLayout(lines);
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
        if (hud.getModuleList().hasStoredPosition()) {
            // The list is anchored by its right edge so the corner stays where it was placed.
            lines.add("Hud.moduleList.right=" + hud.getModuleList().getStoredRightEdge());
            lines.add("Hud.moduleList.y=" + hud.getModuleList().getStoredY());
        }
        if (hud.getKeybindViewer().hasStoredPosition()) {
            lines.add("Hud.keybinds.x=" + hud.getKeybindViewer().getStoredX());
            lines.add("Hud.keybinds.y=" + hud.getKeybindViewer().getStoredY());
        }
        lines.add("Hud.fps.x=" + hud.getFps().getStoredX());
        lines.add("Hud.fps.y=" + hud.getFps().getStoredY());
        lines.add("Hud.bps.x=" + hud.getBps().getStoredX());
        lines.add("Hud.bps.y=" + hud.getBps().getStoredY());
        lines.add("Hud.scaffoldBlocks.x=" + hud.getScaffoldBlocks().getStoredX());
        lines.add("Hud.scaffoldBlocks.y=" + hud.getScaffoldBlocks().getStoredY());
        lines.add("Hud.flagDetector.x=" + hud.getFlagDetector().getStoredX());
        lines.add("Hud.flagDetector.y=" + hud.getFlagDetector().getStoredY());
        lines.add("Hud.blinkText.x=" + hud.getBlinkText().getStoredX());
        lines.add("Hud.blinkText.y=" + hud.getBlinkText().getStoredY());
        lines.add("Hud.armor.x=" + hud.getArmor().getStoredX());
        lines.add("Hud.armor.y=" + hud.getArmor().getStoredY());
        lines.add("Hud.potions.x=" + hud.getPotions().getStoredX());
        lines.add("Hud.potions.y=" + hud.getPotions().getStoredY());
        lines.add("Hud.keystrokes.x=" + hud.getKeystrokes().getStoredX());
        lines.add("Hud.keystrokes.y=" + hud.getKeystrokes().getStoredY());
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
        if (values.containsKey("Hud.moduleList.right")) {
            hud.getModuleList().setRightEdge(intValue(values, "Hud.moduleList.right",
                    hud.getModuleList().getStoredRightEdge()));
        } else if (values.containsKey("Hud.moduleList.x")) {
            // Older configs stored the left edge; keep that spot and anchor on its right edge.
            hud.getModuleList().setX(intValue(values, "Hud.moduleList.x", hud.getModuleList().getX()));
        }
        if (values.containsKey("Hud.moduleList.y")) {
            hud.getModuleList().setY(intValue(values, "Hud.moduleList.y", hud.getModuleList().getY()));
        }
        if (values.containsKey("Hud.keybinds.x")) {
            hud.getKeybindViewer().setX(intValue(values, "Hud.keybinds.x",
                    hud.getKeybindViewer().getX()));
        }
        if (values.containsKey("Hud.keybinds.y")) {
            hud.getKeybindViewer().setY(intValue(values, "Hud.keybinds.y",
                    hud.getKeybindViewer().getY()));
        }
        hud.getFps().setX(intValue(values, "Hud.fps.x", hud.getFps().getX()));
        hud.getFps().setY(intValue(values, "Hud.fps.y", hud.getFps().getY()));
        hud.getBps().setX(intValue(values, "Hud.bps.x", hud.getBps().getX()));
        hud.getBps().setY(intValue(values, "Hud.bps.y", hud.getBps().getY()));
        hud.getScaffoldBlocks().setX(intValue(values, "Hud.scaffoldBlocks.x",
                hud.getScaffoldBlocks().getX()));
        hud.getScaffoldBlocks().setY(intValue(values, "Hud.scaffoldBlocks.y",
                hud.getScaffoldBlocks().getY()));
        hud.getFlagDetector().setX(intValue(values, "Hud.flagDetector.x",
                hud.getFlagDetector().getX()));
        hud.getFlagDetector().setY(intValue(values, "Hud.flagDetector.y",
                hud.getFlagDetector().getY()));
        hud.getArmor().setX(intValue(values, "Hud.armor.x", hud.getArmor().getX()));
        hud.getArmor().setY(intValue(values, "Hud.armor.y", hud.getArmor().getY()));
        hud.getPotions().setX(intValue(values, "Hud.potions.x", hud.getPotions().getX()));
        hud.getPotions().setY(intValue(values, "Hud.potions.y", hud.getPotions().getY()));
        hud.getKeystrokes().setX(intValue(values, "Hud.keystrokes.x", hud.getKeystrokes().getX()));
        hud.getKeystrokes().setY(intValue(values, "Hud.keystrokes.y", hud.getKeystrokes().getY()));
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

    private static float floatValue(Map<String, String> values, String key, float fallback) {
        String raw = values.get(key);
        if (raw == null) return fallback;
        try {
            return Float.parseFloat(raw);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * Panel positions and collapsed state, saved only while the HUD's Persist GUI Layout
     * toggle is on. With it off the ClickGUI keeps re-flowing its columns on every open,
     * which is the behaviour it had before the toggle existed.
     */
    private static void saveGuiLayout(List<String> lines) {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.clickGui == null
                || Potassium.INSTANCE.moduleManager == null) {
            return;
        }
        Module hudModule = Potassium.INSTANCE.moduleManager.getModule("HUD");
        if (!(hudModule instanceof HUD) || !((HUD) hudModule).shouldPersistGuiLayout()) return;

        ClickGUI gui = Potassium.INSTANCE.clickGui;
        for (Panel panel : gui.getPanels()) {
            String key = "Gui." + panel.getCategory().name();
            lines.add(key + ".x=" + panel.getX());
            lines.add(key + ".y=" + panel.getY());
            lines.add(key + ".collapsed=" + panel.isCollapsed());
        }
    }

    private static void loadGuiLayout(Map<String, String> values) {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.clickGui == null) return;
        for (Panel panel : Potassium.INSTANCE.clickGui.getPanels()) {
            String key = "Gui." + panel.getCategory().name();
            if (!values.containsKey(key + ".x")) continue;
            panel.restoreLayout(floatValue(values, key + ".x", panel.getX()),
                    floatValue(values, key + ".y", panel.getY()),
                    Boolean.parseBoolean(values.get(key + ".collapsed")));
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
     * The old Sprint and Tower switches become the options that replaced them.
     */
    private static void migrateScaffoldOptions(Map<String, String> values) {
        String mode = values.get("Scaffold.Mode");
        if (mode != null && !"0".equals(mode)) values.put("Scaffold.Mode", "0");
        String sprint = values.get("Scaffold.Sprint");
        if (sprint != null) {
            values.put("Scaffold.Allow Sprint", "0".equals(sprint) ? "true" : "false");
        }
        String tower = values.get("Scaffold.Tower");
        if (tower != null) {
            values.put("Scaffold.Tower", "0".equals(tower) ? "false" : "true");
        }
    }

    /** Converts the old 0..100 AntiKnockback sliders to the current -1..1 multipliers. */
    private static void migrateAntiKnockbackScale(Map<String, String> values, String key) {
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

    public void load(ModuleManager modules, HudManager hud) {
        if (!file.exists()) return;
        Map<String, String> values = new HashMap<>();
        try {
            for (String line : Files.readAllLines(file.toPath(), Charset.forName("UTF-8"))) {
                int idx = line.indexOf('=');
                if (idx < 0) continue;
                values.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
            }
        } catch (IOException e) {
            return;
        }


        int configVersion = 0;
        String version = values.get(CONFIG_VERSION_KEY);
        if (version != null) {
            try {
                configVersion = Integer.parseInt(version);
            } catch (NumberFormatException ignored) {
            }
        }

        String accent = values.get("potassium.accent");
        // The default accent moved from the old blue to red; only carry configs that never
        // changed it. Saving with the new version stops a deliberate 1B395C from being reset.
        if (accent != null && configVersion < 2 && accent.equalsIgnoreCase("1B395C")) {
            accent = "FF5555";
            values.put("potassium.accent", accent);
        }
        // The shipped accent then moved from red to the reference menu's periwinkle. Follow it
        // only for configs still on the old default; a deliberately chosen colour is kept.
        if (accent != null && configVersion < 6 && accent.equalsIgnoreCase("FF5555")) {
            accent = "425AD2";
            values.put("potassium.accent", accent);
        }
        // And now to banana amber, the client's own gold. Same rule: only configs that never
        // changed the shipped default follow it, so a hand-picked colour stays put.
        if (accent != null && configVersion < 7 && accent.equalsIgnoreCase("425AD2")) {
            accent = "F0A612";
            values.put("potassium.accent", accent);
        }
        if (accent != null) {
            try {
                Theme.ACCENT = 0xFF000000 | (Integer.parseInt(accent, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
            }
        }
        String rainbow = values.get("potassium.rainbow");
        if (rainbow != null) {
            CommandManager.rainbow = rainbow.equalsIgnoreCase("true");
        }

        // Renamed modules keep their old settings and binds.
        migrateRenamedModule(values, "Sprint", "AutoSprint");
        migrateRenamedModule(values, "Internet", "Blink");
        migrateRenamedModule(values, "NoSlow", "NoSlowdown");
        // The Interface module became GUI, then HUD. Both old prefixes still populate the
        // HUD settings; GUI wins if a config happens to contain both.
        migrateRenamedModule(values, "GUI", "HUD");
        migrateRenamedModule(values, "Interface", "HUD");
        // Keybind Viewer used to be its own module; it is a HUD toggle now.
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
        copyValue(values, "Eagle.While Sneaking", "Scaffold.While Sneaking");
        copyValue(values, "Eagle.While In Air", "Scaffold.While In Air");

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

        // KillAura's Blocking was briefly the mode dropdown itself (Off, Packet, Vanilla,
        // Fake). It is now an enable toggle plus a Block Mode; carry the old index over.
        String oldKillAuraBlocking = values.get("KillAura.Blocking");
        if (oldKillAuraBlocking != null && oldKillAuraBlocking.matches("[0-3]")) {
            int oldBlockingIndex = Integer.parseInt(oldKillAuraBlocking);
            values.put("KillAura.Blocking", Boolean.toString(oldBlockingIndex != 0));
            values.put("KillAura.Block Mode", Integer.toString(Math.max(0, oldBlockingIndex - 1)));
        }

        // Packet Visible was removed. Keep configs that selected it on a visible mode
        // instead of letting the old index clamp to Fake.
        if (configVersion < 11 && "3".equals(values.get("KillAura.Block Mode"))) {
            values.put("KillAura.Block Mode", "1");
        }

        // Players Only became independent target filters. An old all-entities setting
        // should still include passive and hostile mobs on the next load.
        if ("false".equalsIgnoreCase(values.get("KillAura.Players Only"))) {
            values.putIfAbsent("KillAura.Players", "true");
            values.putIfAbsent("KillAura.Passive", "true");
            values.putIfAbsent("KillAura.Hostile", "true");
        }

        // KillAura's Movement Fix was a boolean; Strict (1) is the old true state.
        String oldKillAuraMoveFix = values.get("KillAura.Movement Fix");
        if (oldKillAuraMoveFix != null
                && (oldKillAuraMoveFix.equalsIgnoreCase("true")
                || oldKillAuraMoveFix.equalsIgnoreCase("false"))) {
            values.put("KillAura.Movement Fix",
                    oldKillAuraMoveFix.equalsIgnoreCase("true") ? "1" : "0");
        }

        // AntiKnockback's knockback multipliers used to be stored as 0..100 percentages.
        migrateAntiKnockbackScale(values, "AntiKnockback.Horizontal");
        migrateAntiKnockbackScale(values, "AntiKnockback.Vertical");
        migrateScaffoldTower(values);
        if (configVersion < 12) migrateScaffoldOptions(values);
        // No Ascend is Keep Y now: an enabled guard carries over as On. Its bind and its
        // Flat/Buffer mode are gone, and Jump Key is a new choice with no old equivalent.
        if (configVersion < 13 && "true".equalsIgnoreCase(values.get("Scaffold.No Ascend"))) {
            values.putIfAbsent("Scaffold.Keep Y", "1");
        }
        // KillAura and LeftClicker use a CPS range instead of a single number; RightClicker's
        // CPS control is now the same two-handle slider. A single CPS becomes a range whose
        // ends meet, which preserves its old fixed value.
        migrateSingleToRange(values, "KillAura.CPS");
        migrateSingleToRange(values, "LeftClicker.CPS");
        migrateSingleToRange(values, "RightClicker.CPS");
        // Scaffold's Place Delay became a tick range; the old single value was a fixed delay.
        String oldPlaceDelay = values.get("Scaffold.Place Delay");
        if (oldPlaceDelay != null && !values.containsKey("Scaffold.Delay")) {
            values.put("Scaffold.Delay", oldPlaceDelay + "-" + oldPlaceDelay);
        }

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

        // The accent now has a HUD colour row as well as the old potassium.accent key. A
        // config written before the row existed has only the old key, so seed the row from it
        // instead of letting the row's default banana overwrite a hand-picked colour.
        HUD hudModule = HUD.get();
        if (hudModule != null && !CommandManager.rainbow) {
            if (values.containsKey("HUD.Accent")) hudModule.applyAccent();
            else hudModule.setAccentValue(Theme.ACCENT);
        }

        loadGuiLayout(values);
    }
}