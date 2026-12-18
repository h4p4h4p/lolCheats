package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.util.MovementInputStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Cancels the player's momentum on the tick the movement keys are released.
 *
 * <p>The module watches the raw forward and strafe keys, not the packaged input. Another
 * module may zero or rewrite the input while the keys are still held, and that is not a
 * release. When both raw keys reach zero after a tick where at least one was held, the
 * wrapper asks for one tick of movement in the opposite direction. The next tick sees the
 * keys already at zero, so the correction never repeats.</p>
 *
 * <p>It runs above Scaffold's sneak speed but below AntiKnockback's Ground input, so the
 * correction is part of the final walk input. It is skipped on the ground when configured,
 * skipped while flying, and skipped while riding.</p>
 */
public class InstantStop extends Module {

    private static final String SOURCE = "InstantStop";

    private final BooleanSetting onlyOnGroundSetting =
            new BooleanSetting("Only on Ground", true);
    private final BooleanSetting disableWhenFlyingSetting =
            new BooleanSetting("Disable when Flying", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Raw input at the previous wrapper update, before any inversion. */
    private float previousForward;
    private float previousStrafe;

    public InstantStop() {
        super("InstantStop", Category.MOVEMENT);
        settings.add(onlyOnGroundSetting);
        settings.add(disableWhenFlyingSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player == null || event.player != mc.thePlayer) return;

        if (event.phase == TickEvent.Phase.START) {
            if (!isEnabled() || mc.currentScreen != null
                    || event.player.isDead || event.player.isSpectator()) {
                MovementInputStack.uninstall(SOURCE);
                reset();
                return;
            }
            MovementInputStack.install(SOURCE, MovementInputStack.PRIORITY_INSTANT_STOP,
                    InstantStopInput::new);
            return;
        }

        // The wrapper only has to live for the player update that samples the keys.
        MovementInputStack.uninstall(SOURCE);
    }

    private void reset() {
        previousForward = 0.0F;
        previousStrafe = 0.0F;
    }

    private final class InstantStopInput extends MovementInput {

        private final MovementInput delegate;

        private InstantStopInput(MovementInput delegate) {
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
            if (player == null || player.isDead || player.isSpectator() || player.isRiding()) {
                reset();
                return;
            }
            if (onlyOnGroundSetting.getValue() && !player.onGround
                    || disableWhenFlyingSetting.getValue() && player.capabilities.isFlying) {
                rememberRawInput();
                return;
            }

            float rawForward = rawForward();
            float rawStrafe = rawStrafe();
            if (rawForward == 0.0F && rawStrafe == 0.0F
                    && (previousForward != 0.0F || previousStrafe != 0.0F)) {
                // One tick against the old direction removes the leftover motion.
                moveForward = -Math.signum(previousForward);
                moveStrafe = -Math.signum(previousStrafe);
            }
            previousForward = rawForward;
            previousStrafe = rawStrafe;
        }

        /** Bars and liquids still remember the keys, but the ground gate owns the stop. */
        private void rememberRawInput() {
            previousForward = rawForward();
            previousStrafe = rawStrafe();
        }
    }

    /** Forward is positive, back is negative. */
    private float rawForward() {
        if (mc.gameSettings == null) return 0.0F;
        float forward = 0.0F;
        if (mc.gameSettings.keyBindForward.isKeyDown()) forward += 1.0F;
        if (mc.gameSettings.keyBindBack.isKeyDown()) forward -= 1.0F;
        return forward;
    }

    /** Left is positive, right is negative, matching MovementInput. */
    private float rawStrafe() {
        if (mc.gameSettings == null) return 0.0F;
        float strafe = 0.0F;
        if (mc.gameSettings.keyBindLeft.isKeyDown()) strafe += 1.0F;
        if (mc.gameSettings.keyBindRight.isKeyDown()) strafe -= 1.0F;
        return strafe;
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        MovementInputStack.uninstall(SOURCE);
        reset();
    }
}
