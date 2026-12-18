package com.twocrit.config;

import com.twocrit.TwoCrit;
import com.twocrit.command.CommandManager;
import com.twocrit.gui.Theme;
import com.twocrit.hud.HudElement;
import com.twocrit.hud.HudManager;
import com.twocrit.module.AntiKnockback;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.module.ModuleManager;
import com.twocrit.module.NoFall;
import com.twocrit.module.Viewmodel;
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

    private static final String CONFIG_VERSION_KEY = "lolcheats.configVersion";
    private static final String CONFIG_VERSION = "48";
    public static final String BACKUP_NAME = "lolcheats.cfg.bak";

    private final File file;
    private final File legacyFile;
    private final File olderLegacyFile;

    public ConfigManager() {
        this.file = new File(Minecraft.getMinecraft().mcDataDir, "config/lolcheats.cfg");
        this.legacyFile = new File(Minecraft.getMinecraft().mcDataDir, "config/twocrit.cfg");
        this.olderLegacyFile = new File(Minecraft.getMinecraft().mcDataDir, "config/potassium.cfg");
    }

    /**
     * Applies a config downloaded from the Configurations panel.
     *
     * <p>The previous file is kept as {@code lolcheats.cfg.bak}: an online config replaces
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
                File backup = new File(parent, BACKUP_NAME);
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
        lines.add("lolcheats.accent=" + String.format("%06X", Theme.ACCENT & 0xFFFFFF));
        lines.add("lolcheats.rainbow=" + CommandManager.rainbow);
        for (Module module : modules.getModules()) {
            lines.add(module.getName() + ".enabled="
                    + (module.isPersistentEnabled() && module.isEnabled()));
            if (module.canBind()) {
                lines.add(module.getName() + ".key=" + module.getKey());
                lines.add(module.getName() + ".bindMode="
                        + (module.isHoldBind() ? "hold" : "toggle"));
            }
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
        if (hud.getHotkeys().hasStoredPosition()) {
            lines.add("Hud.keybinds.x=" + hud.getHotkeys().getStoredX());
            lines.add("Hud.keybinds.y=" + hud.getHotkeys().getStoredY());
        }
        lines.add("Hud.scaffoldBlocks.x=" + hud.getScaffoldBlocks().getStoredX());
        lines.add("Hud.scaffoldBlocks.y=" + hud.getScaffoldBlocks().getStoredY());
        if (hud.getArrayList().hasStoredPosition()) {
            lines.add("Hud.arraylist.x=" + hud.getArrayList().getStoredX());
            lines.add("Hud.arraylist.y=" + hud.getArrayList().getStoredY());
        }
        if (hud.getTargetInfo().hasStoredPosition()) {
            lines.add("Hud.targetInfo.x=" + hud.getTargetInfo().getStoredX());
            lines.add("Hud.targetInfo.y=" + hud.getTargetInfo().getStoredY());
        }
        lines.add("Hud.packetGraph.x=" + hud.getPacketGraph().getStoredX());
        lines.add("Hud.packetGraph.y=" + hud.getPacketGraph().getStoredY());
        for (HudElement element : hud.getElements()) {
            if (element.getScale() != 1.0f) {
                lines.add("Hud." + element.getId() + ".scale=" + element.getScale());
            }
        }
    }

    private static void loadHud(Map<String, String> values, HudManager hud) {
        if (values.containsKey("Hud.keybinds.x") || values.containsKey("Hud.keybinds.y")) {
            hud.getHotkeys().setPosition(
                    intValue(values, "Hud.keybinds.x", hud.getHotkeys().getX()),
                    intValue(values, "Hud.keybinds.y", hud.getHotkeys().getY()));
        }
        hud.getScaffoldBlocks().setX(intValue(values, "Hud.scaffoldBlocks.x",
                hud.getScaffoldBlocks().getX()));
        hud.getScaffoldBlocks().setY(intValue(values, "Hud.scaffoldBlocks.y",
                hud.getScaffoldBlocks().getY()));
        if (values.containsKey("Hud.arraylist.x") || values.containsKey("Hud.arraylist.y")) {
            hud.getArrayList().setPosition(
                    intValue(values, "Hud.arraylist.x", hud.getArrayList().getX()),
                    intValue(values, "Hud.arraylist.y", hud.getArrayList().getY()));
        }
        if (values.containsKey("Hud.targetInfo.x") || values.containsKey("Hud.targetInfo.y")) {
            hud.getTargetInfo().setPosition(
                    intValue(values, "Hud.targetInfo.x", hud.getTargetInfo().getX()),
                    intValue(values, "Hud.targetInfo.y", hud.getTargetInfo().getY()));
        }
        if (values.containsKey("Hud.packetGraph.x") || values.containsKey("Hud.packetGraph.y")) {
            hud.getPacketGraph().setX(intValue(values, "Hud.packetGraph.x",
                    hud.getPacketGraph().getX()));
            hud.getPacketGraph().setY(intValue(values, "Hud.packetGraph.y",
                    hud.getPacketGraph().getY()));
        }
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

    /** Copies a value and lets the source win, used when a merged module is authoritative. */
    private static void copyValueOverwrite(Map<String, String> values, String from, String to) {
        String value = values.get(from);
        if (value != null) values.put(to, value);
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

    /** Carries settings from configs written under the older client names. */
    private static void migrateLegacyBrandKeys(Map<String, String> values) {
        moveKey(values, "potassium.configVersion", "twocrit.configVersion");
        moveKey(values, "potassium.accent", "twocrit.accent");
        moveKey(values, "potassium.rainbow", "twocrit.rainbow");
        moveKey(values, "twocrit.configVersion", "lolcheats.configVersion");
        moveKey(values, "twocrit.accent", "lolcheats.accent");
        moveKey(values, "twocrit.rainbow", "lolcheats.rainbow");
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

    /** ChestStealer's Full Move Mode is called Blatant now; saved names keep the mode. */
    private static void migrateChestStealerMoveMode(Map<String, String> values) {
        if ("Full".equals(values.get("ChestStealer.MoveMode"))) {
            values.put("ChestStealer.MoveMode", "Blatant");
        }
    }

    /**
     * Chams left PlayerESP and is PlayerChams now. A config can hold the old standalone Chams
     * module (toggle, colour, bind) or the PlayerESP Chams toggle and colour. Both carry onto
     * PlayerChams, and the silhouette colour becomes V-Color and O-Color so the through-wall
     * silhouette keeps its colour. The old keys are dropped.
     */
    private static void migratePlayerChams(Map<String, String> values) {
        if ("true".equalsIgnoreCase(values.get("PlayerESP.Chams"))
                || "true".equalsIgnoreCase(values.get("Chams.enabled"))) {
            values.putIfAbsent("PlayerChams.enabled", "true");
        }
        String mergedColor = values.get("PlayerESP.Chams Color");
        if (mergedColor != null) {
            values.putIfAbsent("PlayerChams.V-Color", mergedColor);
            values.putIfAbsent("PlayerChams.O-Color", mergedColor);
        }
        String oldColor = values.get("Chams.Color");
        if (oldColor != null) {
            values.putIfAbsent("PlayerChams.V-Color", oldColor);
            values.putIfAbsent("PlayerChams.O-Color", oldColor);
        }
        copyModuleState(values, "Chams", "PlayerChams");
        values.keySet().removeIf(key -> key.equals("PlayerESP.Chams")
                || key.equals("PlayerESP.Chams Color")
                || key.startsWith("Chams."));
    }

    /**
     * BlockESP is split back into ChestESP and BedESP. The old module's Containers, Beds and
     * Obsidian toggles decide which new module starts enabled. Its shared rows are copied to
     * both, and the old prefix is dropped. An old BedESP config keeps its own keys because the
     * new module has the same name.
     */
    private static void migrateBlockEspSplit(Map<String, String> values) {
        boolean hasBlockEsp = values.containsKey("BlockESP.enabled")
                || values.containsKey("BlockESP.Containers")
                || values.containsKey("BlockESP.Beds")
                || values.containsKey("BlockESP.Obsidian");
        if (!hasBlockEsp) return;

        boolean enabled = "true".equalsIgnoreCase(values.get("BlockESP.enabled"));
        boolean containers = !"false".equalsIgnoreCase(values.get("BlockESP.Containers"));
        boolean beds = "true".equalsIgnoreCase(values.get("BlockESP.Beds"));
        boolean obsidian = "true".equalsIgnoreCase(values.get("BlockESP.Obsidian"));
        boolean lookingAt = !"false".equalsIgnoreCase(values.get("BlockESP.Looking At"));
        boolean chestConfigured = containers || lookingAt;
        boolean bedConfigured = beds || obsidian;

        // The merged BlockESP is newer than a pre-merge BedESP, so its values win.
        values.put("ChestESP.enabled", Boolean.toString(enabled && chestConfigured));
        copyValueOverwrite(values, "BlockESP.Container Color", "ChestESP.Container Color");
        copyValueOverwrite(values, "BlockESP.Looking At", "ChestESP.Looking At");
        copyValueOverwrite(values, "BlockESP.Look Color", "ChestESP.Look Color");
        copyValueOverwrite(values, "BlockESP.Range", "ChestESP.Range");
        copyValueOverwrite(values, "BlockESP.Fill", "ChestESP.Fill");
        copyValueOverwrite(values, "BlockESP.Outline", "ChestESP.Outline");
        copyValueOverwrite(values, "BlockESP.Through Walls", "ChestESP.Through Walls");
        copyValueOverwrite(values, "BlockESP.Group", "ChestESP.Group");
        if (chestConfigured) {
            copyValueOverwrite(values, "BlockESP.key", "ChestESP.key");
            copyValueOverwrite(values, "BlockESP.bindMode", "ChestESP.bindMode");
        }
        copyValueOverwrite(values, "BlockESP.favorite", "ChestESP.favorite");

        values.put("BedESP.enabled", Boolean.toString(enabled && bedConfigured));
        copyValueOverwrite(values, "BlockESP.Bed Color", "BedESP.Bed Color");
        copyValueOverwrite(values, "BlockESP.Obsidian", "BedESP.Obsidian");
        copyValueOverwrite(values, "BlockESP.Obsidian Color", "BedESP.Obsidian Color");
        copyValueOverwrite(values, "BlockESP.Range", "BedESP.Range");
        copyValueOverwrite(values, "BlockESP.Fill", "BedESP.Fill");
        copyValueOverwrite(values, "BlockESP.Outline", "BedESP.Outline");
        copyValueOverwrite(values, "BlockESP.Through Walls", "BedESP.Through Walls");
        copyValueOverwrite(values, "BlockESP.Group", "BedESP.Group");
        if (bedConfigured) {
            copyValueOverwrite(values, "BlockESP.key", "BedESP.key");
            copyValueOverwrite(values, "BlockESP.bindMode", "BedESP.bindMode");
        }
        copyValueOverwrite(values, "BlockESP.favorite", "BedESP.favorite");

        values.keySet().removeIf(key -> key.startsWith("BlockESP."));
    }

    /**
     * Animations, ViewModel and NoHurtCam became Tweaks, and Tweaks is now split back into
     * Viewmodel and Camera. Configs can carry either layout, so both the three legacy
     * prefixes and the merged Tweaks section map onto the new modules. CameraView is gone;
     * its distance and offset keys have no replacement and are dropped.
     *
     * <p>The merged section is copied first so a config that somehow has both layouts keeps
     * its newest values. HurtCamera and NoHurtCam are replaced by Camera: an enabled one
     * turns Camera on with vanilla hurt shake and view clip off. Their old Strength and Speed
     * rows have no replacement and are dropped.</p>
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
        copyValue(values, "Tweaks.enabled", "Viewmodel.enabled");
        copyValue(values, "Tweaks.key", "Viewmodel.key");
        copyValue(values, "Tweaks.bindMode", "Viewmodel.bindMode");
        copyValue(values, "Tweaks.favorite", "Viewmodel.favorite");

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

        // NoHurtCam and HurtCamera are Camera now. A config that had either on keeps
        // vanilla hurt shake off; View Clip stays off so a camera that was only meant to
        // steady the shake does not start passing through walls.
        boolean legacyHurtCamera = "true".equalsIgnoreCase(values.get("HurtCamera.enabled"))
                || "true".equalsIgnoreCase(values.get("NoHurtCam.enabled"))
                || ("true".equalsIgnoreCase(values.get("Tweaks.enabled"))
                    && values.containsKey("Tweaks.Hurt Strength"));
        if (legacyHurtCamera) {
            values.putIfAbsent("Camera.enabled", "true");
            values.putIfAbsent("Camera.Hurt Shake", "false");
            values.putIfAbsent("Camera.View Clip", "false");
        }
        copyModuleState(values, "HurtCamera", "Camera");
        copyModuleState(values, "NoHurtCam", "Camera");

        String[] legacy = {"Animations", "CameraView", "HurtCamera", "NoHurtCam", "ViewModel",
                "Tweaks"};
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

    /** AutoClicker's Trigger mode is a toggle now; the old LeftClicker modes were Normal and Trigger. */
    private static void migrateAutoClickerTrigger(Map<String, String> values) {
        if (values.containsKey("LeftClicker.Trigger Mode")) return;
        String oldMode = values.get("LeftClicker.Mode");
        if (oldMode == null) return;
        String mode = oldMode.trim();
        values.put("LeftClicker.Trigger Mode",
                Boolean.toString("1".equals(mode) || "Trigger".equalsIgnoreCase(mode)));
    }

    /**
     * Hotkeys left the HUD and is the Hotkeys module now. A config that had the old Keybind
     * Viewer or Hotkeys entry selected keeps the list on. The other element choices have no
     * replacement, so the old whitelist key is dropped.
     */
    private static void migrateHotkeysModule(Map<String, String> values) {
        String elements = values.get("HUD.Elements");
        if (elements != null) {
            for (String name : elements.split(",")) {
                String entry = name.trim();
                if (entry.equals("Keybind Viewer") || entry.equals("Hotkeys")) {
                    values.putIfAbsent("Hotkeys.enabled", "true");
                    break;
                }
            }
            values.remove("HUD.Elements");
        }
        if ("true".equalsIgnoreCase(values.get("HUD.Keybind Viewer"))
                || "true".equalsIgnoreCase(values.get("Keybind Viewer.enabled"))) {
            values.putIfAbsent("Hotkeys.enabled", "true");
        }
        values.remove("HUD.Keybind Viewer");
        values.keySet().removeIf(key -> key.startsWith("Keybind Viewer."));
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
        moveKey(values, "Array List.Hide Render Modules", "Array List.Hide Visuals Modules");

        // The list is a HUD element now, so its corner is stored with the other elements and
        // the old pixel keys are dropped. The element starts on the same top-right corner.
        values.keySet().removeIf(key -> key.startsWith("Hud.moduleList."));
    }

    /**
     * Scaffold is Moon's ScaffoldWalk again. Its rows use different names and option lists
     * from the Brutality port, so carry the shared booleans and drop the Brutality-only rows
     * instead of leaving values that would collide with a later row of the same name.
     */
    private static void migrateScaffoldMoon(Map<String, String> values) {
        // Older migrations stored Tower as 1/0 before it became a boolean again.
        String tower = values.get("Scaffold.Tower");
        if ("1".equals(tower)) values.put("Scaffold.Tower", "true");
        else if ("0".equals(tower)) values.put("Scaffold.Tower", "false");

        // Scaffold has a Mode row again: Normal and Telly. The old list was Normal, Telly,
        // Expand, so keep a saved Telly and fold Expand and anything else into Normal.
        String mode = values.get("Scaffold.Mode");
        if (mode != null) {
            String trimmed = mode.trim();
            boolean telly = "1".equals(trimmed) || "Telly".equalsIgnoreCase(trimmed);
            values.put("Scaffold.Mode", telly ? "Telly" : "Normal");
        }

        String[] removed = {
                "Scaffold.Tower Center",
                "Scaffold.Tower Speed", "Scaffold.Telly Mode", "Scaffold.Rotation Mode",
                "Scaffold.Raycast Speed", "Scaffold.Smooth Rots", "Scaffold.Rotation Curve",
                "Scaffold.Max Rotation Speed", "Scaffold.Min Rotation Speed",
                "Scaffold.Pre Rotation Lead", "Scaffold.Snap Rotation",
                "Scaffold.No Place when Snapping", "Scaffold.No Hit Check",
                "Scaffold.Telly After Place No Hit Check", "Scaffold.Search Range",
                "Scaffold.Search Radius", "Scaffold.Custom Timer", "Scaffold.Tower Timer Speed",
                "Scaffold.Normal Timer Speed", "Scaffold.KeepY", "Scaffold.KeepY Only Speed",
                "Scaffold.Intelligent Picker", "Scaffold.No Sprint", "Scaffold.Edge Safe",
                "Scaffold.Down", "Scaffold.Jump Boost Only", "Scaffold.Blocks",
                "Scaffold.Tower Mode"
        };
        for (String key : removed) values.remove(key);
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
     * AntiKnockback's Tick mode is InverseDelay now, and its settings use the new name in
     * their keys. Carry a saved mode choice and the old Tick.* values over once.
     */
    private static void migrateAntiKnockbackInverseDelay(Map<String, String> values) {
        if ("Tick".equals(values.get("AntiKnockback.Mode"))) {
            values.put("AntiKnockback.Mode", AntiKnockback.MODE_INVERSE_DELAY);
        }
        String[] rows = {"Velocity", "Horizontal", "Vertical", "Chance", "OnlyGround",
                "OnlyMoving"};
        for (String row : rows) {
            moveKey(values, "AntiKnockback.Tick." + row,
                    "AntiKnockback.InverseDelay." + row);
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
     * AutoBlock now has only Moon's modes: Pre, Post, Watchdog, Fake, Spoof and Invalid. A
     * config may store an old name or its slot number, so map both before the mode setting
     * loads. Everything that has no Moon equivalent folds into Post, Moon's default.
     */
    private static void migrateAutoBlockModes(Map<String, String> values) {
        String raw = values.get("AutoBlock.Block Mode");
        if (raw == null) return;
        String[] oldModes = {"None", "Fake", "Vanilla", "NCP", "Lag", "Rewound", "Legit",
                "Blink", "Grim", "Intave", "Old Intave", "Pre", "Post"};
        String mode = raw;
        try {
            int index = Integer.parseInt(raw);
            if (index >= 0 && index < oldModes.length) mode = oldModes[index];
        } catch (NumberFormatException ignored) {
        }
        if ("Pre".equals(mode) || "Post".equals(mode) || "Fake".equals(mode)
                || "Spoof".equals(mode) || "Invalid".equals(mode)) {
            // Already a Moon mode.
        } else if (mode.contains("Watchdog")) {
            mode = "Watchdog";
        } else {
            mode = "Post";
        }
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

    /** Verus added prediction checks, so the old NoFall mode is OldVerus now. */
    private static void migrateNoFallModeNames(Map<String, String> values) {
        if ("Verus".equals(values.get("NoFall.Mode"))) {
            values.put("NoFall.Mode", NoFall.OLD_VERUS);
        }
    }

    /** Old Viewmodel animation names mapped to the mode they become. */
    private static final String[][] VIEWMODEL_OLD_NAMES = {
            {"Stab", Viewmodel.ANIMATION_HIT},
            {"Flip", Viewmodel.ANIMATION_SPIN},
            {"Spin", Viewmodel.ANIMATION_STANDARD},
            {"Impact", Viewmodel.ANIMATION_STANDARD},
            {"Eat", Viewmodel.ANIMATION_STANDARD}
    };

    /**
     * Old Viewmodel animation slots mapped to the mode they become. Configs written before
     * mode names holds the index. Slot 1 was the removed timer Spin, 2 was Stab, 3 to 9 were
     * the Moon modes, 10 was Flip, and 11 and 12 were Impact and Eat.
     */
    private static final String[] VIEWMODEL_OLD_SLOTS = {
            Viewmodel.ANIMATION_STANDARD, Viewmodel.ANIMATION_STANDARD, Viewmodel.ANIMATION_HIT,
            Viewmodel.ANIMATION_V18, Viewmodel.ANIMATION_V17, Viewmodel.ANIMATION_SLIDE,
            Viewmodel.ANIMATION_XIV, Viewmodel.ANIMATION_EXHIBITION,
            Viewmodel.ANIMATION_OLD_EXHIBITION, Viewmodel.ANIMATION_WINGY,
            Viewmodel.ANIMATION_SPIN, Viewmodel.ANIMATION_STANDARD,
            Viewmodel.ANIMATION_STANDARD
    };

    /**
     * Viewmodel removed its timer Spin, Impact and Eat animations, Stab is Hit now, and Flip took
     * the Spin name. Carry saved names and old numeric slots over so a config keeps its mode.
     */
    private static void migrateViewmodelAnimations(Map<String, String> values) {
        String raw = values.get("Viewmodel.Animations");
        if (raw == null) return;
        String mode = raw.trim();
        for (String[] row : VIEWMODEL_OLD_NAMES) {
            if (row[0].equals(mode)) {
                values.put("Viewmodel.Animations", row[1]);
                return;
            }
        }
        try {
            int index = Integer.parseInt(mode);
            values.put("Viewmodel.Animations",
                    index >= 0 && index < VIEWMODEL_OLD_SLOTS.length
                            ? VIEWMODEL_OLD_SLOTS[index] : Viewmodel.ANIMATION_STANDARD);
        } catch (NumberFormatException ignored) {
        }
    }

    public void load(ModuleManager modules, HudManager hud) {
        File source = file.exists() ? file
                : legacyFile.exists() ? legacyFile : olderLegacyFile;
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

        String accent = values.get("lolcheats.accent");
        // The default accent moved from the old blue to red; only carry configs that never
        // changed it. Saving with the new version stops a deliberate 1B395C from being reset.
        if (accent != null && configVersion < 2 && accent.equalsIgnoreCase("1B395C")) {
            accent = "FF5555";
            values.put("lolcheats.accent", accent);
        }
        // The shipped accent then moved from red to the reference menu's periwinkle. Follow it
        // only for configs still on the old default; a deliberately chosen colour is kept.
        if (accent != null && configVersion < 6 && accent.equalsIgnoreCase("FF5555")) {
            accent = "425AD2";
            values.put("lolcheats.accent", accent);
        }
        // And now to banana amber, the client's own gold. Same rule: only configs that never
        // changed the shipped default follow it, so a hand-picked colour stays put.
        if (accent != null && configVersion < 7 && accent.equalsIgnoreCase("425AD2")) {
            accent = "F0A612";
            values.put("lolcheats.accent", accent);
        }
        if (accent != null) {
            try {
                Theme.ACCENT = 0xFF000000 | (Integer.parseInt(accent, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
            }
        }
        String rainbow = values.get("lolcheats.rainbow");
        if (rainbow != null) {
            CommandManager.rainbow = rainbow.equalsIgnoreCase("true");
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
        // NameProtect is StreamerMode now. Keep its toggle, bind and settings.
        if (configVersion < 48) moveRenamedModule(values, "NameProtect", "StreamerMode");
        // The Interface module became GUI, then HUD. Both old prefixes still populate the
        // HUD settings; GUI wins if a config happens to contain both.
        migrateRenamedModule(values, "GUI", "HUD");
        migrateRenamedModule(values, "Interface", "HUD");
        migrateTweaksModules(values);
        migrateAnticheat(values);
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
        // BlockOverlay is BlockESP in old configs. Move it first so the split sees the merged
        // keys. The split then turns the old Containers, Beds and Obsidian toggles into the
        // enabled state of ChestESP and BedESP.
        moveRenamedModule(values, "BlockOverlay", "BlockESP");
        if (configVersion < 41) migrateBlockEspSplit(values);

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

        // Velocity is AntiKnockback again. Old AntiKnockback keys were moved to Velocity
        // before this version, so normalize both prefixes, apply the old Edit and scale
        // migrations once, then move everything back to AntiKnockback.
        moveRenamedModule(values, "AntiKnockback", "Velocity");
        if ("Edit".equals(values.get("Velocity.Mode"))) {
            values.put("Velocity.Mode", "Standard");
        }
        // AAC and Karhu were removed; keep a saved choice on a working mode. Old configs may
        // hold their names or the old option indexes (8 = AAC, 9 = Karhu).
        String velocityMode = values.get("Velocity.Mode");
        if ("AAC".equals(velocityMode) || "Karhu".equals(velocityMode)
                || "8".equals(velocityMode) || "9".equals(velocityMode)) {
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
        moveRenamedModule(values, "Velocity", "AntiKnockback");
        if (configVersion < 47) migrateAntiKnockbackInverseDelay(values);
        if (configVersion < 24) migrateRemovedSmoothingModes(values);
        if (configVersion < 23) migrateAutoClickerTrigger(values);
        migrateHotkeysModule(values);
        migrateArrayList(values);
        // PlayerFreeze is retired; its saved keys have no module any more.
        values.keySet().removeIf(key -> key.startsWith("PlayerFreeze."));
        if (configVersion < 18) migrateRemovedModeEntries(values);
        if (configVersion < 35) migrateNoFallModeNames(values);
        // The module is Scaffold again. Move everything written under Bridge, including the
        // block-counter HUD position, so a config keeps working.
        if (configVersion < 21) {
            moveRenamedModule(values, "Bridge", "Scaffold");
            moveRenamedModule(values, "Hud.bridgeBlocks", "Hud.scaffoldBlocks");
        }
        // The Moon Scaffold is back. Keep the rows both modules share and drop the rest.
        if (configVersion < 40) migrateScaffoldMoon(values);
        // Flight's Rewound moved from Rise's 0.8..2.0 speed and timer duration to
        // LiquidBounce's 3.5..5.5 speed and Boost Ticks. A saved 1.2 would sit below the new
        // slider and fly far slower than the port, so start those configs at the new default.
        if (configVersion < 39) {
            String oldRewoundSpeed = values.get("Flight.Speed");
            if (oldRewoundSpeed != null) {
                try {
                    if (Double.parseDouble(oldRewoundSpeed) < 3.5D) {
                        values.put("Flight.Speed", "4.2");
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            values.put("Flight.Boost Timer", "2.0");
        }
        // KillAura and LeftClicker use a CPS range instead of a single number; RightClicker's
        // CPS control is now the same two-handle slider. A single CPS becomes a range whose
        // ends meet, which preserves its old fixed value.
        migrateSingleToRange(values, "KillAura.CPS");
        migrateSingleToRange(values, "LeftClicker.CPS");
        migrateSingleToRange(values, "RightClicker.CPS");
        // Breaker, Sprint and LeftClicker are Nuker, AutoSprint and AutoClicker now.
        moveRenamedModule(values, "Breaker", "Nuker");
        moveRenamedModule(values, "Sprint", "AutoSprint");
        moveRenamedModule(values, "LeftClicker", "AutoClicker");
        // Ambience is TimeChanger now. Its sky rows have no replacement and are dropped.
        moveRenamedModule(values, "Ambience", "TimeChanger");
        // ESP is PlayerESP now.
        moveRenamedModule(values, "ESP", "PlayerESP");
        migratePlayerChams(values);
        migrateChestStealerMoveMode(values);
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

        // NoFall's ground spoof must start below the 1.8.9 three-block damage line, so its
        // Fall Distance slider now ends at 2.0 blocks. Keep old saved values in that range.
        String noFallFallDistance = values.get("NoFall.FallDistance");
        if (noFallFallDistance != null) {
            try {
                if (Double.parseDouble(noFallFallDistance) > 2.0D) {
                    values.put("NoFall.FallDistance", "2.0");
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (configVersion < 34) migrateAutoBlockModes(values);
        if (configVersion < 30) migrateTargets(values);
        // KillAura is Aura now. Move every key after the migrations above, so an old config
        // keeps its rotations, CPS and target rows on the renamed module.
        moveRenamedModule(values, "KillAura", "Aura");
        // The settings that named the module changed with it. Keep a saved value.
        copyValue(values, "Criticals.OnlyKillAuraTarget", "Criticals.OnlyAuraTarget");
        copyValue(values, "AutoTool.Only when KillAura Target", "AutoTool.Only when Aura Target");
        copyValue(values, "AutoBlock.Only when KillAura Target", "AutoBlock.Only when Aura Target");
        copyValue(values, "TickBase.Only With KillAura", "TickBase.Only With Aura");
        // Shared filters are ready before any module's onEnable runs.
        loadTargets(values);

        if (configVersion < 46) migrateViewmodelAnimations(values);

        // The Panel style is gone. Configs saved on it open the ClickGUI columns instead;
        // the old numeric slot 1 meant Panel before mode names were stored.
        String guiStyle = values.get("HUD.GUI Style");
        if ("Panel".equals(guiStyle) || (configVersion < 45 && "1".equals(guiStyle))) {
            values.put("HUD.GUI Style", HUD.GUI_STYLE_CLICKGUI);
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
            if (key != null && module.canBind()) {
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

        // The accent lives on HUD again. Older configs may only have the brand accent key, and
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