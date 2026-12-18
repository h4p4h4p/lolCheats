package com.twocrit.module;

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
        modules.add(new TickBase());
        modules.add(new AntiPacketKick());
        modules.add(new NoGuiClose());
        modules.add(new Anticheat());
        modules.add(new AutoSprint());
        modules.add(new MoveFix());
        modules.add(new InstantStop());
        modules.add(new SafeWalk());
        modules.add(new FastLadder());
        modules.add(new Parkour());
        modules.add(new HeadHitter());
        modules.add(new NoPush());
        modules.add(new InvMove());
        modules.add(new MoreKB());
        modules.add(new NoSlowdown());
        modules.add(new LegitScaffold());
        modules.add(new Scaffold());
        modules.add(new FastBreak());
        modules.add(new Blink());
        modules.add(new FakeLag());
        modules.add(new LagRange());
        modules.add(new AimAssist());
        modules.add(new HitSelect());
        modules.add(new Aura());
        modules.add(new TargetStrafe());
        modules.add(new AutoTool());
        modules.add(new KeepSprint());
        modules.add(new AutoBlock());
        modules.add(new Builder());
        modules.add(new KillMessage());
        modules.add(new AutoClicker());
        modules.add(new AntiBot());
        modules.add(new Criticals());
        modules.add(new Reach());
        modules.add(new RightClicker());
        modules.add(new FastPlace());
        modules.add(new ChestStealer());
        modules.add(new InvManager());
        modules.add(new InventoryClicker());
        modules.add(new AutoArmor());
        modules.add(new AutoGapple());
        modules.add(new Macros());
        modules.add(new ChatBypass());
        modules.add(new DropProtect());
        modules.add(new DelayRemovers());
        modules.add(new FastUse());
        modules.add(new AntiKnockback());
        modules.add(new Backtrack());
        modules.add(new AntiSpleef());
        modules.add(new AntiFireball());
        modules.add(new PlayerESP());
        modules.add(new PlayerChams());
        modules.add(new NoRender());
        modules.add(new MotionBlur());
        modules.add(new Trajectories());
        modules.add(new Nametags());
        modules.add(new StreamerMode());
        modules.add(new PacketGraph());
        modules.add(new LossGhost());
        modules.add(new TargetInfo());
        modules.add(new TimeChanger());
        modules.add(new WorldTint());
        modules.add(new ItemPhysics());
        modules.add(new ChestESP());
        modules.add(new BedESP());
        modules.add(new ItemESP());
        modules.add(new Nuker());
        modules.add(new Scoreboard());
        modules.add(new Fullbright());
        modules.add(new BrightPlayers());
        modules.add(new Camera());
        modules.add(new Viewmodel());
        modules.add(new FreeLook());
        modules.add(new Freecam());
        modules.add(new Rotations());
        modules.add(new HUD());
        modules.add(new ArrayListModule());
        modules.add(new Hotkeys());
        modules.add(new ClientSpoofer());
        modules.add(new Flight());
        modules.add(new AntiVoid());
        modules.add(new NoFall());
        modules.add(new Step());
        modules.add(new LongJump());
        modules.add(new Phase());
        modules.add(new NoRotate());
        modules.add(new AutoReconnect());
        modules.add(new AutoRespawn());
        modules.add(new AutoDisable());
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

    /** Turns every enabled module off and returns how many it switched, used by %disable. */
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