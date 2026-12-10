package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.TimerArbiter;
import net.minecraft.block.Block;
import net.minecraft.block.BlockAir;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.util.BlockPos;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Rise's Step.
 *
 * <p>Every mode raises the client's step height and then sends the intermediate positions the
 * server needs to accept the climb. The packet chain differs per anticheat: Watchdog wants the
 * 0.42/0.75/1.0 jump path, Verus counts half blocks with onGround set, Vulcan accepts
 * half-block offsets and Matrix either a half-block pair or the full two-block chain with a
 * timer pulse.</p>
 *
 * <p>NCP is Rise 6.9.95's NCPMode, ported with its own settings. Height is applied every tick
 * while the player is on the ground and out of water or lava, and the vanilla 0.6 otherwise.
 * Reverse drops the vertical motion by 1 + 2 + ... + Height when there is solid ground under
 * the feet, so the climb is turned into a drop. A climb taller than 0.6 sends the source's
 * height-banded position chain from the position the tick started at, each height jittered by
 * a random 1/2000th, and slows the timer to Timer for the following tick. The chain goes out
 * after vanilla has stepped the body but before the movement packet is built, so the server
 * reads the climb's intermediate positions before the packet that reports the climbed height,
 * as with Rise's step event. NCP has no step delay; the generic Height and Delay settings
 * only drive the other modes.</p>
 */
public class Step extends Module {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_NCP = "NCP";
    public static final String MODE_WATCHDOG = "Watchdog";
    public static final String MODE_VERUS = "Verus";
    public static final String MODE_VULCAN = "Vulcan";
    public static final String MODE_MATRIX = "Matrix";

