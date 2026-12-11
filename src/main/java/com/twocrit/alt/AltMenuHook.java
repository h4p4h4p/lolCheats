package com.twocrit.alt;

import com.twocrit.gui.AltManagerScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** Adds the Alt Manager button to the vanilla title screen. */
public final class AltMenuHook {

    private static final int BUTTON_ID = 7341;

    private final Minecraft mc = Minecraft.getMinecraft();

    public AltMenuHook() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onInitGui(GuiScreenEvent.InitGuiEvent.Post event) {
        if (!(event.gui instanceof GuiMainMenu)) return;
        int x = event.gui.width / 2 - 100;
        int y = event.gui.height / 4 + 168;
        // A short window has no room under the vanilla buttons. Use the top-right corner there
        // instead of clamping into the Options/Quit row.
        if (y + 20 > event.gui.height - 40) {
            x = event.gui.width - 105;
            y = 5;
        }
        event.buttonList.add(new GuiButton(BUTTON_ID, x, y, 200, 20, "Alt Manager"));
    }

    @SubscribeEvent
    public void onAction(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if (!(event.gui instanceof GuiMainMenu)) return;
        if (event.button.id != BUTTON_ID) return;
        event.setCanceled(true);
        mc.displayGuiScreen(new AltManagerScreen(event.gui));
    }
}
