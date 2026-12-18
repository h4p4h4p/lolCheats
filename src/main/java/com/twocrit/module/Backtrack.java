package com.twocrit.module;

import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ChamsRenderer;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.PacketHoldCoordinator.Direction;
import com.twocrit.util.RenderUtil;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.Packet;
import net.minecraft.network.ThreadQuickExitException;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S13PacketDestroyEntities;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Holds back an opponent's incoming position updates to create a short, closer "ghost".
 *
 * <p>This is a combination of Moon's and Brutality's Backtrack. From Moon come the Pulse and
 * Constant hold modes, the smooth delay ramp and the real-position render. From Brutality come
 * the Fixed and Latency delay modes, the range and target filters and KillAura Only.
 *
 * <p>Only the target's S14/S15/S16/S17 movement packets and S18 teleports are queued. Health,
 * velocity, chat, sound and the rest of the packet stream continue normally. The true server
 * position is reconstructed from those same packets, so the module can tell whether the ghost
 * is actually helping.
 *
 * <p>Pulse holds while the ghost is behind the real position, then releases everything when the
 * real position gets closer than the ghost, comes inside 2.75 blocks, leaves the range or stays
 * held for the delay. Constant releases each packet once it is as old as the delay; Smooth
 * Increase ramps that delay by Max Increase each tick, so the hold grows from short to full.
 *
 * <p>Delay Mode Latency takes the larger of the Delay slider and half the target's ping, capped
 * at 400 ms, like Brutality. KillAura Only holds the Aura's current target and nothing else.
 * The shared Targets filters decide which players are valid, so teammates and friends follow
 * the same rows as every other combat module.
 *
 * <p>Show Real Position draws the reconstructed position as a chams silhouette. Server hit
 * validation is still authoritative: this is a lag aid, not a spoofed reach packet.
 */
public class Backtrack extends Module implements PacketHoldCoordinator.Holder {

    private static final String MODE_PULSE = "Pulse";
    private static final String MODE_CONSTANT = "Constant";
    private static final String DELAY_FIXED = "Fixed";
    private static final String DELAY_LATENCY = "Latency";

