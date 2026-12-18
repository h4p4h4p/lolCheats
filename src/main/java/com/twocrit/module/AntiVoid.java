package com.twocrit.module;

import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.FallDistanceTracker;
import com.twocrit.util.MovementBurst;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.PacketHoldCoordinator.Direction;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Catches a long fall before it becomes a void death.
 *
 * <p>Flag deliberately sends a movement the server cannot accept. Vanilla's moved-too-quickly
 * handler answers with S08PacketPlayerPosLook, putting the player back at its last accepted
 * position, which is the ledge the fall started from.</p>
 *
 * <p>Blink holds outgoing movement while there is no landing inside the configured distance.
 * The server keeps its last position at the edge, so cancelling the held movement and restoring
 * the last ground position puts the client back where the server still believes it is.</p>
 *
 * <p>TPBack holds nothing. When a void fall passes the configured distance, it moves the client
 * straight back to the last position where the player was standing on ground. The return goes
 * to the server as one-block steps, because a single move of more than ten blocks is rejected.</p>
 */
public class AntiVoid extends Module implements PacketHoldCoordinator.Holder {

    public static final String MODE_FLAG = "Flag";
    public static final String MODE_BLINK = "Blink";
    public static final String MODE_TPBACK = "TPBack";

    // Vanilla rejects a movement whose squared distance exceeds 100, then sends a setback.
    private static final double FLAG_DISTANCE = 101.0D;
    private static final int BLINK_HOLD_TICKS = 10;
    /** Ticks without the correction a flag relies on before the flag is sent again. */
    private static final int FLAG_RETRY_TICKS = 20;
    private static final double POSITION_EPSILON_SQ = 1.0E-8D;

