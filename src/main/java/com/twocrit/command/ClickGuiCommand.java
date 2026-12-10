package com.twocrit.command;

import com.twocrit.TwoCrit;
import com.twocrit.gui.ClickGUI;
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
            if (mc.currentScreen instanceof ClickGUI) return;
            if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.clickGui == null) return;
            mc.displayGuiScreen(TwoCrit.INSTANCE.clickGui);
        });
    }
}