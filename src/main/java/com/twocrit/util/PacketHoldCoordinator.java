package com.twocrit.util;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.client.Minecraft;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * One place that decides which module, if any, may hold a packet back.
 *
 * <p>Blink, FakeLag, Backtrack and AntiVoid used to each install a handler in front of
 * {@code packet_handler}. When two of them were on, a packet held by the first could be held
 * again by the second when it was released, queues could overtake each other, and the same
 * direction could be buffered in two places with no ordering between them.</p>
 *
 * <p>This owns the only hold handler. Modules register a {@link Holder}; every packet is shown
 * to every holder through {@link Holder#observe} and then offered to at most one owner for its
 * direction. Ownership lasts as long as the owner says it wants that direction, so a release
 * can never run into another holder's queue. A packet a holder does not want passes straight
 * through instead of being offered to a lower-priority holder, which keeps a single ordered
 * queue per direction.</p>
 *
 * <p>Releases are written from the coordinator's context, so they skip this handler and cannot
 * be re-held. {@link MovementBurst} windows bypass holding entirely, which is what lets a
 * teleport burst reach the server in order.</p>
 */
public final class PacketHoldCoordinator {

    public enum Direction {
        INBOUND,
        OUTBOUND
    }

    /** A module that can hold packets. All callbacks run on the channel's event loop. */
    public interface Holder {

        /** True while this holder wants to own its direction. */
        boolean holds(Direction direction);

        /**
         * Called only for the owner of the direction. Return true after storing the packet to
         * keep it out of the pipeline; return false to let it through.
         */
        boolean hold(Direction direction, Packet packet);

        /** Sees every packet, including while another holder owns the direction. */
        default void observe(Direction direction, Packet packet) {
        }

        /** Releases everything queued, in order. */
        void flush();

        /** Drops everything queued without sending it. */
        default void discard() {
            flush();
        }

        /** Called when the connection changes; nothing may survive onto the new channel. */
        default void reset() {
            discard();
        }
    }

    private static final String HANDLER_NAME = "lolcheats_hold";
    private static final Minecraft mc = Minecraft.getMinecraft();

    private static final List<Registration> REGISTRATIONS = new CopyOnWriteArrayList<>();
    private static final List<Holder> HOLDERS = new CopyOnWriteArrayList<>();
    /** Event-loop confined: the owner of each direction, cleared when it stops holding. */
    private static final Holder[] ACTIVE = new Holder[Direction.values().length];

    private static volatile Channel boundChannel;
    private static volatile Handler handler;
    private static boolean watching;

    private PacketHoldCoordinator() {
    }

    /** Starts watching for connections. Call once, from init, before modules are created. */
    public static void init() {
        if (watching) return;
        watching = true;
        MinecraftForge.EVENT_BUS.register(new Watcher());
    }

    /**
     * Registers a holder. A holder may be registered for both directions. Higher priorities are
     * considered first when a direction has no owner yet.
     */
    public static void register(String id, Direction direction, int priority, Holder holder) {
        if (id == null || direction == null || holder == null) return;
        REGISTRATIONS.removeIf(existing -> existing.id.equals(id));
        REGISTRATIONS.add(new Registration(id, direction, priority, holder));
        REGISTRATIONS.sort((a, b) -> Integer.compare(b.priority, a.priority));
        for (Holder registered : HOLDERS) {
            if (registered == holder) return;
        }
        HOLDERS.add(holder);
    }

    /** Releases every holder's queue, then lets the next packet choose a fresh owner. */
    public static void flushAll() {
        for (Holder holder : HOLDERS) {
            try {
                holder.flush();
            } catch (Throwable ignored) {
            }
        }
        clearOwners();
    }

    /** Drops every holder's queue. Used before a clip so stale positions cannot follow it. */
    public static void discardAll() {
        for (Holder holder : HOLDERS) {
            try {
                holder.discard();
            } catch (Throwable ignored) {
            }
        }
        clearOwners();
    }

    /** Releases one packet from a holder. Safe from any thread. */
    public static void release(Direction direction, Packet packet) {
        if (packet == null) return;
        final Handler current = handler;
        final Channel channel = boundChannel;
        if (current == null || channel == null || !channel.isActive()) return;
        runOnLoop(channel, () -> {
            ChannelHandlerContext ctx = current.context;
            if (ctx == null) return;
            if (direction == Direction.INBOUND) ctx.fireChannelRead(packet);
            else ctx.writeAndFlush(packet);
        });
    }

    public static void runOnEventLoop(Runnable task) {
        Channel channel = boundChannel;
        if (channel == null || task == null) return;
        runOnLoop(channel, task);
    }

    public static void scheduleOnEventLoop(long delayMillis, Runnable task) {
        Channel channel = boundChannel;
        if (channel == null || !channel.isActive() || task == null) return;
        try {
            channel.eventLoop().schedule(task, Math.max(0L, delayMillis), TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
        }
    }

    private static void clearOwners() {
        Channel channel = boundChannel;
        if (channel == null) return;
        runOnLoop(channel, () -> {
            for (int i = 0; i < ACTIVE.length; i++) ACTIVE[i] = null;
        });
    }

    private static boolean dispatch(Direction direction, Packet packet) {
        if (MovementBurst.isActive()) return false;

        int index = direction.ordinal();
        Holder owner = ACTIVE[index];
        if (owner != null) {
            if (!owner.holds(direction)) {
                ACTIVE[index] = null;
                owner = null;
            }
        }
        if (owner == null) {
            for (Registration registration : REGISTRATIONS) {
                if (registration.direction != direction) continue;
                if (!registration.holder.holds(direction)) continue;
                owner = registration.holder;
                ACTIVE[index] = owner;
                break;
            }
        }
        return owner != null && owner.hold(direction, packet);
    }

    private static void observeAll(Direction direction, Packet packet) {
        for (Holder holder : HOLDERS) {
            try {
                holder.observe(direction, packet);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void runOnLoop(Channel channel, Runnable task) {
        try {
            if (channel.eventLoop().inEventLoop()) task.run();
            else channel.eventLoop().execute(task);
        } catch (Exception ignored) {
        }
    }

    private static void installCurrent() {
        if (mc.getNetHandler() == null) return;
        NetworkManager manager = mc.getNetHandler().getNetworkManager();
        if (manager != null) install(manager.channel());
    }

    private static void install(final Channel channel) {
        if (channel == null || !channel.isActive()) return;

        boolean changed = channel != boundChannel;
        boundChannel = channel;

        Object existing = channel.pipeline().get(HANDLER_NAME);
        if (existing instanceof Handler) {
            handler = (Handler) existing;
            if (changed) resetHolders(channel);
            return;
        }

        if (handler == null || changed) handler = new Handler();
        final Handler toAdd = handler;

        // Retry until packet_handler exists. The task checks the pipeline itself so a handler
        // that another tick already installed is reused instead of leaving a stale reference.
        runOnLoop(channel, () -> {
            try {
                if (!channel.isActive()) return;
                Object installed = channel.pipeline().get(HANDLER_NAME);
                if (installed instanceof Handler) {
                    handler = (Handler) installed;
                    return;
                }
                if (installed == null && channel.pipeline().get("packet_handler") != null) {
                    channel.pipeline().addBefore("packet_handler", HANDLER_NAME, toAdd);
                }
            } catch (Exception ignored) {
            }
        });

        if (changed) resetHolders(channel);
    }

    private static void resetHolders(Channel channel) {
        runOnLoop(channel, () -> {
            for (int i = 0; i < ACTIVE.length; i++) ACTIVE[i] = null;
            for (Holder holder : HOLDERS) {
                try {
                    holder.reset();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static final class Registration {

        private final String id;
        private final Direction direction;
        private final int priority;
        private final Holder holder;

        private Registration(String id, Direction direction, int priority, Holder holder) {
            this.id = id;
            this.direction = direction;
            this.priority = priority;
            this.holder = holder;
        }
    }

    private static final class Handler extends ChannelDuplexHandler {

        private volatile ChannelHandlerContext context;

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            context = ctx;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            context = ctx;
            if (msg instanceof Packet) {
                Packet packet = (Packet) msg;
                observeAll(Direction.INBOUND, packet);
                if (dispatch(Direction.INBOUND, packet)) return;
            }
            ctx.fireChannelRead(msg);
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            context = ctx;
            if (msg instanceof Packet) {
                Packet packet = (Packet) msg;
                observeAll(Direction.OUTBOUND, packet);
                if (dispatch(Direction.OUTBOUND, packet)) {
                    promise.setSuccess();
                    return;
                }
            }
            ctx.write(msg, promise);
        }
    }

    private static final class Watcher {

        @SubscribeEvent
        public void onConnected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
            // Runs before the join packet, so the first movement of the session is covered.
            if (event.manager != null) install(event.manager.channel());
        }

        @SubscribeEvent
        public void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.START) return;
            installCurrent();
        }
    }
}
