package com.twocrit.command;

import com.twocrit.TwoCrit;
import net.minecraft.client.Minecraft;

public class ClickGuiCommand extends ChatCommand {

    public ClickGuiCommand() {
        super("clickgui", "gui", "config");
    }

    @Override
    public String getUsage() {
        return "%clickgui";
    }

    @Override
    public void execute(String[] args) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (TwoCrit.isClickGuiScreen(mc.currentScreen)) return;
            if (TwoCrit.INSTANCE == null) return;
            TwoCrit.INSTANCE.openClickGui();
        });
    }
}
