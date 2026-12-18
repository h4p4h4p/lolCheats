package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.TimerArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Step with Moon Client 4.1.1's NCP mode and the plain vanilla height boost.
 *
 * <p>Vanilla raises the client's step height to Height once the Delay has passed and lets the
 * client physics climb; the server reads the climb as an ordinary movement.</p>
 *
 * <p>NCP is Moon 4.1.1's NCP step. While the player is on the ground, is not sneaking, is not
 * on a ladder, is out of water and lava, and Speed, Flight and Scaffold are off, the step
 * height is raised to NCP Height and one step may happen every 100 ms. A climb above 0.6 sends
 * Moon's on-ground position ladder from the old position, drops the timer to 0.21-0.4 for 65 ms
 * when Smooth is on, and starts the 100 ms wait again. Moon changes the step height inside
 * vanilla's move; this port sets it at the start of the player tick and sends the ladder at the
 * end, before the movement packet is built, which keeps the packet order the same.</p>
 */
public class Step extends Module {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_NCP = "NCP";

    private static final float VANILLA_STEP = 0.6F;
    /** Moon's NCP mode waits this long between two steps. */
    private static final long NCP_STEP_DELAY = 100L;
    /** Moon's NCP timer speed lasts this long, then the timer returns to normal. */
    private static final long NCP_TIMER_TIME = 65L;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_VANILLA, MODE_NCP}, 0);
    /** Height and delay of the Vanilla mode. */
    private final SliderSetting heightSetting =
            new SliderSetting("Height", 1.0, 1.0, 5.0, 0.5);
    private final SliderSetting delaySetting =
            new SliderSetting("Delay (ms)", "Delay", 400, 0, 1000, 10);
    /** Moon's NCP settings: Height 1.5 by default, and the timer drop on or off. */
    private final SliderSetting ncpHeightSetting =
            new SliderSetting("Height", "NCP Height", 1.5, 1.0, 3.0, 0.5);
    private final BooleanSetting ncpSmoothSetting =
            new BooleanSetting("Smooth", "NCP Smooth", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    /** Last Vanilla tick position, used to restart the Delay after a climb. */
    private double lastY = Double.NaN;
    private long lastStep;

    /** Position the NCP step started at, captured before vanilla moves the body. */
    private double ncpStartX;
    private double ncpStartY;
    private double ncpStartZ;
    private boolean ncpStartCaptured;
    /** True when the NCP step height was raised for the current tick. */
    private boolean ncpArmed;
    private long ncpStepAt;

    /** NCP timer claim that is still being held after a step. */
    private boolean timerActive;
    private long timerUntil;
    private float timerSpeed = 1.0F;

    public Step() {
        super("Step", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(heightSetting);
        settings.add(delaySetting);
        settings.add(ncpHeightSetting);
        settings.add(ncpSmoothSetting);
        ncpHeightSetting.setGroup("NCP");
        ncpSmoothSetting.setGroup("NCP");
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null) {
            restore();
            return;
        }

        // NCP runs from the player tick, where the step itself happens and the chain can
        // still go out before vanilla sends the movement packet.
        if (MODE_NCP.equals(modeSetting.getValue())) {
            lastY = Double.NaN;
            return;
        }

        long now = System.currentTimeMillis();
        boolean ready = now - lastStep >= (long) delaySetting.getValue();
        player.stepHeight = ready ? (float) heightSetting.getValue() : VANILLA_STEP;

        if (!Double.isNaN(lastY) && player.onGround) {
            double rise = player.posY - lastY;
            if (rise > VANILLA_STEP + 1.0E-4D && rise <= heightSetting.getValue() + 1.0E-3D) {
                lastStep = now;
            }
        }
        lastY = player.posY;
    }

    /**
     * Moon's NCP mode, split over the two player-tick phases. The start captures the old
     * position and raises or lowers the step height for this tick's move. The end reads the
     * climb, sends Moon's ladder from the old position and starts the timer pulse.
     */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null) return;
        if (!isEnabled() || !MODE_NCP.equals(modeSetting.getValue())) return;

        long now = System.currentTimeMillis();
        holdTimer(now);

        boolean liquid = player.isInWater() || player.isInLava();
        if (event.phase == TickEvent.Phase.START) {
            ncpStartX = player.posX;
            ncpStartY = player.posY;
            ncpStartZ = player.posZ;
            ncpStartCaptured = true;

            // Moon's checks: on ground, not sneaking, not on a ladder, out of liquid, no
            // competing movement module, and 100 ms since the last step.
            boolean blocked = player.isSneaking() || player.isOnLadder()
                    || !player.onGround || liquid || competingModule();
            ncpArmed = !blocked && now - ncpStepAt >= NCP_STEP_DELAY;
            player.stepHeight = ncpArmed
                    ? (float) ncpHeightSetting.getValue() : VANILLA_STEP;
            return;
        }

        if (!ncpStartCaptured) return;
        ncpStartCaptured = false;
        if (!ncpArmed) return;

        double rise = player.posY - ncpStartY;
        if (rise <= VANILLA_STEP || rise > ncpHeightSetting.getValue() + 1.0E-3D) return;

        ncpStepAt = now;
        sendNcp(ncpStartX, ncpStartY, ncpStartZ, rise);
        if (ncpSmoothSetting.getValue()) pulseTimer(now, ncpTimerSpeed(rise));
    }

    /** Keeps Moon's timer speed alive for its 65 ms, then lets the timer return. */
    private void holdTimer(long now) {
        if (!timerActive) return;
        if (now >= timerUntil) {
            timerActive = false;
            TimerArbiter.release("Step");
            return;
        }
        // A claim only lasts one tick, so it is placed again while the pulse runs.
        TimerArbiter.request("Step", TimerArbiter.PRIORITY_STEP, timerSpeed);
    }

    private void pulseTimer(long now, float speed) {
        timerSpeed = speed;
        timerUntil = now + NCP_TIMER_TIME;
        timerActive = true;
        TimerArbiter.request("Step", TimerArbiter.PRIORITY_STEP, speed);
    }

    /** Moon's timer speed for each climb band. */
    private float ncpTimerSpeed(double rise) {
        if (rise < 1.0D) return 0.31F;
        if (rise < 1.1D) return 0.4F;
        if (rise < 1.6D) return 0.35F;
        if (rise < 2.1D) return 0.25F;
        return 0.21F;
    }

    /** Moon's NCP ladder: every point is marked on ground and measured from the old position. */
    private void sendNcp(double x, double y, double z, double rise) {
        double[] offsets;
        if (rise < 1.0D) {
            offsets = new double[]{0.425D, 0.821D, 0.699D, 0.599D, 1.022D};
        } else if (rise < 1.1D) {
            offsets = new double[]{0.42D, 0.75D};
        } else if (rise < 1.6D) {
            offsets = new double[]{0.425D, 0.75D, 1.0D, 1.16D, 1.23D, 1.2D};
        } else if (rise < 2.1D) {
            offsets = new double[]{0.425D, 0.821D, 0.699D, 0.599D, 1.022D, 1.372D, 1.652D, 1.869D};
        } else {
            offsets = new double[]{0.425D, 0.821D, 0.699D, 0.599D, 1.022D, 1.372D, 1.652D,
                    1.869D, 2.019D, 1.907D};
        }
        for (double offset : offsets) {
            send(x, y + offset, z, true);
        }
    }

    private void send(double x, double y, double z, boolean onGround) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(
                new C03PacketPlayer.C04PacketPlayerPosition(x, y, z, onGround));
    }

    /** Moon skips its step while Speed, Flight or Scaffold runs. */
    private boolean competingModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return false;
        return enabled("Speed") || enabled("Flight") || enabled("Scaffold");
    }

    private boolean enabled(String name) {
        Module module = TwoCrit.INSTANCE.moduleManager.getModule(name);
        return module != null && module.isEnabled();
    }

    /** Puts the step height, the timer and the captured positions back. */
    private void restore() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && player.stepHeight != VANILLA_STEP) player.stepHeight = VANILLA_STEP;
        TimerArbiter.release("Step");
        timerActive = false;
        lastY = Double.NaN;
        ncpStartCaptured = false;
        ncpArmed = false;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == ncpHeightSetting || setting == ncpSmoothSetting) {
            return MODE_NCP.equals(modeSetting.getValue());
        }
        // The generic Height and Delay only drive Vanilla; NCP brings Moon's own settings.
        if (setting == heightSetting || setting == delaySetting) {
            return !MODE_NCP.equals(modeSetting.getValue());
        }
        return super.isSettingVisible(setting);
    }

    @Override
    public String getTag() {
        return modeSetting.getValue();
    }

    @Override
    public void onEnable() {
        lastY = Double.NaN;
        lastStep = 0L;
        ncpStepAt = 0L;
        ncpStartCaptured = false;
        ncpArmed = false;
        timerActive = false;
        TimerArbiter.release("Step");
    }

    @Override
    public void onDisable() {
        restore();
    }
}
