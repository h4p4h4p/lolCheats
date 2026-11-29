package com.potassium.util;

import io.netty.channel.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.network.NetworkManager;

/**
 * Marks the short window in which injected teleport movement must not be held back.
 *
 * <p>Blink, FakeLag and the Blink block queue all buffer outgoing C03 packets, so a teleport
 * burst sent while any of them is on would reach the server after the attack packet: the hit
 * would be evaluated at the old position and miss, and the legs would land later, yanking the
 * server-side player to the target after the fact.</p>
 *
 * <p>{@link #begin()} is called on the client thread before the burst. {@link #end()} queues
 * the clear on the channel's event loop after every packet written during the burst, so those
 * writes pass the holders in order while the vanilla movement packet sent later in the same
 * tick is held normally. The deadline is a fallback for a connection that closes mid-burst.
 * </p>
 */
public final class MovementBurst {

    private static final long FALLBACK_MILLIS = 1000L;

    private static volatile boolean active;
    private static volatile long deadline;
    private static volatile int generation;

    private MovementBurst() {
    }

    public static void begin() {
        generation++;
        deadline = System.currentTimeMillis() + FALLBACK_MILLIS;
        active = true;
    }

    /** Read by the outbound handlers on the channel's event loop. */
    public static boolean isActive() {
        return active && System.currentTimeMillis() <= deadline;
    }

    public static void end() {
        final int current = generation;
        Channel channel = channel();
        if (channel == null || !channel.isActive()) {
            active = false;
            return;
        }
        try {
            channel.eventLoop().execute(() -> {
                if (generation == current) active = false;
            });
        } catch (Exception ignored) {
            active = false;
        }
    }

    private static Channel channel() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getNetHandler() == null) return null;
        NetworkManager manager = mc.getNetHandler().getNetworkManager();
        return manager == null ? null : manager.channel();
    }
}
