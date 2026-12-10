package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.block.BlockAir;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.BlockPos;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

/**
 * Rise's {@code LegitScaffold} ghost module: an edge-sneak helper, not a block placer.
 *
 * <p>On every player tick it checks the block directly under the feet. If that block is air
 * while the player is on the ground, the sneak key is pressed; vanilla then sends its normal
 * C0B toggle and applies the sneak slowdown, lowered pose and edge clamp. Once the player is
 * back over solid ground the key is held for the configured delay, jittered by +/-5%, and then
 * handed back to the physical key state. While airborne neither branch runs, so an edge sneak
 * carries through a jump until the player lands.</p>
 *
 * <p>No packets, placements or rotations are produced by the module itself. It only drives
 * the same sneak key a player would hold.</p>
 */
public class LegitScaffold extends Module {

    private final SliderSetting delaySetting = new SliderSetting("Delay", 50.0D, 0.0D, 200.0D, 10.0D);
    private final BooleanSetting blocksOnlySetting = new BooleanSetting("Blocks Only", true);
    private final BooleanSetting directionalCheckSetting = new BooleanSetting("Directional Check", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Time the release delay is measured from; reset when the player steps back onto a block. */
    private long releaseStartMs;
    /** True while a forced sneak is waiting for its release delay. */
    private boolean wasOverBlock;
    /** True only while this module owns the pressed sneak key. */
    private boolean autoSneaking;

    public LegitScaffold() {
        super("LegitScaffold", Category.MOVEMENT);
        settings.add(delaySetting);
        settings.add(blocksOnlySetting);
        settings.add(directionalCheckSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null) return;

        // A screen pauses the player update, and a key left pressed there would stay down.
        if (mc.currentScreen != null) {
            releaseSneak();
            return;
        }

        if (!shouldAssist(player)) {
            releaseSneak();
            return;
        }

        long now = System.currentTimeMillis();
        BlockPos below = new BlockPos(player.posX, player.posY - 1.0D, player.posZ);
        boolean overAir = mc.theWorld.getBlockState(below).getBlock() instanceof BlockAir;

        if (overAir && player.onGround) {
            forceSneak();
            wasOverBlock = true;
        } else if (player.onGround) {
            // The first ground tick after an edge arms the release timer. The delay is
            // jittered per check exactly like Rise's delay * (0.95 + random * 0.1).
            if (wasOverBlock) {
                releaseStartMs = now;
                wasOverBlock = false;
            }
            long delay = (long) (delaySetting.getValue() * (Math.random() * 0.1D + 0.95D));
            if (now - releaseStartMs >= delay) {
                releaseSneak();
            }
        }
        // Airborne ticks keep the current key state, so a sneak started at the edge carries
        // through a jump until the player lands.
    }

    /**
     * Rise's gate, with the same operator precedence: Blocks Only off always assists; with
     * Blocks Only on, Directional Check off assists while a block is held, and a negative
     * moveForward assists regardless of the held item.
     */
    private boolean shouldAssist(EntityPlayerSP player) {
        if (!blocksOnlySetting.getValue()) return true;

        boolean holdingBlock = player.getHeldItem() != null
                && player.getHeldItem().getItem() instanceof ItemBlock;
        return (holdingBlock && !directionalCheckSetting.getValue()) || player.moveForward < 0.0F;
    }

    private void forceSneak() {
        autoSneaking = true;
        setSneak(true);
    }

    /**
     * Gives the sneak key back to the player. A physical hold is always preserved, and a key
     * this module never pressed is left alone so another module's sneak is not cancelled.
     */
    private void releaseSneak() {
        if (!autoSneaking) return;
        autoSneaking = false;
        setSneak(isSneakKeyDown());
    }

    private void setSneak(boolean pressed) {
        int key = mc.gameSettings == null ? 0 : mc.gameSettings.keyBindSneak.getKeyCode();
        if (key > 0) KeyBinding.setKeyBindState(key, pressed);
    }

    private boolean isSneakKeyDown() {
        int key = mc.gameSettings == null ? 0 : mc.gameSettings.keyBindSneak.getKeyCode();
        return key > 0 && Keyboard.isKeyDown(key);
    }

    @Override
    public void onEnable() {
        wasOverBlock = false;
        releaseStartMs = System.currentTimeMillis();
    }

    @Override
    public void onDisable() {
        releaseSneak();
        wasOverBlock = false;
    }
}
