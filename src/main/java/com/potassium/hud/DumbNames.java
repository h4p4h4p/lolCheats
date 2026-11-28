package com.potassium.hud;

import java.util.HashMap;
import java.util.Map;

/**
 * The names the module list shows when the HUD's DumbNames toggle is on.
 *
 * <p>Only the display changes: hidden-module entries, keybinds, the GUI and the config all keep
 * using the real module names, so turning the toggle off restores the list without touching any
 * saved settings. A module without an entry here falls back to its real name.</p>
 */
public final class DumbNames {

    private static final Map<String, String> NAMES = new HashMap<>();

    static {
        NAMES.put("AimAssist", "Politely Aimbot");
        NAMES.put("Ambiance", "Weather Channel");
        NAMES.put("AntiAFK", "Not a Robot");
        NAMES.put("AntiBot", "NPC Bully");
        NAMES.put("AntiKnockback", "Immovable Object");
        NAMES.put("AntiVoid", "Gravity Denier");
        NAMES.put("AutoArmor", "Dress-Up Game");
        NAMES.put("AutoReconnect", "Boomerang");
        NAMES.put("AutoSprint", "Leg Day Skipper");
        NAMES.put("Backtrack", "Lag Switch");
        NAMES.put("Blink", "Now You See Me");
        NAMES.put("CameraView", "Photographer");
        NAMES.put("ChestStealer", "Loot Goblin");
        NAMES.put("ClientSpoofer", "Fake ID");
        NAMES.put("Configs", "Save Slots");
        NAMES.put("Criticals", "Jumping Jacks");
        NAMES.put("Disabler", "Jailbreak");
        NAMES.put("ESP", "X-Ray Specs");
        NAMES.put("FakeLag", "Potato WiFi");
        NAMES.put("FastBreak", "Sugar Rush");
        NAMES.put("FastPlace", "Block Printer");
        NAMES.put("FlagDetector", "Tattletale");
        NAMES.put("Flight", "Bird Simulator");
        NAMES.put("FreeLook", "Owl Neck");
        NAMES.put("Freecam", "Ghost Cam");
        NAMES.put("Fullbright", "Sun in a Bottle");
        NAMES.put("HUD", "Clutter");
        NAMES.put("HackerDetector", "HOA President");
        NAMES.put("HitSelect", "Click Connoisseur");
        NAMES.put("InvMove", "Inventory Runner");
        NAMES.put("KillAura", "Hug Dispenser");
        NAMES.put("LeftClicker", "Click Spammer");
        NAMES.put("MoreKB", "Yeet Stick");
        NAMES.put("Motion Blur", "Drunk Goggles");
        NAMES.put("No Click Delay", "Instant Gratification");
        NAMES.put("NoFOV", "Blind Spot");
        NAMES.put("NoFall", "Feather Feet");
        NAMES.put("NoRotate", "Neck Stiffener");
        NAMES.put("NoSlowdown", "Buttered Feet");
        NAMES.put("Notepad", "Doodle Pad");
        NAMES.put("Reach", "Stretchy Arms");
        NAMES.put("Regen", "Health Goblin");
        NAMES.put("RightClicker", "Right Click Enjoyer");
        NAMES.put("Rotations", "Neck Cracker");
        NAMES.put("Scaffold", "Bridge Goblin");
        NAMES.put("Scoreboard", "Number Board");
        NAMES.put("Speed", "Zoomies");
        NAMES.put("Step", "Stair Master");
        NAMES.put("StorageESP", "Chest Sniffer");
        NAMES.put("TargetHUD", "Stalker Cam");
        NAMES.put("TargetStrafe", "Orbit Dance");
        NAMES.put("Timer", "Microwave Clock");
        NAMES.put("Tracers", "Laser Pointers");
        NAMES.put("ViewModel", "Hand Makeover");
    }

    private DumbNames() {
    }

    public static String of(String moduleName) {
        String dumb = NAMES.get(moduleName);
        return dumb == null ? moduleName : dumb;
    }
}
