package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.Friends;
import com.twocrit.util.PacketBus;
import com.twocrit.util.TimerArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * TickBase.
 *
 * <p>Runs a balanced tick-rate cycle while a target is in range. Future runs the client fast for
 * the configured number of ticks and then slow for the payback; Past runs the slow payback first
 * and the fast burst after it. Both phases keep the average tick rate at vanilla's, so a cycle
 * borrows ticks rather than creating them permanently.</p>
 *
 * <p>The client has no launch-time tick transformer, so this is built on {@link TimerArbiter}:
 * the cycle speeds up and slows the client clock rather than injecting extra player ticks. A
 * position correction cancels the cycle when Pause on Flag is on.</p>
 */
public class TickBase extends Module {

    public static final String MODE_FUTURE = "Future";
    public static final String MODE_PAST = "Past";

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_FAST = 1;
    private static final int PHASE_SLOW = 2;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_FUTURE, MODE_PAST}, 0);
    private final SliderSetting speedSetting =
            new SliderSetting("Speed", 2.0D, 1.1D, 5.0D, 0.1D);
    private final SliderSetting ticksSetting =
            new SliderSetting("Ticks", 3, 1, 20, 1);
    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 4.0D, 1.0D, 8.0D, 0.5D);
    private final BooleanSetting onlyWithKillAuraSetting =
            new BooleanSetting("Only With KillAura", true);
    private final SliderSetting cooldownSetting =
            new SliderSetting("Cooldown (ticks)", 20, 0, 100, 1);
    private final BooleanSetting pauseOnFlagSetting =
            new BooleanSetting("Pause on Flag", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    private int phase = PHASE_IDLE;
    private int phaseTicks;
    private int fastTicks;
    private int slowTicks;
    private int cooldownTicks;
    private String cycleMode;
    /** Snapshot for the channel thread: config values are only read on the client thread. */
    private volatile boolean pauseOnFlag = true;
    private volatile boolean flagAbort;

    public TickBase() {
        super("TickBase", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(speedSetting);
        settings.add(ticksSetting);
        settings.add(rangeSetting);
        settings.add(onlyWithKillAuraSetting);
        settings.add(cooldownSetting);
        settings.add(pauseOnFlagSetting);
        PacketBus.subscribe("TickBase", PacketBus.Direction.INBOUND, 0, this::onPacket);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        pauseOnFlag = pauseOnFlagSetting.getValue();
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null) {
            resetCycle();
            return;
        }

        if (flagAbort) {
            flagAbort = false;
            resetCycle();
            cooldownTicks = cooldownTicks();
        }

        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }

        if (phase == PHASE_IDLE) {
            if (!hasTarget(player)) return;
            startCycle();
        }
        if (phase == PHASE_IDLE) return;

        // A phase has spent its ticks; switch to the other half before requesting this tick.
        if (phaseTicks <= 0) advancePhase();
        if (phase == PHASE_IDLE) return;

        applyPhase();
        phaseTicks--;
    }

    private void startCycle() {
        cycleMode = modeSetting.getValue();
        fastTicks = Math.max(1, (int) Math.round(ticksSetting.getValue()));
        double speed = Math.max(1.01D, speedSetting.getValue());
        // S*B fast ticks have to be paid back at 1/S, which takes S*B slow ticks.
        slowTicks = Math.max(1, Math.min(200, (int) Math.round(fastTicks * speed)));
        if (MODE_PAST.equals(cycleMode)) {
            phase = PHASE_SLOW;
            phaseTicks = slowTicks;
        } else {
            phase = PHASE_FAST;
            phaseTicks = fastTicks;
        }
    }

    private void advancePhase() {
        if (MODE_FUTURE.equals(cycleMode)) {
            if (phase == PHASE_FAST) {
                phase = PHASE_SLOW;
                phaseTicks = slowTicks;
                return;
            }
        } else if (phase == PHASE_SLOW) {
            phase = PHASE_FAST;
            phaseTicks = fastTicks;
            return;
        }

        phase = PHASE_IDLE;
        phaseTicks = 0;
        TimerArbiter.release("TickBase");
        cooldownTicks = cooldownTicks();
    }

    private void applyPhase() {
        float speed = (float) speedSetting.getValue();
        if (speed < 1.05F) speed = 1.05F;
        float requested = phase == PHASE_FAST ? speed : 1.0F / speed;
        TimerArbiter.request("TickBase", TimerArbiter.PRIORITY_TICKBASE, requested);
    }

    private boolean hasTarget(EntityPlayerSP player) {
        if (onlyWithKillAuraSetting.getValue() && !KillAura.hasTarget()) return false;

        double range = rangeSetting.getValue();
        double best = range * range;
        for (EntityPlayer other : mc.theWorld.playerEntities) {
            if (other == player || other.isDead || !other.isEntityAlive()) continue;
            if (Friends.isFriend(other)) continue;
            if (player.getDistanceSqToEntity(other) <= best) return true;
        }
        return false;
    }

    private int cooldownTicks() {
        return Math.max(0, Math.min(100, (int) Math.round(cooldownSetting.getValue())));
    }

    private void onPacket(PacketBus.Event event) {
        if (!pauseOnFlag) return;
        if (event.packet() instanceof S08PacketPlayerPosLook) flagAbort = true;
    }

    private void resetCycle() {
        phase = PHASE_IDLE;
        phaseTicks = 0;
        fastTicks = 0;
        slowTicks = 0;
        cooldownTicks = 0;
        cycleMode = null;
        TimerArbiter.release("TickBase");
    }

    @Override
    public String getTag() {
        return modeSetting.getValue();
    }

    @Override
    public void onEnable() {
        flagAbort = false;
        pauseOnFlag = pauseOnFlagSetting.getValue();
        resetCycle();
    }

    @Override
    public void onDisable() {
        flagAbort = false;
        resetCycle();
        TimerArbiter.apply();
    }
}
