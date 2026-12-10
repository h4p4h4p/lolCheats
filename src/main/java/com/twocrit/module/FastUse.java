package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.TimerArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemBucketMilk;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * LiquidBounce's FastUse for 1.8.9.
 *
 * <p>Food, milk and potions are finished early by sending the movement packets the server uses
 * to advance item use, then stopping the use. The modes differ in how aggressive that is:
 * Instant sends the full burst at once, NCP waits until the item has been used for a moment,
 * AAC only speeds up the client timer, and Custom exposes the burst interval, packet count and
 * timer. NoMove zeroes the movement input while a consumable is in use.</p>
 */
public class FastUse extends Module {

    public static final String MODE_INSTANT = "Instant";
    public static final String MODE_NCP = "NCP";
    public static final String MODE_AAC = "AAC";
    public static final String MODE_CUSTOM = "Custom";

    private static final int INSTANT_PACKETS = 35;
    private static final int NCP_PACKETS = 20;
    private static final int NCP_MIN_USE_TICKS = 14;
    private static final float AAC_TIMER = 1.22F;
    private static final int NO_MOVE_PRIORITY = 390;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_INSTANT, MODE_NCP, MODE_AAC, MODE_CUSTOM}, 1);
    private final SliderSetting customDelaySetting =
            new SliderSetting("Custom Delay (ms)", "Custom Delay", 0.0D, 0.0D, 300.0D, 10.0D);
    private final SliderSetting customPacketsSetting =
            new SliderSetting("Custom Packets", 2.0D, 1.0D, 35.0D, 1.0D);
    private final SliderSetting customTimerSetting =
            new SliderSetting("Custom Timer", 1.1D, 0.5D, 2.0D, 0.05D);
    private final BooleanSetting noMoveSetting =
            new BooleanSetting("No Move", "NoMove", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean timerActive;
    private long lastCustomBurst;

    public FastUse() {
        super("FastUse", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(customDelaySetting);
        settings.add(customPacketsSetting);
        settings.add(customTimerSetting);
        settings.add(noMoveSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == customDelaySetting || setting == customPacketsSetting
                || setting == customTimerSetting) {
            return MODE_CUSTOM.equals(modeSetting.getValue());
        }
        return super.isSettingVisible(setting);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null
                || mc.getNetHandler() == null) {
            reset();
            return;
        }

        if (!isConsuming(player)) {
            reset();
            return;
        }

        maintainNoMove();

        String mode = modeSetting.getValue();
        if (!MODE_AAC.equals(mode) && !MODE_CUSTOM.equals(mode)) {
            // A previous tick may have held the timer; this mode does not use it.
            resetTimer();
        }
        if (MODE_INSTANT.equals(mode)) {
            sendBurst(player, INSTANT_PACKETS);
            stopUsing(player);
        } else if (MODE_NCP.equals(mode)) {
            if (player.getItemInUseDuration() > NCP_MIN_USE_TICKS) {
                sendBurst(player, NCP_PACKETS);
                stopUsing(player);
            }
        } else if (MODE_AAC.equals(mode)) {
            setTimer(AAC_TIMER);
        } else if (MODE_CUSTOM.equals(mode)) {
            setTimer((float) customTimerSetting.getValue());
            long now = System.currentTimeMillis();
            if (now - lastCustomBurst >= (long) customDelaySetting.getValue()) {
                sendBurst(player, Math.max(1, Math.min(35,
                        (int) Math.round(customPacketsSetting.getValue()))));
                lastCustomBurst = now;
            }
        }
        // The timer is only left accelerated while the item is actually being used;
        // reset() restores it on the next tick after the use ends.
    }

    private boolean isConsuming(EntityPlayerSP player) {
        if (!player.isUsingItem()) return false;
        ItemStack using = player.getItemInUse();
        if (using == null) return false;
        return using.getItem() instanceof ItemFood
                || using.getItem() instanceof ItemBucketMilk
                || using.getItem() instanceof ItemPotion;
    }

    private void sendBurst(EntityPlayerSP player, int packets) {
        // The server advances use through the movement stream, so the burst has to look like
        // ordinary on-ground packets rather than one tall packet.
        for (int i = 0; i < packets; i++) {
            PacketBus.send(new C03PacketPlayer(player.onGround));
        }
    }

    private void stopUsing(EntityPlayerSP player) {
        mc.playerController.onStoppedUsingItem(player);
    }

    private void maintainNoMove() {
        if (!noMoveSetting.getValue()) {
            MovementInputStack.uninstall("FastUse");
            return;
        }
        MovementInputStack.install("FastUse", NO_MOVE_PRIORITY,
                inner -> new NoMoveInput(inner));
    }

    private void setTimer(float speed) {
        TimerArbiter.request("FastUse", TimerArbiter.PRIORITY_FAST_USE, speed);
        timerActive = true;
    }

    private void reset() {
        resetTimer();
        lastCustomBurst = 0L;
        MovementInputStack.uninstall("FastUse");
    }

    private void resetTimer() {
        if (!timerActive) return;
        timerActive = false;
        TimerArbiter.release("FastUse");
    }

    @Override
    public String getTag() {
        return modeSetting.getValue();
    }

    @Override
    public void onEnable() {
        timerActive = false;
        TimerArbiter.release("FastUse");
        lastCustomBurst = 0L;
    }

    @Override
    public void onDisable() {
        resetTimer();
        lastCustomBurst = 0L;
        MovementInputStack.uninstall("FastUse");
    }

    /** Cancels the walk while a consumable is in use; the delegate is still sampled first. */
    private static final class NoMoveInput extends MovementInput {

        private final MovementInput delegate;

        private NoMoveInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = 0.0F;
            moveStrafe = 0.0F;
            jump = false;
            sneak = delegate.sneak;
        }
    }
}
