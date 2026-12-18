package com.twocrit.command;

import com.twocrit.TwoCrit;
import com.twocrit.module.Module;
import com.twocrit.util.BindKeys;

import java.util.Locale;

public class BindCommand extends ChatCommand {

    public BindCommand() {
        super("bind", "key");
    }

    @Override
    public String getUsage() {
        return "%bind add <module> <key|MB3|MB4|MB5> <toggle|hold> | %bind del <module>";
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            showUsage();
            return;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("add")) {
            if (args.length != 4) {
                showUsage();
                return;
            }
            Module module = findModule(args[1]);
            if (module == null) return;
            if (!module.canBind()) {
                CommandManager.sendMessage("\u00a7c" + module.getName()
                        + " cannot be bound.");
                return;
            }

            String mode = args[3].toLowerCase(Locale.ROOT);
            if (!mode.equals("toggle") && !mode.equals("hold")) {
                showUsage();
                return;
            }
            int key = BindKeys.parse(args[2]);
            if (!BindKeys.isBound(key)) {
                CommandManager.sendMessage("\u00a7cInvalid key: " + args[2]
                        + " (keyboard key, MB3, MB4 or MB5)");
                return;
            }

            module.setKey(key);
            module.setHoldBind(mode.equals("hold"));
            CommandManager.sendMessage("\u00a7a" + module.getName() + "\u00a77 bound to \u00a7a["
                    + BindKeys.name(key) + "]\u00a77 (" + mode + ")");
            TwoCrit.scheduleSave();
            return;
        }

        if (action.equals("del")) {
            if (args.length != 2) {
                showUsage();
                return;
            }
            Module module = findModule(args[1]);
            if (module == null) return;

            module.setKey(-1);
            module.setHoldBind(false);
            CommandManager.sendMessage("\u00a7a" + module.getName() + "\u00a77 unbound");
            TwoCrit.scheduleSave();
            return;
        }

        showUsage();
    }

    private void showUsage() {
        CommandManager.sendMessage("\u00a7cUsage: " + getUsage());
    }

    private Module findModule(String name) {
        if (TwoCrit.INSTANCE == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule(name);
        if (module == null) {
            CommandManager.sendMessage("\u00a7cModule '\u00a7f" + name + "\u00a7c' not found. Type \u00a7f%help");
        }
        return module;
    }
}