    // The void check reads the world under the player from 3 to 60 blocks down. A fall with
    // nothing solid or liquid anywhere in that window is going somewhere no ledge will catch
    // it, which is the only time a rescue cannot yank the player out of a fall they survive.
    private static final int VOID_SCAN_NEAR = 3;
    private static final int VOID_SCAN_FAR = 60;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_FLAG, MODE_BLINK, MODE_TPBACK}, 0);
    private final SliderSetting maxFallDistanceSetting = new SliderSetting("Max Fall Distance",
            3.0D, 1.0D, 30.0D, 0.5D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Object queueLock = new Object();
    private final Deque<Packet> queuedMovement = new ArrayDeque<>();

    private WorldClient lastWorld;

    private volatile boolean blinkActive;
    private int blinkTicks;
    private int blinkCooldownTicks;
    private volatile boolean serverCorrection;
    private boolean flagSent;
    private int flagTicks;
    private String lastMode;

    private boolean safeSet;
    private double safeX;
    private double safeY;
    private double safeZ;

    public AntiVoid() {
        super("AntiVoid", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(maxFallDistanceSetting);
        PacketHoldCoordinator.register("AntiVoid", Direction.OUTBOUND, 120, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_FLAG : mode;
    }

    @Override
    public String getTag() {
        return mode();
    }

    @Override
    public boolean holds(Direction direction) {
        return direction == Direction.OUTBOUND && isEnabled()
                && MODE_BLINK.equals(mode()) && blinkActive;
    }

    @Override
    public boolean hold(Direction direction, Packet packet) {
        if (direction != Direction.OUTBOUND || !isEnabled()
                || !MODE_BLINK.equals(mode()) || !blinkActive) return false;
        if (!(packet instanceof C03PacketPlayer)) return false;
        synchronized (queueLock) {
            queuedMovement.add(packet);
        }
        return true;
    }

    @Override
    public void observe(Direction direction, Packet packet) {
        if (direction == Direction.INBOUND && blinkActive
                && packet instanceof S08PacketPlayerPosLook) {
            serverCorrection = true;
        }
    }

    @Override
    public void flush() {
        // These positions were deliberately withheld from the server; releasing them after the
        // rescue would send stale movement, so a flush drops them, exactly like the old handler.
        discard();
    }

    @Override
    public void discard() {
        synchronized (queueLock) {
            queuedMovement.clear();
        }
    }

    @Override
    public void reset() {
        discard();
        blinkActive = false;
        blinkTicks = 0;
        serverCorrection = false;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            resetAll();
            lastWorld = null;
            return;
        }

        if (mc.theWorld != lastWorld) {
            resetAll();
            lastWorld = mc.theWorld;
            if (player.onGround) saveSafePosition(player);
            return;
        }

        if (player.isDead || player.getHealth() <= 0.0F) {
            resetAll();
            return;
        }

        // Water, lava, ladders, vehicles and creative flight all provide their own safety.
        if (player.capabilities.isFlying || player.isRiding()
                || player.isInWater() || player.isInLava() || player.isOnLadder()) {
            if (blinkActive) discardBlink();
            flagSent = false;
            if (player.onGround) saveSafePosition(player);
            return;
        }

        if (player.onGround) {
            if (blinkActive) discardBlink();
            saveSafePosition(player);
            flagSent = false;
            blinkCooldownTicks = 0;
            return;
        }

        String activeMode = mode();
        if (!activeMode.equals(lastMode)) {
            // Do not let a held blink survive a switch to Flag, or a pending flag suppress Blink.
            if (blinkActive) discardBlink();
            flagSent = false;
            blinkCooldownTicks = 0;
            lastMode = activeMode;
        }

        if (MODE_BLINK.equals(activeMode)) {
            tickBlink(player);
        } else if (MODE_TPBACK.equals(activeMode)) {
            tickTPBack(player);
        } else {
            tickFlag(player);
        }
    }

    private void tickTPBack(EntityPlayerSP player) {
        if (!safeSet) return;
        if (FallDistanceTracker.getDistance() < maxFallDistanceSetting.getValue()) return;
        if (!isFallingIntoVoid(player)) return;
        teleportBack(player);
    }

    private void tickFlag(EntityPlayerSP player) {
        if (flagSent) {
            // A proxy or a plugin can swallow the impossible move without answering with the
            // correction. Retrying instead of waiting for a landing keeps the module alive.
            if (++flagTicks < FLAG_RETRY_TICKS) return;
            flagSent = false;
            flagTicks = 0;
            if (isFallingIntoVoid(player)) sendFlag(player);
            return;
        }

        // FallDistanceTracker, not Entity.fallDistance: Flight zeroes the entity field every
        // tick, which left this mode inert while Flight was on.
        if (FallDistanceTracker.getDistance() < maxFallDistanceSetting.getValue()) return;
        if (!isFallingIntoVoid(player)) return;
        sendFlag(player);
    }

    private void sendFlag(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        flagSent = true;
        flagTicks = 0;
        player.fallDistance = 0.0F;
        FallDistanceTracker.reset();

        // One impossible move makes the server correct the position for us. The client is not
        // moved here; the S08 that comes back is the teleport to the last accepted position.
        // The burst keeps Blink/FakeLag from withholding the one packet the rescue depends on.
        MovementBurst.begin();
        try {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    player.posX, player.posY + FLAG_DISTANCE, player.posZ, false));
        } finally {
            MovementBurst.end();
        }
    }

    private void tickBlink(EntityPlayerSP player) {
        if (blinkActive) {
            if (serverCorrection) {
                discardBlink();
                return;
            }

            blinkTicks++;
            if (blinkTicks >= BLINK_HOLD_TICKS) {
                rescueBlink(player);
            }
            return;
        }

        if (blinkCooldownTicks > 0) {
            blinkCooldownTicks--;
            return;
        }
        // There is no landing to wait for in a void fall, so the configured distance is only
        // how long the client is allowed to fall before the held movement is dropped.
        if (!safeSet || FallDistanceTracker.getDistance() < maxFallDistanceSetting.getValue()) {
            return;
        }
        if (!isFallingIntoVoid(player)) return;

        beginBlink();
    }

    private void beginBlink() {
        synchronized (queueLock) {
            if (blinkActive) return;
            queuedMovement.clear();
            serverCorrection = false;
            blinkTicks = 0;
            blinkActive = true;
        }
    }

    /**
     * The client position no longer matches the position held at the start of the blink, so drop
     * the held movement and return to the last position where the player was standing on ground.
     */
    private void rescueBlink(EntityPlayerSP player) {
        if (!safeSet) {
            discardBlink();
            return;
        }

        double dx = player.posX - safeX;
        double dy = player.posY - safeY;
        double dz = player.posZ - safeZ;
        discardBlink();

        if (dx * dx + dy * dy + dz * dz <= POSITION_EPSILON_SQ) return;

        teleportToSafe(player);
        blinkCooldownTicks = BLINK_HOLD_TICKS;
    }

    /**
     * Moves the player back to the last position where they stood on ground and clears the
     * fall. The position goes out at once in a burst so Blink/FakeLag cannot catch it, and so
     * the server does not wait a tick at the old position. In Blink this is the first movement
     * the server sees after the held packets are dropped.
     */
    private void teleportToSafe(EntityPlayerSP player) {
        if (mc.getNetHandler() != null) {
            MovementBurst.begin();
            try {
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                        safeX, safeY, safeZ, true));
            } finally {
                MovementBurst.end();
            }
        }
        applySafePosition(player);
    }

    /**
     * TPBack rescue. Movement another module is holding is released first, so the server reaches
     * the position the player fell from before the return arrives; a stale held position let out
     * later would drag the player back into the void. The return is a ladder of one-block steps,
     * because vanilla rejects a single move of more than ten blocks.
     */
    private void teleportBack(EntityPlayerSP player) {
        PacketHoldCoordinator.flushAll();

        if (mc.getNetHandler() != null) {
            double fromX = player.posX;
            double fromY = player.posY;
            double fromZ = player.posZ;
            double dx = safeX - fromX;
            double dy = safeY - fromY;
            double dz = safeZ - fromZ;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            int steps = Math.max(1, (int) Math.ceil(distance));

            MovementBurst.begin();
            try {
                for (int i = 1; i <= steps; i++) {
                    double t = (double) i / (double) steps;
                    boolean last = i == steps;
                    mc.getNetHandler().addToSendQueue(
                            new C03PacketPlayer.C04PacketPlayerPosition(
                                    fromX + dx * t, fromY + dy * t, fromZ + dz * t, last));
                }
            } finally {
                MovementBurst.end();
            }
        }
        applySafePosition(player);
    }

    private void applySafePosition(EntityPlayerSP player) {
        player.setPositionAndUpdate(safeX, safeY, safeZ);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.fallDistance = 0.0F;
        FallDistanceTracker.reset();
    }

    /**
     * A long fall only needs catching when it actually ends in nothing. Reads every block column
     * under the player's footprint from 3 to 60 blocks down: a solid block or a liquid anywhere
     * in that window ends the fall somewhere, so the fall is left alone. Only a downward fall
     * with an empty window is treated as a void fall.
     */
    private boolean isFallingIntoVoid(EntityPlayerSP player) {
        if (player.motionY >= 0.0D) return false;
        if (mc.theWorld == null) return false;

        AxisAlignedBB box = player.getEntityBoundingBox();
        int minX = MathHelper.floor_double(box.minX);
        int maxX = MathHelper.floor_double(box.maxX);
        int minZ = MathHelper.floor_double(box.minZ);
        int maxZ = MathHelper.floor_double(box.maxZ);
        int top = MathHelper.floor_double(box.minY) - VOID_SCAN_NEAR;
        int bottom = MathHelper.floor_double(box.minY) - VOID_SCAN_FAR;

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = top; y >= bottom; y--) {
                    Block block = mc.theWorld.getBlockState(new BlockPos(x, y, z)).getBlock();
                    if (block.getMaterial().isSolid() || block.getMaterial().isLiquid()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private void saveSafePosition(EntityPlayerSP player) {
        safeX = player.posX;
        safeY = player.posY;
        safeZ = player.posZ;
        safeSet = true;
    }

    private void discardBlink() {
        synchronized (queueLock) {
            blinkActive = false;
            queuedMovement.clear();
        }
        blinkTicks = 0;
        serverCorrection = false;
    }

    private void resetAll() {
        discardBlink();
        flagSent = false;
        flagTicks = 0;
        safeSet = false;
        blinkCooldownTicks = 0;
    }

    @Override
    public void onEnable() {
        lastWorld = mc.theWorld;
        lastMode = mode();
        resetAll();
        if (mc.thePlayer != null && mc.thePlayer.onGround) {
            saveSafePosition(mc.thePlayer);
        }
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = mc.thePlayer;
        if (blinkActive && player != null && !player.onGround && safeSet) {
            rescueBlink(player);
        }
        resetAll();
    }

}
