package com.potassium.module.scaffold;

import com.potassium.module.Scaffold;
import com.potassium.util.MovementInputStack;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;

import org.lwjgl.input.Keyboard;

import java.util.Random;

/**
 * OpenAdjust's {@code SafeWalkHelper}: while the predictor says the next block is close, the
 * sneak key is pressed so the walk slows over the edge, and released a few ticks after the
 * space under the feet is filled again.
 */
public final class SafeWalk {

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final Random RANDOM = new Random();
    /** Vanilla multiplies the movement input by this while the sneak key is down. */
    private static final double VANILLA_SNEAK_SLOWDOWN = 0.3D;

    private final Scaffold module;

    int unsneakTicks;
    boolean sneaking;

    public SafeWalk(Scaffold module) {
        this.module = module;
    }

    public void update(Integer ground) {
        // The stack drops its layers at every tick start, so a key that is still held through
        // the release delay puts the sneak-speed wrapper back for this tick's player update.
        if (sneaking) installSneakSpeed();
        if (ground == null) {
            stopSneak();
            return;
        }
        ScaffoldSettings settings = module.getOptions();
        int delay = (int) Math.round(settings.getEarlySneak());
        if (delay >= 1) delay = jitter(delay);
        if (!settings.isSafeWalkSneak()) {
            stopSneak();
            return;
        }
        if (ground + 1 > delay) {
            stopSneak();
            return;
        }
        BlockPos below = new BlockPos(mc.thePlayer.posX, mc.thePlayer.posY - 2.0D, mc.thePlayer.posZ);
        Block block = mc.theWorld.getBlockState(below).getBlock();
        if (block.getMaterial().isReplaceable()) {
            startSneak();
        }
    }

    /** Presses the sneak key and arms the release countdown. */
    public void startSneak() {
        if (unsneakTicks == 0) {
            int delay = (int) Math.round(module.getOptions().getUnsneakDelay());
            unsneakTicks = delay < 1 ? 0 : jitter(delay);
        }
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        if (key > 0 && key < 256) KeyBinding.setKeyBindState(key, true);
        sneaking = true;
        installSneakSpeed();
    }

    /** Counts the release delay down and gives the sneak key back when it is over. */
    private void stopSneak() {
        if (!sneaking) return;
        if (unsneakTicks != 0) {
            unsneakTicks--;
            return;
        }
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        if (key > 0 && key < 256) KeyBinding.setKeyBindState(key, Keyboard.isKeyDown(key));
        sneaking = false;
        MovementInputStack.uninstall("Scaffold");
    }

    /**
     * Sneak Speed replaces vanilla's 0.3 movement multiplier while the module holds the sneak
     * key: the wrapper divides the 0.3 back out and applies the configured fraction. The stack
     * drops every layer at the tick start, so the wrapper lives for the player update of the
     * tick whose keys it scales and never into the next tick.
     */
    private void installSneakSpeed() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || player.movementInput == null) return;
        Scaffold module = this.module;
        MovementInputStack.install("Scaffold", MovementInputStack.PRIORITY_SNEAK_SPEED,
                inner -> new SneakSpeedInput(inner, module));
    }

    public void reset() {
        unsneakTicks = 0;
        stopSneak();
        sneaking = false;
        unsneakTicks = 0;
    }

    private static final class SneakSpeedInput extends MovementInput {

        private final MovementInput delegate;
        private final Scaffold module;

        private SneakSpeedInput(MovementInput delegate, Scaffold module) {
            this.delegate = delegate;
            this.module = module;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;
            if (!sneak) return;

            float scale = (float) (module.getOptions().getSneakSpeed()
                    / VANILLA_SNEAK_SLOWDOWN);
            moveForward *= scale;
            moveStrafe *= scale;
        }
    }

    private static int jitter(int delay) {
        if (RANDOM.nextBoolean()) return delay + (RANDOM.nextBoolean() ? 1 : 0);
        return delay;
    }
}
