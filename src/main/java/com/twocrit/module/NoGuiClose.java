package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.network.play.server.S2EPacketCloseWindow;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * NoGuiClose: drops the server's close-window packet so the open screen survives it.
 *
 * <p>Rise 5.99's module, receive side only. The vanilla handler for
 * {@code S2EPacketCloseWindow} clears the carried stack and closes whatever screen is up,
 * chat included, so a server that forces a close while the player is typing eats the
 * message. With Chat Only on, the packet is dropped only while a {@link GuiChat} is open;
 * with it off every close is dropped, which also keeps containers open after the server has
 * closed them on its side.</p>
 *
 * <p>Nothing is sent in reply either way: vanilla never echoes a close packet for this one,
 * so the only divergence the module creates is the client-side screen. With Chat Only off,
 * clicks afterwards reference a window id the server has already discarded.</p>
 */
public class NoGuiClose extends Module {

    private final BooleanSetting chatOnlySetting = new BooleanSetting("Chat Only", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    /** Snapshot for the packet thread; the screen itself belongs to the client thread. */
    private volatile boolean chatOpen;

    public NoGuiClose() {
        super("NoGuiClose", Category.EXPLOITS);
        settings.add(chatOnlySetting);
        PacketBus.subscribe("NoGuiClose", PacketBus.Direction.INBOUND, 0, this::onPacket);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Runs on the channel's event loop, so the screen is read from the tick snapshot rather
     * than from {@code mc.currentScreen}.
     */
    private void onPacket(PacketBus.Event event) {
        if (!isEnabled()) return;
        if (!(event.packet() instanceof S2EPacketCloseWindow)) return;
        if (chatOnlySetting.getValue() && !chatOpen) return;
        event.cancel();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        chatOpen = mc.currentScreen instanceof GuiChat;
    }

    @Override
    public void onEnable() {
        chatOpen = mc.currentScreen instanceof GuiChat;
    }

    @Override
    public void onDisable() {
        chatOpen = false;
    }
}
