package com.potassium.module;

import com.potassium.settings.ModeSetting;
import com.potassium.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.util.Timer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/**
 * Augustus's Step: raises the client's step height and, on the NCP mode, tells the server about
 * the climb with the same intermediate position packets Augustus sends so the jump over 0.6 is
 * not read as a single impossible vertical move.
 *
 * <p>NoCheatPlus allows 0.6 from ground to ground ({@code sfStepHeight}) and measures anything
 * above it against the survival-fly envelope; the intermediate C04 heights give its
 * vertical-distance accounting a legal path. The timer pulse covers the extra packets, the way
 * Augustus's Vanilla and NCPPacket modes do.</p>
 */
public class Step extends Module {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_NCP = "NCP";

    private static final float VANILLA_STEP = 0.6F;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_VANILLA, MODE_NCP}, 0);
    private final SliderSetting heightSetting =
            new SliderSetting("Height", 1.0, 1.0, 5.0, 0.5);
    private final SliderSetting delaySetting =
            new SliderSetting("Delay", 400, 0, 1000, 10);
    private final SliderSetting timerSetting =
            new SliderSetting("Timer", 0.3, 0.05, 1.0, 0.05);

    private final Minecraft mc = Minecraft.getMinecraft();
    private Timer clientTimer;
    private double lastY = Double.NaN;
    private long lastStep;
    private boolean timerPulse;

    public Step() {
        super("Step", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(heightSetting);
        settings.add(delaySetting);
        settings.add(timerSetting);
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
            setTimerSpeed(1.0F);
        }

        long now = System.currentTimeMillis();
        boolean ready = now - lastStep >= (long) delaySetting.getValue();
        player.stepHeight = ready ? (float) heightSetting.getValue() : VANILLA_STEP;

        if (!Double.isNaN(lastY) && player.onGround) {
            double rise = player.posY - lastY;
            if (rise > VANILLA_STEP && rise <= heightSetting.getValue() + 1.0E-3D) {
                if (MODE_NCP.equals(modeSetting.getValue())) sendStepPackets(player, lastY, rise);
                if (timerSetting.getValue() != 1.0D) pulseTimer(rise);
                lastStep = now;
            }
        }
        lastY = player.posY;
    }

    /** Augustus's NCPPacket heights, copied branch for branch. */
    private void sendStepPackets(EntityPlayerSP player, double y, double height) {
        if (mc.getNetHandler() == null) return;
        double x = player.posX;
        double z = player.posZ;
        if (height == 1.0D) {
            send(x, y + 0.42D, z);
            send(x, y + 0.75D, z);
        } else if (height < 0.65D) {
            send(x, y + 0.35D, z);
        } else if (height < 0.76D) {
            send(x, y + 0.42D, z);
        } else if (height < 0.878D) {
            send(x, y + 0.42D, z);
            send(x, y + 0.73D, z);
        } else if (height < 1.26D) {
            send(x, y + 0.425D, z);
            send(x, y + 0.779D, z);
            send(x, y + 1.06D, z);
        } else if (height < 1.6D) {
            send(x, y + 0.425D, z);
            send(x, y + 0.779D, z);
            send(x, y + 1.0538D, z);
            send(x, y + 1.265D, z);
            send(x, y + 1.3D, z);
            send(x, y + 1.25D, z);
        } else if (height < 2.1D) {
            send(x, y + 0.425D, z);
            send(x, y + 0.82D, z);
            send(x, y + 0.7D, z);
            send(x, y + 0.595D, z);
            send(x, y + 1.01D, z);
            send(x, y + 1.37D, z);
            send(x, y + 1.657D, z);
            send(x, y + 1.87D, z);
        }
    }

    private void send(double x, double y, double z) {
        mc.getNetHandler().addToSendQueue(
                new C03PacketPlayer.C04PacketPlayerPosition(x, y, z, false));
    }

    /** Augustus scales the timer by how many packets the step needed. */
    private void pulseTimer(double height) {
        double timer = timerSetting.getValue();
        int counter = height == 1.0D ? 2
                : height < 0.65D ? 2
                : height < 0.76D ? 2
                : height < 0.878D ? 3
                : height < 1.26D ? 4
                : height < 1.6D ? 7
                : height < 2.1D ? 10 : 2;
        double speed = height == 1.0D ? timer : timer * 3.43333D / counter;
        setTimerSpeed((float) Math.max(speed, 0.1D));
        timerPulse = true;
    }

    private void setTimerSpeed(float speed) {
        if (clientTimer == null) {
            try {
                clientTimer = ReflectionHelper.getPrivateValue(Minecraft.class, mc,
                        "timer", "field_71428_T");
            } catch (Throwable ignored) {
                return;
            }
        }
        if (clientTimer != null) clientTimer.timerSpeed = speed;
    }

    /** Puts the step height and the timer back when the module is not running. */
    private void restore() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && player.stepHeight != VANILLA_STEP) player.stepHeight = VANILLA_STEP;
        if (timerPulse) {
            timerPulse = false;
            setTimerSpeed(1.0F);
        }
        lastY = Double.NaN;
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
    }

    @Override
    public void onDisable() {
        restore();
    }
}
