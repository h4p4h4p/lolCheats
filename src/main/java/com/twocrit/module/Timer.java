package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.TimerArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * LiquidBounce 0.43.0 Timer.
 *
 * <p>Classic requests one speed every tick. Pulse alternates a normal and a boost phase for the
 * configured number of ticks. Boost runs fast while moving and slow while standing still, and
 * only spends a saved tick balance while doing so. The balance is the running difference between
 * real time and game ticks: a faster timer spends it, a slower one builds it back up.</p>
 */
public class Timer extends Module {

    public static final String MODE_CLASSIC = "Classic";
    public static final String MODE_PULSE = "Pulse";
    public static final String MODE_BOOST = "Boost";

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_CLASSIC, MODE_PULSE, MODE_BOOST}, 0);

    // Classic
    private final SliderSetting classicSpeedSetting =
            new SliderSetting("Speed", "Classic.Speed", 2.0D, 0.1D, 20.0D, 0.05D);

    // Pulse. LB names the phase speeds by the phase that follows: NormalSpeed is used while
    // NORMAL_SPEED is the state and BoostSpeed while BOOST_SPEED is.
    private final SliderSetting pulseNormalSpeedSetting =
            new SliderSetting("Pulse Normal Speed", "Pulse.NormalSpeed", 0.5D, 0.1D, 20.0D, 0.05D);
    private final SliderSetting pulseNormalTicksSetting =
            new SliderSetting("Pulse Normal Ticks", "Pulse.NormalSpeedTicks", 20.0D, 1.0D, 500.0D, 1.0D);
    private final SliderSetting pulseBoostSpeedSetting =
            new SliderSetting("Pulse Boost Speed", "Pulse.BoostSpeed", 2.0D, 0.1D, 20.0D, 0.05D);
    private final SliderSetting pulseBoostTicksSetting =
            new SliderSetting("Pulse Boost Ticks", "Pulse.BoostSpeedTicks", 20.0D, 1.0D, 500.0D, 1.0D);
    private final BooleanSetting pulseOnMoveSetting =
            new BooleanSetting("Pulse On Move", "Pulse.OnMove", false);

    // Boost
    private final SliderSetting boostSpeedSetting =
            new SliderSetting("Boost Speed", "Boost.BoostSpeed", 1.3D, 0.1D, 20.0D, 0.05D);
    private final SliderSetting boostNormalSpeedSetting =
            new SliderSetting("Normal Speed", "Boost.SlowSpeed", 0.6D, 0.1D, 20.0D, 0.05D);
    private final BooleanSetting normalizeDuringCombatSetting =
            new BooleanSetting("Normalize During Combat", "Boost.NormalizeDuringCombat", true);
    private final RangeSetting balanceSetting =
            new RangeSetting("Tick Balance", "Boost.Balance", 0.0D, 20.0D, -100.0D, 200.0D, 1.0D);

    private final Minecraft mc = Minecraft.getMinecraft();

    private float activeSpeed = 1.0F;
    private float balance;
    private boolean pulseBoostPhase;
    private int pulseTicksLeft;

    public Timer() {
        super("Timer", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(classicSpeedSetting);
        settings.add(pulseNormalSpeedSetting);
        settings.add(pulseNormalTicksSetting);
        settings.add(pulseBoostSpeedSetting);
        settings.add(pulseBoostTicksSetting);
        settings.add(pulseOnMoveSetting);
        settings.add(boostSpeedSetting);
        settings.add(boostNormalSpeedSetting);
        settings.add(normalizeDuringCombatSetting);
        settings.add(balanceSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == modeSetting) return true;
        if (setting == classicSpeedSetting) return MODE_CLASSIC.equals(modeSetting.getValue());
        if (setting == pulseNormalSpeedSetting || setting == pulseNormalTicksSetting
                || setting == pulseBoostSpeedSetting || setting == pulseBoostTicksSetting
                || setting == pulseOnMoveSetting) {
            return MODE_PULSE.equals(modeSetting.getValue());
        }
        if (setting == boostSpeedSetting || setting == boostNormalSpeedSetting
                || setting == normalizeDuringCombatSetting || setting == balanceSetting) {
            return MODE_BOOST.equals(modeSetting.getValue());
        }
        return super.isSettingVisible(setting);
    }

    /** Opens the arbiter's claim window before Step, FastUse or any other module requests. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onClientTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) TimerArbiter.beginTick();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null) {
            activeSpeed = 1.0F;
            TimerArbiter.release("Timer");
            TimerArbiter.apply();
            return;
        }

        String mode = modeSetting.getValue();
        if (MODE_CLASSIC.equals(mode)) {
            activeSpeed = (float) classicSpeedSetting.getValue();
        } else if (MODE_PULSE.equals(mode)) {
            tickPulse(player);
        } else if (MODE_BOOST.equals(mode)) {
            tickBoost(player);
        } else {
            activeSpeed = 1.0F;
        }

        // The Timer module still owns the final write at END; the arbiter only decides which
        // module's claim reaches it.
        TimerArbiter.request("Timer", TimerArbiter.PRIORITY_TIMER, activeSpeed);
        TimerArbiter.apply();

        // A tick at a faster timer counts as less than one tick of real time; a slower one
        // counts as more. Balance is only kept inside Boost's configured window.
        float speed = activeSpeed > 0.0F ? activeSpeed : 1.0F;
        balance += 1.0F / speed - 1.0F;
        clampBalance();
    }

    private void tickPulse(EntityPlayerSP player) {
        if (pulseOnMoveSetting.getValue() && !isMoving(player)) {
            activeSpeed = 1.0F;
            pulseTicksLeft = 0;
            return;
        }

        if (pulseTicksLeft <= 0) {
            // LB starts in NORMAL_SPEED: the first phase is the normal speed, then the boost
            // phase, and each phase lasts its own configured tick count.
            if (pulseBoostPhase) {
                activeSpeed = (float) pulseBoostSpeedSetting.getValue();
                pulseTicksLeft = ticks(pulseBoostTicksSetting);
            } else {
                activeSpeed = (float) pulseNormalSpeedSetting.getValue();
                pulseTicksLeft = ticks(pulseNormalTicksSetting);
            }
            pulseBoostPhase = !pulseBoostPhase;
        }
        pulseTicksLeft--;
    }

    private void tickBoost(EntityPlayerSP player) {
        if (normalizeDuringCombatSetting.getValue() && inCombat(player)) {
            activeSpeed = 1.0F;
            return;
        }

        float speed;
        if (isMoving(player)) {
            speed = (float) boostSpeedSetting.getValue();
        } else if (mc.currentScreen instanceof GuiInventory || mc.currentScreen instanceof GuiContainer) {
            // LB does not request a balanced speed while an inventory or container is open.
            activeSpeed = 1.0F;
            return;
        } else {
            speed = (float) boostNormalSpeedSetting.getValue();
        }

        double low = balanceSetting.getLow();
        double high = balanceSetting.getHigh();
        balance = (float) Math.max(low, Math.min(high, balance));

        boolean allowed = speed > 1.0F ? balance > low
                : speed < 1.0F ? balance < high
                : true;
        activeSpeed = allowed ? speed : 1.0F;
    }

    private void clampBalance() {
        double low = balanceSetting.getLow();
        double high = balanceSetting.getHigh();
        if (balance < low) balance = (float) low;
        if (balance > high) balance = (float) high;
    }

    /** KillAura's current target or a recent hit is LB's combat state on 1.8.9. */
    private static boolean inCombat(EntityPlayerSP player) {
        if (KillAura.hasTarget() || player.hurtTime > 0) return true;
        net.minecraft.entity.EntityLivingBase attacker = player.getLastAttacker();
        return attacker != null && player.ticksExisted - player.getLastAttackerTime() < 200;
    }

    private static int ticks(SliderSetting setting) {
        return Math.max(1, Math.min(500, (int) Math.round(setting.getValue())));
    }

    private static boolean isMoving(EntityPlayerSP player) {
        return player.moveForward != 0.0F || player.moveStrafing != 0.0F;
    }

    @Override
    public String getTag() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_CLASSIC : mode;
    }

    @Override
    public void onEnable() {
        activeSpeed = 1.0F;
        balance = 0.0F;
        pulseBoostPhase = false;
        pulseTicksLeft = 0;
        TimerArbiter.release("Timer");
        TimerArbiter.apply();
    }

    @Override
    public void onDisable() {
        activeSpeed = 1.0F;
        balance = 0.0F;
        pulseTicksLeft = 0;
        TimerArbiter.release("Timer");
        TimerArbiter.apply();
    }
}
