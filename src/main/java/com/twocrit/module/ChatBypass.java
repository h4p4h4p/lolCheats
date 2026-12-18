package com.twocrit.module;

import com.twocrit.util.PacketBus;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C01PacketChatMessage;

/**
 * Radium's Chat Bypass: puts an invisible character after every character of a chat message
 * so servers do not match filtered words. Commands that start with a slash are left alone.
 *
 * <p>The outbound listener runs on the network thread, so it only reads a volatile flag and
 * the packet; it never touches client state.</p>
 */
public class ChatBypass extends Module {

    private static final String SOURCE = "ChatBypass";
    private static final char INVIS_CHAR = '\u2764';

    /** Volatile so the network thread sees the toggle without a race. */
    private volatile boolean active;

    public ChatBypass() {
        super("ChatBypass", Category.PLAYER);
    }

    @Override
    public void onEnable() {
        active = true;
        PacketBus.subscribe(SOURCE, PacketBus.Direction.OUTBOUND, 0, this::onPacket);
    }

    @Override
    public void onDisable() {
        active = false;
        PacketBus.unsubscribe(SOURCE);
    }

    private void onPacket(PacketBus.Event event) {
        if (!active) return;
        Packet packet = event.packet();
        if (!(packet instanceof C01PacketChatMessage)) return;
        String message = ((C01PacketChatMessage) packet).getMessage();
        if (message == null || message.isEmpty() || message.startsWith("/")) return;

        StringBuilder bypassed = new StringBuilder(message.length() * 2);
        for (int i = 0; i < message.length(); i++) {
            bypassed.append(message.charAt(i)).append(INVIS_CHAR);
        }
        event.replace(new C01PacketChatMessage(bypassed.toString()));
    }
}
