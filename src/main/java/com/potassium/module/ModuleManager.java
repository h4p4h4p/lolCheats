package com.potassium.module;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ModuleManager {

    private final List<Module> modules = new ArrayList<>();
    /** Lower-cased name to module, so lookups from per-frame HUD and GUI code stay O(1). */
    private final Map<String, Module> byName = new HashMap<>();

    public ModuleManager() {
        modules.add(new Speed());
        modules.add(new Timer());
        modules.add(new Disabler());
        modules.add(new FlagDetector());
        modules.add(new HackerDetector());
        modules.add(new AutoSprint());
        modules.add(new InvMove());
        modules.add(new MoreKB());
        modules.add(new NoSlowdown());
        modules.add(new Scaffold());
        modules.add(new FastBreak());
        modules.add(new Blink());
        modules.add(new FakeLag());
        modules.add(new AimAssist());
        modules.add(new HitSelect());
        modules.add(new KillAura());
        modules.add(new TargetStrafe());
        modules.add(new LeftClicker());
        modules.add(new AntiBot());
        modules.add(new Criticals());
        modules.add(new NoClickDelay());
        modules.add(new Reach());
        modules.add(new RightClicker());
        modules.add(new FastPlace());
        modules.add(new ChestStealer());
        modules.add(new AutoArmor());
        modules.add(new AntiKnockback());
        modules.add(new Backtrack());
        modules.add(new Esp());
        modules.add(new Tracers());
        modules.add(new TargetHud());
        modules.add(new StorageESP());
        modules.add(new Scoreboard());
        modules.add(new Fullbright());
        modules.add(new Ambiance());
        modules.add(new CameraView());
        modules.add(new NoFOV());
        modules.add(new FreeLook());
        modules.add(new Freecam());
        modules.add(new ViewModel());
        modules.add(new Rotations());
        modules.add(new HUD());
        modules.add(new Notepad());
        modules.add(new MotionBlur());
        modules.add(new ClientSpoofer());
        modules.add(new Flight());
        modules.add(new AntiVoid());
        modules.add(new NoFall());
        modules.add(new Step());
        modules.add(new Regen());
        modules.add(new NoRotate());
        modules.add(new AutoReconnect());
        modules.add(new AntiAFK());
        modules.add(new LocalConfigs());
        for (Module module : modules) {
            byName.put(module.getName().toLowerCase(Locale.ROOT), module);
        }
    }

    public List<Module> getModules() {
        return modules;
    }

    public List<Module> getModulesInCategory(Category category) {
        List<Module> result = new ArrayList<>();
        for (Module module : modules) {
            if (module.getCategory() == category) result.add(module);
        }
        return result;
    }

    public Module getModule(String name) {
        if (name == null) return null;
        return byName.get(name.toLowerCase(Locale.ROOT));
    }

    public List<Module> getEnabledModules() {
        List<Module> result = new ArrayList<>();
        for (Module module : modules) {
            if (module.isEnabled()) result.add(module);
        }
        return result;
    }

    /**
     * Turns every enabled module off and returns how many it switched. The HUD's Disable All
     * button and %disable both go through here, so the two paths cannot drift apart.
     */
    public int disableAll() {
        int disabled = 0;
        // Iterate over a copy: switching a module off can rewrite the config around us.
        for (Module module : new ArrayList<>(modules)) {
            if (!module.isEnabled()) continue;
            module.setEnabled(false);
            disabled++;
        }
        return disabled;
    }
}