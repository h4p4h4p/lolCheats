package com.potassium.gui;

import java.util.HashMap;
import java.util.Map;

/** One-line module blurbs for the ClickGUI's row tooltips. */
public final class ModuleDescriptions {

    private static final Map<String, String> DESCRIPTIONS = new HashMap<>();

    static {
        DESCRIPTIONS.put("AimAssist", "Smooths the camera toward the closest enemy in your FOV.");
        DESCRIPTIONS.put("Ambiance", "Sets a client-side time of day without touching the server.");
        DESCRIPTIONS.put("AntiAFK", "Moves and looks around periodically so the server keeps you active.");
        DESCRIPTIONS.put("AntiBot", "Ignores tab-list and fake entities that combat modules should not target.");
        DESCRIPTIONS.put("AntiKnockback", "Reduces or times knockback, with a jump-reset mode.");
        DESCRIPTIONS.put("AntiVoid", "Pushes you out of a void fall by flagging or blink-buffering movement.");
        DESCRIPTIONS.put("AutoArmor", "Equips better armor from the inventory automatically.");
        DESCRIPTIONS.put("AutoReconnect", "Reconnects to the last server after a disconnect.");
        DESCRIPTIONS.put("AutoSprint", "Keeps you sprinting, with Legit and NoStop modes.");
        DESCRIPTIONS.put("Backtrack", "Holds incoming movement so hits land on the server-side position.");
        DESCRIPTIONS.put("Blink", "Buffers inbound or outbound packets and releases them on a pulse.");
        DESCRIPTIONS.put("CameraView", "Third-person distance and X/Y/Z camera offsets.");
        DESCRIPTIONS.put("ChestStealer", "Empties nearby chests into your inventory with a delay.");
        DESCRIPTIONS.put("ClientSpoofer", "Changes the client brand sent to the server.");
        DESCRIPTIONS.put("Criticals", "Forces critical hits with Jump, Packet or Air.");
        DESCRIPTIONS.put("Disabler", "Server-specific packet tricks that weaken movement checks.");
        DESCRIPTIONS.put("ESP", "Draws boxes or 2D frames around players through walls.");
        DESCRIPTIONS.put("FakeLag", "Holds outgoing packets for a fixed delay.");
        DESCRIPTIONS.put("FastBreak", "Breaks blocks at a lower damage threshold or on a tick schedule.");
        DESCRIPTIONS.put("FastPlace", "Removes the right-click place delay.");
        DESCRIPTIONS.put("FlagDetector", "Counts setbacks, rotation corrections and combat flags.");
        DESCRIPTIONS.put("Flight", "Vanilla, packet and Rewound flight modes.");
        DESCRIPTIONS.put("Freecam", "Detaches the camera from the player for scouting.");
        DESCRIPTIONS.put("FreeLook", "Looks around without changing the player's aim.");
        DESCRIPTIONS.put("Fullbright", "Lights up caves with gamma or block light.");
        DESCRIPTIONS.put("HackerDetector", "Warns when another player moves or rotates suspiciously.");
        DESCRIPTIONS.put("HitSelect", "Times clicks to burst or crit instead of spamming.");
        DESCRIPTIONS.put("HUD", "Watermark, module list, HUD elements, background and accent colour.");
        DESCRIPTIONS.put("InvMove", "Keeps you moving while an inventory screen is open.");
        DESCRIPTIONS.put("KillAura", "Attacks targets in range with silent or camera aim and auto-block.");
        DESCRIPTIONS.put("LeftClicker", "Automated left clicks, with a Trigger mode.");
        DESCRIPTIONS.put("MoreKB", "Adds knockback through sprint resets and extra packets.");
        DESCRIPTIONS.put("Motion Blur", "Screen-space motion blur with three renderer styles.");
        DESCRIPTIONS.put("No Click Delay", "Removes vanilla's ten-tick attack click cooldown.");
        DESCRIPTIONS.put("NoFall", "Prevents fall damage with a packet or spoofed ground.");
        DESCRIPTIONS.put("NoFOV", "Stops FOV changes from sprinting, effects or bows.");
        DESCRIPTIONS.put("NoRotate", "Ignores server rotation packets, optionally on spawn.");
        DESCRIPTIONS.put("NoSlowdown", "Keeps full speed while using items, webs and soul sand.");
        DESCRIPTIONS.put("Reach", "Extends entity attack range.");
        DESCRIPTIONS.put("Regen", "Floods movement packets so packet-based regeneration heals faster.");
        DESCRIPTIONS.put("RightClicker", "Automated right clicks for placing and using items.");
        DESCRIPTIONS.put("Rotations", "Shows the silent aim the server was actually sent.");
        DESCRIPTIONS.put("Scaffold", "Places blocks under your feet while bridging, with prediction and tower.");
        DESCRIPTIONS.put("Scoreboard", "Client-drawn sidebar with text replacement and optional numbers.");
        DESCRIPTIONS.put("Speed", "Normal, LegitHop, NCP and 45-Speed movement.");
        DESCRIPTIONS.put("Step", "Steps up blocks instantly with Vanilla or NCP timing.");
        DESCRIPTIONS.put("StorageESP", "Highlights chests and other storage through walls.");
        DESCRIPTIONS.put("TargetStrafe", "Orbits the KillAura target at a set radius.");
        DESCRIPTIONS.put("Timer", "Changes client game speed.");
        DESCRIPTIONS.put("TPAura", "Teleports to targets in range to attack them.");
        DESCRIPTIONS.put("Tracers", "Lines from the screen to nearby players.");
        DESCRIPTIONS.put("ViewModel", "Changes the size and position of the held item.");
        DESCRIPTIONS.put("Configs", "Saves and loads local configurations.");
    }

    private ModuleDescriptions() {
    }

    public static String describe(String moduleName) {
        return DESCRIPTIONS.get(moduleName);
    }
}