    private static final float VANILLA_STEP = 0.6F;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_VANILLA, MODE_NCP, MODE_WATCHDOG, MODE_VERUS, MODE_VULCAN, MODE_MATRIX}, 0);
    /** Step height and delay of the modes that run through the generic tick pipeline. */
    private final SliderSetting heightSetting =
            new SliderSetting("Height", 1.0, 1.0, 5.0, 0.5);
    private final SliderSetting delaySetting =
            new SliderSetting("Delay (ms)", "Delay", 400, 0, 1000, 10);
    /**
     * Rise's NCPMode settings. They sit in their own dropdown and carry their own config keys
     * because their display names repeat the generic Height and the old Timer row.
     */
    private final SliderSetting ncpHeightSetting =
            new SliderSetting("Height", "NCP Height", 1.0, 1.0, 2.5, 0.1);
    private final SliderSetting ncpTimerSetting =
            new SliderSetting("Timer", "NCP Timer", 0.5, 0.1, 1.0, 0.1);
    private final BooleanSetting ncpReverseSetting =
            new BooleanSetting("Reverse", "NCP Reverse", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private double lastY = Double.NaN;
    private long lastStep;
    private boolean timerPulse;

    /** Position the NCP mode's step started at, captured before vanilla moves the body. */
    private double ncpStartX;
    private double ncpStartY;
    private double ncpStartZ;
    private boolean ncpStartCaptured;

    public Step() {
        super("Step", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(heightSetting);
        settings.add(delaySetting);
        settings.add(ncpHeightSetting);
        settings.add(ncpTimerSetting);
        settings.add(ncpReverseSetting);
        ncpHeightSetting.setGroup("NCP");
        ncpTimerSetting.setGroup("NCP");
        ncpReverseSetting.setGroup("NCP");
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

        if (timerPulse) {
            timerPulse = false;
            TimerArbiter.release("Step");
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
                handleStep(player, lastY, rise);
                lastStep = now;
            }
        }
        lastY = player.posY;
    }

    /**
     * Rise's NCPMode, split over the two player-tick phases. PreMotion is the start of the
     * tick: the step height is refreshed every tick and Reverse is applied there. The end of
     * the tick runs after vanilla has moved and stepped the body but before
     * {@code EntityPlayerSP.onUpdateWalkingPlayer} builds the movement packet, so the chain
     * leaves ahead of the packet that reports the climbed height, the order Rise's step event
     * produces.
     */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null) return;
        if (!isEnabled() || !MODE_NCP.equals(modeSetting.getValue())) return;

        boolean liquid = player.isInWater() || player.isInLava();
        if (event.phase == TickEvent.Phase.START) {
            // The chain and the rise both belong to the position this tick started at.
            ncpStartX = player.posX;
            ncpStartY = player.posY;
            ncpStartZ = player.posZ;
            ncpStartCaptured = true;

            player.stepHeight = player.onGround && !liquid
                    ? (float) ncpHeightSetting.getValue() : VANILLA_STEP;

            // Rise's Reverse: only with solid ground under the feet, and never in liquid.
            if (ncpReverseSetting.getValue() && !liquid) {
                int blocks = (int) ncpHeightSetting.getValue();
                if (!(blockAt(player.posX, player.posY - (blocks + 1.0D), player.posZ)
                        instanceof BlockAir)) {
                    for (int i = 1; i <= blocks; i++) player.motionY -= i;
                }
            }
            return;
        }

        if (!ncpStartCaptured) return;
        ncpStartCaptured = false;

        double rise = player.posY - ncpStartY;
        if (!player.onGround || liquid || rise <= VANILLA_STEP
                || rise > ncpHeightSetting.getValue() + 1.0E-3D) {
            return;
        }
        // Rise sets the timer before it sends the chain.
        pulseTimer((float) ncpTimerSetting.getValue());
        sendNcp(ncpStartX, ncpStartY, ncpStartZ, rise);
    }

    private void handleStep(EntityPlayerSP player, double y, double rise) {
        String mode = modeSetting.getValue();
        if (MODE_WATCHDOG.equals(mode)) {
            sendWatchdog(player, y, rise);
            pulseTimer(0.25D);
        } else if (MODE_VERUS.equals(mode)) {
            sendVerus(player, y, rise);
        } else if (MODE_VULCAN.equals(mode)) {
            sendVulcan(player, y, rise);
        } else if (MODE_MATRIX.equals(mode)) {
            sendMatrix(player, y, rise);
        }
    }

    /**
     * Rise's NCPMode chain: the band is chosen by the climbed distance, not by the setting,
     * and every height carries a random 1/2000th the source adds.
     */
    private void sendNcp(double x, double y, double z, double height) {
        double[] offsets;
        if (height > 2.019D) {
            offsets = new double[]{0.425D, 0.821D, 0.699D, 0.599D, 1.022D, 1.372D, 1.652D, 1.869D, 2.019D, 1.919D};
        } else if (height > 1.869D) {
            offsets = new double[]{0.425D, 0.821D, 0.699D, 0.599D, 1.022D, 1.372D, 1.652D, 1.869D};
        } else if (height > 1.5D) {
            offsets = new double[]{0.425D, 0.821D, 0.699D, 0.599D, 1.022D, 1.372D, 1.652D};
        } else if (height > 1.015D) {
            offsets = new double[]{0.42D, 0.7532D, 1.01D, 1.093D, 1.015D};
        } else if (height > 0.875D) {
            offsets = new double[]{0.42D, 0.7532D};
        } else {
            offsets = new double[]{0.39D, 0.6938D};
        }
        for (double offset : offsets) {
            send(x, y + offset + Math.random() / 2000.0D, z, false);
        }
    }

    /** Rise's WatchdogMode: the vanilla jump path up to 1.0. */
    private void sendWatchdog(EntityPlayerSP player, double y, double rise) {
        double x = player.posX;
        double z = player.posZ;
        if (rise >= 0.875D) {
            send(x, y + 0.42D, z, false);
            send(x, y + 0.75D, z, false);
            send(x, y + 1.0D, z, false);
        } else {
            send(x, y + 0.42D, z, false);
            send(x, y + rise, z, false);
        }
    }

    /** FDPClient's Verus: half-block positions marked on ground, with a matching timer. */
    private void sendVerus(EntityPlayerSP player, double y, double rise) {
        fakeJump(player);
        int halfBlocks = (int) Math.ceil(rise * 2.0D);
        double x = player.posX;
        double z = player.posZ;
        for (int i = 1; i < halfBlocks; i++) {
            send(x, y + i * 0.5D, z, true);
        }
        if (halfBlocks > 0) pulseTimer(1.0D / halfBlocks);
    }

    /** FDPClient's Vulcan: half-block offsets, all marked on ground. */
    private void sendVulcan(EntityPlayerSP player, double y, double rise) {
        fakeJump(player);
        double x = player.posX;
        double z = player.posZ;
        for (double offset = 0.5D; offset < rise; offset += 0.5D) {
            send(x, y + offset, z, true);
        }
    }

    /** Rise's MatrixMode: the half-block pair, or the two-block chain with a 0.142857 timer. */
    private void sendMatrix(EntityPlayerSP player, double y, double rise) {
        double x = player.posX;
        double z = player.posZ;
        if (rise > 1.0D) {
            send(x, y + 0.42D, z, false);
            send(x, y + 0.7531999805212D, z, false);
            send(x, y + 1.00133597911215D, z, true);
            send(x, y + 1.42133596599913D, z, false);
            send(x, y + 1.75453595963335D, z, false);
            send(x, y + 2.0026719582243D, z, false);
            pulseTimer(0.14285715D);
        } else if (rise > 0.6D) {
            send(x, y + 0.42D, z, false);
            send(x, y + 0.42D, z, true);
            pulseTimer(0.33333D);
        }
    }

    /** A ground-marked position at the player's current spot, before the offset chain. */
    private void fakeJump(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer(true));
    }

    private void send(double x, double y, double z, boolean onGround) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(
                new C03PacketPlayer.C04PacketPlayerPosition(x, y, z, onGround));
    }

    private Block blockAt(double x, double y, double z) {
        return mc.theWorld.getBlockState(new BlockPos(x, y, z)).getBlock();
    }

    private void pulseTimer(double speed) {
        if (speed >= 0.999D) return;
        TimerArbiter.request("Step", TimerArbiter.PRIORITY_STEP,
                (float) Math.max(speed, 0.1D));
        timerPulse = true;
    }

    /** Puts the step height and the timer back when the module is not running. */
    private void restore() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && player.stepHeight != VANILLA_STEP) player.stepHeight = VANILLA_STEP;
        if (timerPulse) {
            timerPulse = false;
            TimerArbiter.release("Step");
        }
        lastY = Double.NaN;
        ncpStartCaptured = false;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == ncpHeightSetting || setting == ncpTimerSetting
                || setting == ncpReverseSetting) {
            return MODE_NCP.equals(modeSetting.getValue());
        }
        // The generic Height and Delay only drive the other modes; NCP brings Rise's own
        // Height and Timer and has no step delay.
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
        timerPulse = false;
        ncpStartCaptured = false;
        TimerArbiter.release("Step");
    }

    @Override
    public void onDisable() {
        restore();
    }
}
