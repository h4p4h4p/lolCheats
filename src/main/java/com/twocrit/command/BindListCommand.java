package com.twocrit.command;

import com.twocrit.TwoCrit;
import com.twocrit.module.Module;
import com.twocrit.util.BindKeys;

import java.util.List;

public class BindListCommand extends ChatCommand {

    public BindListCommand() {
        super("bindlist", "binds", "keylist");
    }

    @Override
    public String getUsage() {
        return "%bindlist";
    }

    @Override
    public void execute(String[] args) {
        if (TwoCrit.INSTANCE == null) return;
        List<Module> modules = TwoCrit.INSTANCE.moduleManager.getModules();
        boolean any = false;
        for (Module module : modules) {
            if (!module.canBind() || !BindKeys.isBound(module.getKey())) continue;
            any = true;
            CommandManager.sendMessage("\u00a7e" + module.getName() + "\u00a77 - \u00a7a["
                    + BindKeys.name(module.getKey()) + "]\u00a77 ("
                    + (module.isHoldBind() ? "hold" : "toggle") + ")");
        }
        if (!any) CommandManager.sendMessage("\u00a77No modules are bound to a key.");
    }
}