package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.TimerArbiter;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Blocks;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Speeds up ladder climbing, ported from OpenAugustus FastLadder.
 *
 * <p>Motion, Verus and Vulcan write the same end-of-tick motion the source's ladder hook
 * writes; the next tick's movement carries it in the normal position packet. Position adds its
 * step directly. The Timer setting claims the shared timer only while climbing, and Stop On End
 * gives the small upward boost when the player leaves a climbable block.</p>
 */
public class FastLadder extends Module {

    public static final String MODE_MOTION = "Motion";
    public static final String MODE_POSITION = "Position";
    public static final String MODE_VERUS = "Verus";
    public static final String MODE_VULCAN = "Vulcan";

    private static final String SOURCE = "FastLadder";
    private static final double GRAVITY = 0.08D;
    private static final double DRAG = 0.98D;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_MOTION, MODE_POSITION, MODE_VERUS, MODE_VULCAN}, 0);
    private final SliderSetting timerSetting =
            new SliderSetting("Timer", "Timer", 1.0D, 0.1D, 2.0D, 0.05D);
    private final BooleanSetting stopOnEndSetting =
            new BooleanSetting("Stop On End", "StopOnEnd", true);
    private final BooleanSetting vinesSetting =
            new BooleanSetting("Vines", "Vines", true);
    private final SliderSetting motionYSetting =
            new SliderSetting("Motion Y", "Motion.MotionY", 0.4D, 0.2D, 2.0D, 0.05D);
    private final SliderSetting motionTickDelaySetting =
            new SliderSetting("Tick Delay", "Motion.TickDelay", 0, 0, 20, 1);
    private final SliderSetting positionSpeedSetting =
            new SliderSetting("Speed", "Position.Speed", 0.4D, 0.2D, 2.0D, 0.05D);
    private final SliderSetting positionTickDelaySetting =
            new SliderSetting("Tick Delay", "Position.TickDelay", 0, 0, 20, 1);
    private final SliderSetting verusMotionYSetting =
            new SliderSetting("Motion Y", "Verus.MotionY", 0.5D, 0.2D, 2.0D, 0.05D);
    private final SliderSetting vulcanMotionYSetting =
            new SliderSetting("Motion Y", "Vulcan.MotionY", 5.0D, 0.2D, 10.0D, 0.1D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean wasOnClimbable;
    private boolean timerActive;

    public FastLadder() {
        super(SOURCE, Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(timerSetting);
        settings.add(stopOnEndSetting);
        settings.add(vinesSetting);
        settings.add(motionYSetting);
        settings.add(motionTickDelaySetting);
        settings.add(positionSpeedSetting);
        settings.add(positionTickDelaySetting);
        settings.add(verusMotionYSetting);
        settings.add(vulcanMotionYSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == modeSetting || setting == timerSetting
                || setting == stopOnEndSetting || setting == vinesSetting) {
            return true;
        }
        String mode = modeSetting.getValue();
        if (MODE_MOTION.equals(mode)) {
            return setting == motionYSetting || setting == motionTickDelaySetting;
        }
        if (MODE_POSITION.equals(mode)) {
            return setting == positionSpeedSetting || setting == positionTickDelaySetting;
        }
        if (MODE_VERUS.equals(mode)) return setting == verusMotionYSetting;
        if (MODE_VULCAN.equals(mode)) return setting == vulcanMotionYSetting;
        return false;
    }

    @Override
    public String getTag() {
        return modeSetting.getValue();
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player == null
                || event.player != mc.thePlayer) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null
                || player.isDead || player.isSpectator()) {
            releaseTimer();
            wasOnClimbable = false;
            return;
        }

        boolean onClimbable = isOnClimbable(player);
        if (stopOnEndSetting.getValue() && wasOnClimbable && !onClimbable) {
            player.motionY = 0.2D;
        }

        boolean climbing = onClimbable && player.isCollidedHorizontally;
        if (climbing && Math.abs(timerSetting.getValue() - 1.0D) > 1.0E-4D) {
            TimerArbiter.request(SOURCE, TimerArbiter.PRIORITY_FAST_LADDER,
                    (float) Math.max(0.1D, timerSetting.getValue()));
            timerActive = true;
        } else if (timerActive) {
            releaseTimer();
        }

        if (climbing) {
            String mode = modeSetting.getValue();
            if (MODE_MOTION.equals(mode)) {
                if (onDelayTick(player, motionTickDelaySetting)) {
                    applyMotion(player, motionYSetting.getValue());
                }
            } else if (MODE_POSITION.equals(mode)) {
                if (onDelayTick(player, positionTickDelaySetting)) {
                    double stepY = player.posY + (float) positionSpeedSetting.getValue();
                    if (mc.getNetHandler() != null) {
                        mc.getNetHandler().addToSendQueue(
                                new C03PacketPlayer.C06PacketPlayerPosLook(player.posX, stepY,
                                        player.posZ, player.rotationYaw, player.rotationPitch,
                                        false));
                    }
                    player.setPosition(player.posX, stepY, player.posZ);
                }
            } else if (MODE_VERUS.equals(mode)) {
                if (player.ticksExisted % 3 != 0) {
                    applyMotion(player, verusMotionYSetting.getValue());
                }
            } else if (MODE_VULCAN.equals(mode)) {
                applyVulcan(player);
            }
        }

        wasOnClimbable = onClimbable;
    }

    private boolean onDelayTick(EntityPlayerSP player, SliderSetting delaySetting) {
        int delay = Math.max(0, (int) Math.round(delaySetting.getValue()));
        return player.ticksExisted % (delay + 1) == 0;
    }

    /** Writes the motion the source's post-move ladder hook would leave for the next tick. */
    private static void applyMotion(EntityPlayerSP player, double assignedMotionY) {
        player.motionY = (assignedMotionY - GRAVITY) * DRAG;
    }

    private void applyVulcan(EntityPlayerSP player) {
        double limit = vulcanMotionYSetting.getValue();
        double result = 0.0D;
        for (double offset = limit % 1.0D; offset <= limit; result = offset++) {
            if (!isClimbableAtYOffset(player, offset)) {
                if (!isClimbableAtYOffset(player, offset - 1.0D)) break;
            }
        }
        if (result > 0.0D) applyMotion(player, result);
        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(
                    C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK,
                    new BlockPos(player.posX, player.posY + 1.0D, player.posZ),
                    EnumFacing.DOWN));
        }
    }

    private boolean isOnClimbable(EntityPlayerSP player) {
        if (player == null || mc.theWorld == null || player.isSpectator()) return false;
        return isClimbableAtYOffset(player, 0.0D);
    }

    private boolean isClimbableAtYOffset(EntityPlayerSP player, double offset) {
        if (player == null || mc.theWorld == null) return false;
        int x = MathHelper.floor_double(player.posX);
        int y = MathHelper.floor_double(player.getEntityBoundingBox().minY + offset);
        int z = MathHelper.floor_double(player.posZ);
        Block block = mc.theWorld.getBlockState(new BlockPos(x, y, z)).getBlock();
        return block == Blocks.ladder || (vinesSetting.getValue() && block == Blocks.vine);
    }

    private void releaseTimer() {
        if (!timerActive) return;
        timerActive = false;
        TimerArbiter.release(SOURCE);
    }

    @Override
    public void onEnable() {
        wasOnClimbable = false;
        timerActive = false;
        TimerArbiter.release(SOURCE);
    }

    @Override
    public void onDisable() {
        wasOnClimbable = false;
        releaseTimer();
    }
}
