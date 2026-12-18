package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.util.MovementInputStack;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * Jumps without delay under a full block two blocks above the feet, ported from OpenAugustus
 * HeadHitter.
 *
 * <p>A movement-input layer raises the jump flag while the conditions pass and clears the
 * jump cooldown, so landing under a ceiling starts the next jump at once. The last grounded Y
 * stands in for the source's patched lastGroundY field.</p>
 */
public class HeadHitter extends Module {

    private static final String SOURCE = "HeadHitter";

    private final BooleanSetting onlyWhileMovingSetting =
            new BooleanSetting("Only While Moving", "OnlyWhileMoving", true);
    private final BooleanSetting onlyWhileJumpingSetting =
            new BooleanSetting("Only While Jumping", "OnlyWhileJumping", true);
    private final BooleanSetting notWhileSneakingSetting =
            new BooleanSetting("Not While Sneaking", "NotWhileSneaking", true);
    private final BooleanSetting notWhileScaffoldSetting =
            new BooleanSetting("Not While Scaffold", "NotWhileScaffold", false);
    private final BooleanSetting inInventorySetting =
            new BooleanSetting("In Inventory", "InInventory", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private double lastGroundY;
    private Field jumpTicksField;
    private boolean jumpTicksFailed;

    public HeadHitter() {
        super(SOURCE, Category.MOVEMENT);
        settings.add(onlyWhileMovingSetting);
        settings.add(onlyWhileJumpingSetting);
        settings.add(notWhileSneakingSetting);
        settings.add(notWhileScaffoldSetting);
        settings.add(inInventorySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || event.player == null
                || event.player != mc.thePlayer) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null
                || player.isDead || player.isSpectator()) {
            MovementInputStack.uninstall(SOURCE);
            return;
        }
        if (player.onGround) lastGroundY = player.posY;
        if (mc.currentScreen == null || inInventorySetting.getValue()) {
            MovementInputStack.install(SOURCE, MovementInputStack.PRIORITY_HEAD_HITTER,
                    HeadHitterInput::new);
        } else {
            MovementInputStack.uninstall(SOURCE);
        }
    }

    @SubscribeEvent
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player == null
                || event.player != mc.thePlayer) {
            return;
        }
        MovementInputStack.uninstall(SOURCE);
    }

    private boolean shouldHeadHit(EntityPlayerSP player, float forward, float strafe) {
        if (player == null || mc.theWorld == null || player.isDead || player.isSpectator()
                || player.isRiding() || player.capabilities.isFlying) {
            return false;
        }
        if (mc.currentScreen != null && !inInventorySetting.getValue()) return false;
        if (notWhileScaffoldSetting.getValue() && scaffoldEnabled()) return false;
        if (notWhileSneakingSetting.getValue()
                && mc.gameSettings.keyBindSneak.isKeyDown()) {
            return false;
        }
        if (onlyWhileJumpingSetting.getValue()
                && !mc.gameSettings.keyBindJump.isKeyDown()) {
            return false;
        }
        if (onlyWhileMovingSetting.getValue() && forward == 0.0F && strafe == 0.0F) {
            return false;
        }
        BlockPos pos = new BlockPos(player.posX, lastGroundY + 2.0D, player.posZ);
        Block block = mc.theWorld.getBlockState(pos).getBlock();
        return block.isFullBlock();
    }

    private boolean scaffoldEnabled() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return false;
        Module scaffold = TwoCrit.INSTANCE.moduleManager.getModule("Scaffold");
        return scaffold != null && scaffold.isEnabled();
    }

    private void resetJumpTicks(EntityPlayerSP player) {
        if (jumpTicksFailed) return;
        if (jumpTicksField == null) {
            try {
                jumpTicksField = ReflectionHelper.findField(EntityLivingBase.class,
                        "jumpTicks", "field_70773_bE");
                jumpTicksField.setAccessible(true);
            } catch (Throwable missing) {
                jumpTicksFailed = true;
                return;
            }
        }
        try {
            jumpTicksField.setInt(player, 0);
        } catch (Throwable ignored) {
            jumpTicksFailed = true;
        }
    }

    @Override
    public void onEnable() {
        jumpTicksFailed = false;
        EntityPlayerSP player = mc.thePlayer;
        lastGroundY = player == null ? 0.0D : player.posY;
    }

    @Override
    public void onDisable() {
        MovementInputStack.uninstall(SOURCE);
    }

    private final class HeadHitterInput extends MovementInput {

        private final MovementInput delegate;

        private HeadHitterInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;

            EntityPlayerSP player = mc.thePlayer;
            if (player != null && shouldHeadHit(player, moveForward, moveStrafe)) {
                if (!jump) jump = true;
                resetJumpTicks(player);
            }
        }
    }
}
