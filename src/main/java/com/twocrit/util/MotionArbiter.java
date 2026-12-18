package com.twocrit.util;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * One owner for the local player's movement each client tick.
 *
 * <p>Flight, Speed and LongJump each replace the tick's motion, and Flight and LongJump also
 * rewrite the position the movement packet carries. Before this, whichever handler happened to
 * run last won: a Flight tick could be undone by Speed a moment later, an anchored mode could
 * zero the motion another module had just written, and the outcome depended on registration
 * order with nothing to show for it. Timer, clicks, combat and packet holds each already have a
 * single owner; movement was the one left over.</p>
 *
 * <p>A module declares at {@link EventPriority#HIGHEST} and acts at the default priority, so
 * every claim for the tick is in before any module writes. Claims are dropped at the start of
 * each client tick, which is before the player ticks they cover, so the player tick's start and
 * end phases always see the same owner. The highest priority wins; a tie is settled by source
 * name, so the result never depends on handler or registration order.</p>
 *
 * <p>This arbitrates ownership, not movement itself: a module that does not declare simply runs
 * as before. The modules that replace the tick declare.</p>
 */
public final class MotionArbiter {

    /**
     * Freecam outranks everything: the camera is away from the body, so no movement module may
     * move it on the server's side.
     */
    public static final int PRIORITY_FREECAM = 110;
    /** Flight is an explicit request to fly, so it outranks the walking modules. */
    public static final int PRIORITY_FLIGHT = 100;
    /** LongJump launches the player on purpose and rewrites the position, so it comes next. */
    public static final int PRIORITY_LONG_JUMP = 90;
    /** Speed is the everyday movement writer and yields to both. */
    public static final int PRIORITY_SPEED = 80;

    private static final Map<String, Integer> CLAIMS = new HashMap<>();
    private static String owner;
    private static boolean initialized;

    private MotionArbiter() {
    }

    /** Starts the per-tick claim window. Call once, from init, before modules are created. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        MinecraftForge.EVENT_BUS.register(new Watcher());
    }

    /** Claims the tick for a source. Call from a HIGHEST player-tick handler. */
    public static void request(String source, int priority) {
        if (source == null) return;
        Integer previous = CLAIMS.put(source, priority);
        if (previous != null && previous == priority && source.equals(owner)) return;
        recompute();
    }

    /** True when this source owns the tick and may write movement. */
    public static boolean owns(String source) {
        return source != null && source.equals(owner);
    }

    /** Drops a source's claim immediately, e.g. when its module is switched off. */
    public static void release(String source) {
        if (source == null) return;
        if (CLAIMS.remove(source) != null) recompute();
    }

    public static void reset() {
        CLAIMS.clear();
        owner = null;
    }

    private static void recompute() {
        String winner = null;
        int best = Integer.MIN_VALUE;
        for (Map.Entry<String, Integer> entry : CLAIMS.entrySet()) {
            int priority = entry.getValue();
            if (winner == null || priority > best
                    || (priority == best && entry.getKey().compareTo(winner) < 0)) {
                winner = entry.getKey();
                best = priority;
            }
        }
        owner = winner;
    }

    private static final class Watcher {

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.START) return;
            reset();
        }
    }
}