    private static final double DISTANCE_EPSILON = 0.01D;
    private static final double REAL_POSITION_EPSILON = 0.01D;
    private static final double NEAR_CAMERA_MARGIN = 0.05D;
    /** How quickly the marker glides to a freshly reconstructed server position, in seconds. */
    private static final double MARKER_RESPONSE_SECONDS = 0.04D;
    /** A step this large is a teleport, not movement; the marker snaps rather than slides. */
    private static final double MARKER_SNAP_DISTANCE = 6.0D;
    /** How long after an attack the target still counts as actively attacked. */
    private static final long ATTACK_ACTIVE_MS = 750L;
    /** Moon releases the hold at this distance so the hit uses the real box. */
    private static final double MIN_HOLD_DISTANCE = 2.75D;
    /** Brutality's Latency mode never goes past this delay. */
    private static final long MAX_LATENCY_DELAY = 400L;
    private static final Field S14_ENTITY_ID = resolveS14EntityId();

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_PULSE, MODE_CONSTANT}, 0);
    private final SliderSetting delaySetting =
            new SliderSetting("Delay (ms)", "Delay", 250, 50, 1000, 10);
    private final ModeSetting delayModeSetting = new ModeSetting("Delay Mode",
            new String[]{DELAY_FIXED, DELAY_LATENCY}, 0);
    private final BooleanSetting smoothSetting = new BooleanSetting("Smooth Increase", true);
    private final SliderSetting maxIncreaseSetting =
            new SliderSetting("Max Increase", 10, 5, 200, 5);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 4.0, 2.0, 6.0, 0.1);
    private final BooleanSetting killAuraOnlySetting = new BooleanSetting("KillAura Only", false);
    private final BooleanSetting onlyWhenNeedSetting =
            new BooleanSetting("Only when Needed", "Only When Need", true);
    private final BooleanSetting realPositionSetting =
            new BooleanSetting("Show Real Position", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Object lock = new Object();
    private final Deque<HeldPacket> queuedPackets = new ArrayDeque<>();

    private WorldClient lastWorld;
    private EntityPlayer target;

    // Guarded by lock: the Netty handler and the client tick both touch this state.
    private int targetId = -1;
    private boolean holding;
    private long holdStartedAt;
    private long constantDelay;
    private int lastAttackEntityId = -1;
    private long lastAttackAt;
    private double trueX;
    private double trueY;
    private double trueZ;

    // Render-thread only: the eased position the Show Real Position marker is drawn at.
    private double markerX;
    private double markerY;
    private double markerZ;
    private boolean markerSet;
    private long lastMarkerFrameNanos;

    public Backtrack() {
        super("Backtrack", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(delaySetting);
        settings.add(delayModeSetting);
        settings.add(smoothSetting);
        settings.add(maxIncreaseSetting);
        settings.add(rangeSetting);
        settings.add(killAuraOnlySetting);
        settings.add(onlyWhenNeedSetting);
        settings.add(realPositionSetting);
        PacketHoldCoordinator.register("Backtrack", Direction.INBOUND, 80, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == smoothSetting) return constant();
        if (setting == maxIncreaseSetting) {
            return constant() && smoothSetting.getValue();
        }
        return super.isSettingVisible(setting);
    }

    private boolean constant() {
        return MODE_CONSTANT.equals(modeSetting.getValue());
    }

    @Override
    public String getTag() {
        return Math.round(delaySetting.getValue()) + "ms";
    }

    @Override
    public boolean holds(Direction direction) {
        if (direction != Direction.INBOUND || !isEnabled()) return false;
        synchronized (lock) {
            return holding;
        }
    }

    @Override
    public boolean hold(Direction direction, Packet packet) {
        if (direction != Direction.INBOUND || !isEnabled()) return false;
        if (packet instanceof S14PacketEntity) return queueMovement((S14PacketEntity) packet);
        if (packet instanceof S18PacketEntityTeleport) {
            return queueTeleport((S18PacketEntityTeleport) packet);
        }
        return false;
    }

    @Override
    public void observe(Direction direction, Packet packet) {
        if (direction != Direction.INBOUND || !isEnabled()) return;

        if (packet instanceof S14PacketEntity) {
            observeMovement((S14PacketEntity) packet);
        } else if (packet instanceof S18PacketEntityTeleport) {
            observeTeleport((S18PacketEntityTeleport) packet);
        } else if (packet instanceof S13PacketDestroyEntities) {
            handleDestroy((S13PacketDestroyEntities) packet);
        } else if (packet instanceof S08PacketPlayerPosLook
                || packet instanceof S07PacketRespawn) {
            invalidateFromNetty();
        }
    }

    @Override
    public void discard() {
        synchronized (lock) {
            queuedPackets.clear();
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
        }
    }

    @Override
    public void reset() {
        discard();
        synchronized (lock) {
            targetId = -1;
            lastAttackEntityId = -1;
            lastAttackAt = 0L;
            trueX = 0.0D;
            trueY = 0.0D;
            trueZ = 0.0D;
        }
        resetMarker();
    }

    /**
     * Draws the position the server has for the target, which is the point the held-back
     * movement packets will eventually move them to.
     */
    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled()) {
            resetMarker();
            return;
        }
        if (mc.thePlayer == null || mc.theWorld == null) return;

        EntityPlayer tracked = target;
        if (tracked == null || !isValidTarget(tracked)) return;

        if (!realPositionSetting.getValue()) {
            resetMarker();
            return;
        }

        double realX;
        double realY;
        double realZ;
        synchronized (lock) {
            if (targetId != tracked.getEntityId()) return;
            realX = trueX;
            realY = trueY;
            realZ = trueZ;
        }

        // The reconstruction steps once per held packet, so the marker is eased toward it
        // rather than redrawn wherever the last packet landed.
        interpolateMarker(realX, realY, realZ);
        double ox = markerX - tracked.posX;
        double oy = markerY - tracked.posY;
        double oz = markerZ - tracked.posZ;
        // Nothing to show while the marker already sits where the client does.
        if (ox * ox + oy * oy + oz * oz
                < REAL_POSITION_EPSILON * REAL_POSITION_EPSILON) return;

        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;

        AxisAlignedBB box = tracked.getEntityBoundingBox().offset(ox, oy, oz);
        if (RenderUtil.pointNearBox(camX, camY, camZ, box, NEAR_CAMERA_MARGIN)) return;

        Object render = mc.getRenderManager().getEntityRenderObject(tracked);
        if (!(render instanceof RendererLivingEntity)) return;
        ModelBase model = ((RendererLivingEntity) render).getMainModel();
        if (model == null) return;

        float partialTicks = event.partialTicks;
        double x = tracked.lastTickPosX + (tracked.posX - tracked.lastTickPosX) * partialTicks
                + ox - camX;
        double y = tracked.lastTickPosY + (tracked.posY - tracked.lastTickPosY) * partialTicks
                + oy - camY;
        double z = tracked.lastTickPosZ + (tracked.posZ - tracked.lastTickPosZ) * partialTicks
                + oz - camZ;
        ChamsRenderer.renderLive(tracked, model, x, y, z, partialTicks,
                RenderUtil.withAlpha(Theme.ACCENT, 0.75F));
    }

    /**
     * Moves the drawn marker a frame at a time toward the reconstructed server position. The
     * reconstruction advances as packets arrive, in single steps and in whole bursts when a
     * hold is released, and drawing those steps directly made the silhouette jump. A step no
     * movement can produce is a teleport, so the marker snaps there instead of travelling.
     */
    private void interpolateMarker(double x, double y, double z) {
        long now = System.nanoTime();
        double deltaSeconds = lastMarkerFrameNanos == 0L ? 1.0D / 60.0D
                : Math.min(0.05D, (now - lastMarkerFrameNanos) / 1.0e9D);
        lastMarkerFrameNanos = now;

        double dx = x - markerX;
        double dy = y - markerY;
        double dz = z - markerZ;
        if (!markerSet || dx * dx + dy * dy + dz * dz
                > MARKER_SNAP_DISTANCE * MARKER_SNAP_DISTANCE) {
            markerX = x;
            markerY = y;
            markerZ = z;
            markerSet = true;
            return;
        }

        double share = 1.0D - Math.exp(-deltaSeconds / MARKER_RESPONSE_SECONDS);
        markerX += dx * share;
        markerY += dy * share;
        markerZ += dz * share;
    }

    private void resetMarker() {
        markerSet = false;
        lastMarkerFrameNanos = 0L;
    }

    /**
     * Records the hit so Only when Needed can tell whether the tracked target is still being
     * attacked. Forge fires this on the client from the attack path, after the C02 is queued,
     * so it covers a manual click, AutoClicker and Aura alike.
     */
    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.entityPlayer != player) return;
        if (!(event.target instanceof EntityPlayer)) return;

        synchronized (lock) {
            lastAttackEntityId = event.target.getEntityId();
            lastAttackAt = System.currentTimeMillis();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || player.isDead || player.getHealth() <= 0.0F) {
            dropQueue();
            clearTargetState();
            lastWorld = mc.theWorld;
            return;
        }

        if (mc.theWorld != lastWorld) {
            lastWorld = mc.theWorld;
            dropQueue();
            clearTargetState();
            return;
        }

        // Do not leave a target frozen behind a GUI. Flushing restores the real position first.
        if (mc.currentScreen != null) {
            flush();
            clearTargetState();
            return;
        }

        EntityPlayer tracked = target;

        if (killAuraOnlySetting.getValue()) {
            // Brutality's KillAura Only: the Aura target is the only target this module may
            // hold, so an idle aura pauses Backtrack instead of lagging a nearby player.
            EntityPlayer wanted = auraTarget();
            if (wanted == null) {
                flush();
                clearTargetState();
                return;
            }
            if (wanted != tracked) {
                flush();
                tracked = wanted;
                target = tracked;
                selectTarget(tracked);
            }
        } else if (onlyWhenNeedSetting.getValue()) {
            // Only hold a target the player is actually attacking. Without an attack there is
            // no reason to lag their position, so release the queue and stay paused.
            EntityPlayer attacked = findAttackedTarget();
            if (attacked == null) {
                flush();
                clearTargetState();
                return;
            }
            if (attacked != tracked) {
                flush();
                tracked = attacked;
                target = tracked;
                selectTarget(tracked);
            }
        } else if (!isValidTarget(tracked)) {
            flush();
            clearTargetState();

            tracked = findTarget();
            if (tracked == null) return;

            target = tracked;
            selectTarget(tracked);
        }

        if (tracked == null || !isValidTarget(tracked)) {
            flush();
            clearTargetState();
            return;
        }

        double trackedX;
        double trackedY;
        double trackedZ;
        boolean currentlyHolding;
        int lockedId;
        synchronized (lock) {
            lockedId = targetId;
            trackedX = trueX;
            trackedY = trueY;
            trackedZ = trueZ;
            currentlyHolding = holding;
        }
        if (tracked.getEntityId() != lockedId) {
            flush();
            clearTargetState();
            return;
        }

        double range = rangeSetting.getValue();
        double trueDistanceSquared = player.getDistanceSq(trackedX, trackedY, trackedZ);
        double displayedDistanceSquared =
                player.getDistanceSq(tracked.posX, tracked.posY, tracked.posZ);

        // The real target has moved beyond the activation range. Stop holding and reacquire later.
        if (trueDistanceSquared > range * range) {
            flush();
            clearTargetState();
            return;
        }

        long delay = effectiveDelay(tracked);
        if (constant()) {
            constantTick(delay);
            return;
        }

        // Pulse: the real position is closer than the ghost. Catching up gives a better hit
        // chance, so release the queue instead of keeping a farther position.
        if (trueDistanceSquared < displayedDistanceSquared - DISTANCE_EPSILON) {
            flush();
            return;
        }

        // Too close to gain anything from a ghost, and the held box may sit behind the
        // player. Moon releases at this distance so the real hitbox is used.
        if (range > MIN_HOLD_DISTANCE
                && trueDistanceSquared <= MIN_HOLD_DISTANCE * MIN_HOLD_DISTANCE) {
            flush();
            return;
        }

        boolean wantHold = trueDistanceSquared > displayedDistanceSquared + DISTANCE_EPSILON;
        if (!wantHold) {
            if (currentlyHolding) flush();
            return;
        }

        if (!currentlyHolding) {
            startHolding();
            return;
        }

        boolean queueEmpty;
        long startedAt;
        synchronized (lock) {
            queueEmpty = queuedPackets.isEmpty();
            startedAt = holdStartedAt;
        }

        if (!queueEmpty && startedAt > 0L
                && System.currentTimeMillis() - startedAt >= delay) {
            flush();
        }
    }

    /**
     * Moon's Constant mode: keep the target selected, let packets queue, and release the ones
     * that reached the delay. Smooth Increase starts at 0 and adds Max Increase each tick, so
     * the hold grows from a few milliseconds to the full Delay instead of jumping to it.
     */
    private void constantTick(long delay) {
        synchronized (lock) {
            if (!holding) {
                holding = true;
                holdStartedAt = 0L;
                constantDelay = smoothSetting.getValue() ? 0L : delay;
            } else if (smoothSetting.getValue()) {
                constantDelay = Math.min(delay,
                        constantDelay + Math.round(maxIncreaseSetting.getValue()));
            } else {
                constantDelay = delay;
            }
        }
        releaseOlderThan(Math.max(0L, constantDelay));
    }

    private void startHolding() {
        synchronized (lock) {
            if (!holding) {
                holding = true;
                holdStartedAt = 0L;
                constantDelay = 0L;
            }
        }
    }

    /**
     * The active delay: the slider, or with Latency the larger of the slider and half the
     * target's reported ping. Brutality caps the ping part at 400 ms so a bad connection does
     * not leave the target frozen for seconds.
     */
    private long effectiveDelay(EntityPlayer player) {
        long delay = Math.max(0L, Math.round(delaySetting.getValue()));
        if (!DELAY_LATENCY.equals(delayModeSetting.getValue()) || player == null
                || mc.getNetHandler() == null) {
            return delay;
        }
        NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(player.getUniqueID());
        if (info == null) return delay;
        long halfPing = Math.max(0L, info.getResponseTime() / 2L);
        return Math.max(delay, Math.min(MAX_LATENCY_DELAY, halfPing));
    }

    private boolean isValidTarget(EntityPlayer player) {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        if (player == null || player == mc.thePlayer) return false;
        if (player.deathTime > 0 || player.isDead || !player.isEntityAlive()) return false;
        if (player.worldObj != mc.theWorld) return false;
        if (mc.theWorld.getEntityByID(player.getEntityId()) != player) return false;
        // The shared Targets rows already drop friends, teammates, bots and invisible players.
        return Targets.canTarget(player);
    }

    /** The Aura's current target, when KillAura Only may hold it. */
    private EntityPlayer auraTarget() {
        Aura aura = Aura.instance();
        if (aura == null || !aura.isEnabled()) return null;
        EntityLivingBase aim = aura.getTarget();
        if (!(aim instanceof EntityPlayer)) return null;
        EntityPlayer player = (EntityPlayer) aim;
        return isValidTarget(player) ? player : null;
    }

    /**
     * Resolves the player Only when Needed should hold for: the one hit inside the attack
     * window, or the player under the crosshair while the attack key is held. Returns null
     * when neither is in range, which pauses the module.
     */
    private EntityPlayer findAttackedTarget() {
        if (mc.thePlayer == null || mc.theWorld == null) return null;

        EntityPlayer attacked = recentlyAttackedPlayer();
        if (attacked == null) attacked = crosshairPlayer();
        if (!isValidTarget(attacked)) return null;

        double range = rangeSetting.getValue();
        if (mc.thePlayer.getDistanceSq(attacked.posX, attacked.posY, attacked.posZ)
                > range * range) return null;
        return attacked;
    }

    private EntityPlayer recentlyAttackedPlayer() {
        int id;
        long attackedAt;
        synchronized (lock) {
            id = lastAttackEntityId;
            attackedAt = lastAttackAt;
        }
        if (id < 0 || System.currentTimeMillis() - attackedAt > ATTACK_ACTIVE_MS) return null;

        Entity entity = mc.theWorld.getEntityByID(id);
        return entity instanceof EntityPlayer ? (EntityPlayer) entity : null;
    }

    /** Holding the attack key keeps the window open between manual swings. */
    private EntityPlayer crosshairPlayer() {
        if (mc.gameSettings == null || !mc.gameSettings.keyBindAttack.isKeyDown()) return null;
        MovingObjectPosition over = mc.objectMouseOver;
        if (over == null || over.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY) {
            return null;
        }
        Entity hit = over.entityHit;
        return hit instanceof EntityPlayer ? (EntityPlayer) hit : null;
    }

    private EntityPlayer findTarget() {
        if (mc.thePlayer == null || mc.theWorld == null) return null;

        double bestDistanceSquared = rangeSetting.getValue() * rangeSetting.getValue();
        EntityPlayer best = null;

        for (EntityPlayer candidate : mc.theWorld.playerEntities) {
            if (!isValidTarget(candidate)) continue;

            double distanceSquared =
                    mc.thePlayer.getDistanceSq(candidate.posX, candidate.posY, candidate.posZ);
            if (distanceSquared <= bestDistanceSquared) {
                bestDistanceSquared = distanceSquared;
                best = candidate;
            }
        }

        return best;
    }

    private void selectTarget(EntityPlayer player) {
        synchronized (lock) {
            targetId = player.getEntityId();
            trueX = player.serverPosX / 32.0D;
            trueY = player.serverPosY / 32.0D;
            trueZ = player.serverPosZ / 32.0D;
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
            queuedPackets.clear();
        }
        // A new target is a new marker; it starts where that target's server position is.
        resetMarker();
    }

    /**
     * Releases every queued packet on the client thread, in arrival order. Processing a packet
     * from the Netty thread would race the client world, so the queue is drained here instead.
     */
    @Override
    public void flush() {
        List<Packet> pending;
        synchronized (lock) {
            if (queuedPackets.isEmpty()) {
                holding = false;
                holdStartedAt = 0L;
                constantDelay = 0L;
                return;
            }

            pending = new ArrayList<>(queuedPackets.size());
            while (!queuedPackets.isEmpty()) pending.add(queuedPackets.removeFirst().packet);
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
        }
        applyPackets(pending);
    }

    /** Releases the packets that have reached the given age and keeps the younger ones. */
    private void releaseOlderThan(long age) {
        List<Packet> due = null;
        synchronized (lock) {
            long now = System.currentTimeMillis();
            while (!queuedPackets.isEmpty()) {
                HeldPacket head = queuedPackets.peekFirst();
                if (now - head.queuedAt < age) break;
                queuedPackets.removeFirst();
                if (due == null) due = new ArrayList<>();
                due.add(head.packet);
            }
        }
        applyPackets(due);
    }

    private void applyPackets(List<Packet> packets) {
        if (packets == null || packets.isEmpty()) return;
        NetHandlerPlayClient netHandler = mc.getNetHandler();
        if (netHandler == null || mc.theWorld == null || mc.thePlayer == null) return;

        for (Packet packet : packets) {
            try {
                packet.processPacket(netHandler);
            } catch (ThreadQuickExitException ignored) {
                // A delayed packet can legitimately race an entity/world teardown.
            }
        }
    }

    private void dropQueue() {
        synchronized (lock) {
            queuedPackets.clear();
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
        }
    }

    private void clearTargetState() {
        target = null;
        synchronized (lock) {
            targetId = -1;
            lastAttackEntityId = -1;
            lastAttackAt = 0L;
            queuedPackets.clear();
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
            trueX = 0.0D;
            trueY = 0.0D;
            trueZ = 0.0D;
        }
        resetMarker();
    }

    /**
     * Called from the Netty thread when the connection itself invalidates the target. The client
     * tick will clear its target reference when it sees the ID change.
     */
    private void invalidateFromNetty() {
        synchronized (lock) {
            queuedPackets.clear();
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
            targetId = -1;
        }
    }

    @Override
    public void onEnable() {
        target = null;
        lastWorld = mc.theWorld;
        synchronized (lock) {
            targetId = -1;
            lastAttackEntityId = -1;
            lastAttackAt = 0L;
            queuedPackets.clear();
            holding = false;
            holdStartedAt = 0L;
            constantDelay = 0L;
            trueX = 0.0D;
            trueY = 0.0D;
            trueZ = 0.0D;
        }
        resetMarker();
    }

    @Override
    public void onDisable() {
        // Flush before dropping the queue so the client ends up at the server's real position.
        flush();
        clearTargetState();
    }

    private int s14EntityId(S14PacketEntity packet) {
        if (S14_ENTITY_ID != null) {
            try {
                Object value = S14_ENTITY_ID.get(packet);
                if (value instanceof Integer) return (Integer) value;
            } catch (Throwable ignored) {
            }
        }

        try {
            if (mc.theWorld == null) return -1;
            Entity entity = packet.getEntity(mc.theWorld);
            return entity == null ? -1 : entity.getEntityId();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static Field resolveS14EntityId() {
        // try the runtime-remapped name first, then the MCP/SRG names for development jars
        try {
            String[] remapped = ObfuscationReflectionHelper.remapFieldNames(
                    S14PacketEntity.class.getName(), "entityId", "field_149074_a");
            return ReflectionHelper.findField(S14PacketEntity.class, remapped);
        } catch (Throwable ignored) {
        }

        try {
            // "a" is the notch name used by the reobfuscated release jar.
            return ReflectionHelper.findField(S14PacketEntity.class, "entityId", "field_149074_a", "a");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void observeMovement(S14PacketEntity packet) {
        int id = s14EntityId(packet);
        if (id < 0) return;

        synchronized (lock) {
            if (id != targetId) return;
            trueX += packet.func_149062_c() / 32.0D;
            trueY += packet.func_149061_d() / 32.0D;
            trueZ += packet.func_149064_e() / 32.0D;
        }
    }

    private boolean queueMovement(S14PacketEntity packet) {
        int id = s14EntityId(packet);
        if (id < 0) return false;

        synchronized (lock) {
            if (id != targetId) return false;
            if (!holding) return false;
            if (queuedPackets.isEmpty()) holdStartedAt = System.currentTimeMillis();
            queuedPackets.addLast(new HeldPacket(packet, System.currentTimeMillis()));
            return true;
        }
    }

    private void observeTeleport(S18PacketEntityTeleport packet) {
        synchronized (lock) {
            if (packet.getEntityId() != targetId) return;
            trueX = packet.getX() / 32.0D;
            trueY = packet.getY() / 32.0D;
            trueZ = packet.getZ() / 32.0D;
        }
    }

    private boolean queueTeleport(S18PacketEntityTeleport packet) {
        synchronized (lock) {
            if (packet.getEntityId() != targetId) return false;
            if (!holding) return false;
            if (queuedPackets.isEmpty()) holdStartedAt = System.currentTimeMillis();
            queuedPackets.addLast(new HeldPacket(packet, System.currentTimeMillis()));
            return true;
        }
    }

    private void handleDestroy(S13PacketDestroyEntities packet) {
        synchronized (lock) {
            if (targetId < 0) return;

            for (int id : packet.getEntityIDs()) {
                if (id == targetId) {
                    queuedPackets.clear();
                    holding = false;
                    holdStartedAt = 0L;
                    constantDelay = 0L;
                    targetId = -1;
                    return;
                }
            }
        }
    }

    private static final class HeldPacket {

        private final Packet packet;
        private final long queuedAt;

        private HeldPacket(Packet packet, long queuedAt) {
            this.packet = packet;
            this.queuedAt = queuedAt;
        }
    }
}
