package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.util.HashMap;
import java.util.Map;

/**
 * One owner for {@code Minecraft.timer.timerSpeed}.
 *
 * <p>Timer, Step, Flight and FastUse all used to write the timer field directly. Whichever
 * module ran last won, so the result depended on registration order and a module could release
 * a speed another module had just requested. Every module now places a claim for the current
 * client tick instead. Claims expire when the tick changes, which means a module that stops
 * running cannot leave a stale speed behind: not requesting again is the release.</p>
 *
 * <p>The winning claim is the highest priority; ties are broken by source name so the answer
 * never depends on map iteration order. Timer itself owns the final application at
 * ClientTick END, where the old module applied its value. That handler runs even while Timer
 * is disabled, so Step, Flight and FastUse still get their claims applied without a second
 * writer. When there is no claim for the tick, the arbiter writes vanilla's 1.0.</p>
 */
public final class TimerArbiter {

    /** Scaffold's custom tower/normal timer; it is a direct timer write in Brutality. */
    public static final int PRIORITY_SCAFFOLD = 16;
    /** FastUse's accelerated eating/drinking timer. */
    public static final int PRIORITY_FAST_USE = 10;
    /** Step's one-tick pulse after a climb. */
    public static final int PRIORITY_STEP = 20;
    /** LongJump's NCP timer, which runs the whole jump above vanilla's tick rate. */
    public static final int PRIORITY_LONG_JUMP = 25;
    /** FastLadder's configured ladder timer. */
    public static final int PRIORITY_FAST_LADDER = 22;
    /** Flight's staged bypass timer (Latest NCP Clip). */
    public static final int PRIORITY_FLIGHT = 30;
    /**
     * The global Timer outranks FastUse, but not a bypass's one-tick pulse: a Step or Flight
     * pulse exists to make a single movement land, and silently swallowing it made those modes
     * fail whenever Timer was enabled. Flight (30) and Step (20) therefore run above it.
     */
    public static final int PRIORITY_TIMER = 15;
    /**
     * TickBase's balanced burst. Above Timer and FastUse so the burst is not swallowed, but
     * below Step and Flight, whose one-tick pulses have to land.
     */
    public static final int PRIORITY_TICKBASE = 18;
    /** LagRange's freeze and catch-up timer; it outranks the other writes while it runs. */
    public static final int PRIORITY_LAGRANGE = 50;

    private static final Map<String, Claim> CLAIMS = new HashMap<String, Claim>();
    private static final Minecraft mc = Minecraft.getMinecraft();

    private static net.minecraft.util.Timer clientTimer;
    /** One sequence number per client tick, advanced by Timer at ClientTick START. */
    private static int tickCounter;
    private static int claimTick = Integer.MIN_VALUE;

    private TimerArbiter() {
    }

    /** Starts a new claim window. Timer calls this before any module can request a speed. */
    public static void beginTick() {
        tickCounter++;
    }

    /**
     * Places or replaces a claim for the current client tick. Call every tick the speed should
     * apply; a claim from an earlier tick is discarded at the next request or application.
     */
    public static void request(String source, int priority, float speed) {
        if (source == null || Float.isNaN(speed) || Float.isInfinite(speed) || speed <= 0.0F) {
            return;
        }
        if (tickCounter != claimTick) {
            CLAIMS.clear();
            claimTick = tickCounter;
        }
        CLAIMS.put(source, new Claim(priority, speed));
    }

    /** Drops a source's claim immediately, e.g. when its module is disabled. */
    public static void release(String source) {
        if (source != null) CLAIMS.remove(source);
    }

    /** Clears every claim; used when the player or world goes away. */
    public static void reset() {
        CLAIMS.clear();
        claimTick = Integer.MIN_VALUE;
    }

    /**
     * Writes this tick's winning speed once. Timer calls this at ClientTick END; if the player
     * or world is gone the timer is restored to vanilla instead of leaving the last speed set.
     */
    public static void apply() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            reset();
            write(1.0F);
            return;
        }

        if (tickCounter != claimTick) {
            // Nothing requested a speed this tick. Do not let last tick's winner linger.
            CLAIMS.clear();
            claimTick = tickCounter;
        }

        Claim winner = null;
        String winnerSource = null;
        for (Map.Entry<String, Claim> entry : CLAIMS.entrySet()) {
            String source = entry.getKey();
            Claim claim = entry.getValue();
            if (winner == null || claim.priority > winner.priority
                    || (claim.priority == winner.priority && source.compareTo(winnerSource) < 0)) {
                winner = claim;
                winnerSource = source;
            }
        }
        write(winner == null ? 1.0F : winner.speed);
    }

    private static void write(float speed) {
        net.minecraft.util.Timer timer = clientTimer();
        if (timer != null && timer.timerSpeed != speed) timer.timerSpeed = speed;
    }

    /** The render interpolation the current frame is using. */
    public static float renderPartialTicks() {
        net.minecraft.util.Timer timer = clientTimer();
        return timer == null ? 1.0F : timer.renderPartialTicks;
    }

    /** Minecraft.timer is private; accept both the MCP and SRG field names. */
    private static net.minecraft.util.Timer clientTimer() {
        if (clientTimer == null) {
            try {
                clientTimer = ReflectionHelper.getPrivateValue(Minecraft.class, mc,
                        "timer", "field_71428_T");
            } catch (Throwable ignored) {
                return null;
            }
        }
        return clientTimer;
    }

    private static final class Claim {

        private final int priority;
        private final float speed;

        private Claim(int priority, float speed) {
            this.priority = priority;
            this.speed = speed;
        }
    }
}
