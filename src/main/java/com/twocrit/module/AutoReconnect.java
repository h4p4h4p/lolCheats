package com.twocrit.module;

import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDisconnected;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.FMLClientHandler;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Rejoins the last server after the disconnect screen appears.
 *
 * <p>The server is remembered while the connection is live, because {@code currentServerData}
 * is not reliable once the world has been torn down. The countdown starts on the first tick
 * that shows {@code GuiDisconnected}, and only one attempt is made per disconnect: a failed
 * reconnect brings the same screen back, and retrying it would spin forever. Joining any world
 * re-arms the module.</p>
 */
public class AutoReconnect extends Module {

    private final SliderSetting delaySetting = new SliderSetting("Delay (s)", "Delay", 5, 1, 60, 1);

    private final Minecraft mc = Minecraft.getMinecraft();
    private ServerData lastServer;
    private int ticksLeft = -1;
    private boolean attempted;

    public AutoReconnect() {
        super("AutoReconnect", Category.PLAYER);
        settings.add(delaySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) {
            resetCountdown();
            return;
        }

        // Only a live world knows which server this was; capture it while it lasts.
        if (mc.thePlayer != null && mc.theWorld != null) {
            ServerData current = mc.getCurrentServerData();
            if (current != null) lastServer = current;
            resetCountdown();
            return;
        }

        if (lastServer == null || attempted) return;
        if (!(mc.currentScreen instanceof GuiDisconnected)) {
            ticksLeft = -1;
            return;
        }

        if (ticksLeft < 0) {
            ticksLeft = Math.max(1, (int) Math.round(delaySetting.getValue() * 20.0D));
        }
        if (--ticksLeft > 0) return;

        attempted = true;
        FMLClientHandler.instance().connectToServer(new GuiMultiplayer(new GuiMainMenu()), lastServer);
    }

    private void resetCountdown() {
        ticksLeft = -1;
        attempted = false;
    }

    @Override
    public void onEnable() {
        resetCountdown();
    }

    @Override
    public void onDisable() {
        resetCountdown();
    }
}
