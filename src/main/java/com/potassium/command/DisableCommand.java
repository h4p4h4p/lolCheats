package com.potassium.command;

import com.potassium.Potassium;

/** %disable turns every module off in one go, the chat-side twin of the HUD button. */
public class DisableCommand extends ChatCommand {

    public DisableCommand() {
        super("disable", "off", "panic");
    }

    @Override
    public String getUsage() {
        return "%disable";
    }

    @Override
    public void execute(String[] args) {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return;
        int disabled = Potassium.INSTANCE.moduleManager.disableAll();
        CommandManager.sendMessage(disabled == 0
                ? "\u00a77No modules were enabled."
                : "\u00a7aDisabled \u00a7f" + disabled + "\u00a7a modules.");
    }
}
