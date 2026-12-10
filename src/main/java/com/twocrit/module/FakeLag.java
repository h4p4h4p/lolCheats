package com.twocrit.module;

import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.PacketHoldCoordinator.Direction;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;

/**
 * Delays the player's connection for a fixed number of milliseconds.
 *
 * <p>Normal mode holds every moving C03 back. Each packet is queued with the time it is due and
 * released on the Netty event loop, so the server walks through the positions at the normal
 * twenty a second, just late. Look-only packets are not delayed: they carry no position, and
 * holding them would only lag aim.</p>
 *
 * <p>Latency mode delays every packet the client receives instead. The whole server stream is
 * queued and released in arrival order after the configured delay, while outgoing movement is
 * left alone. This is the receive-side half of a laggy connection rather than the position
 * desync Normal mode creates.</p>
 *
 * <p>Jitter mode holds the same outbound movement as Normal, but each packet gets its own delay
 * drawn around the configured one instead of a fixed wait. Positions leave unevenly, in small
 * bunches, so the gap between updates never settles at a value a resolver or a motion
 * extrapolation can count on the way a constant delay allows.</p>
 *
 * <p>In Normal mode the module can draw the position the server currently has for the player.
 * That position only changes when a delayed packet actually leaves, so the marker is eased
 * toward it every frame instead of teleporting each time a burst lands.</p>
 *
 * <p>The queue belongs to {@link PacketHoldCoordinator}, which serialises it with Blink and
 * AntiVoid instead of letting three handlers hold the same movement packet.</p>
 *
 * <p>Disable on Hurt watches the absorption pool as well as health, because a golden apple's
 * extra hearts swallow a hit without health ever moving.</p>
 */
public class FakeLag extends Module implements PacketHoldCoordinator.Holder {

    public static final String MODE_NORMAL = "Normal";
    public static final String MODE_LATENCY = "Latency";
    public static final String MODE_JITTER = "Jitter";

    /** Jitter stretches each packet's delay by this much either way. */
    private static final double JITTER_SPREAD = 0.6D;

    /** How quickly the marker glides to a freshly received server position, in seconds. */
    private static final double GHOST_RESPONSE_SECONDS = 0.04D;
    /** A jump this large is a teleport, not walking; the marker snaps rather than slides. */
    private static final double GHOST_SNAP_DISTANCE = 6.0D;
    private static final double NEAR_CAMERA_MARGIN = 0.05D;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_NORMAL, MODE_LATENCY, MODE_JITTER}, 0);
    private final SliderSetting delaySetting = new SliderSetting("Delay (ms)", "Delay", 200, 50, 2000, 10);
    private final BooleanSetting serverPositionSetting = new BooleanSetting("Server Position", true);
    private final BooleanSetting disableOnHurtSetting = new BooleanSetting("Disable on Hurt", false);
    private final BooleanSetting disableOnAttackSetting = new BooleanSetting("Disable on Attack", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Read by the hold handler, written by the client tick. */
    private volatile long delayMillis = 200L;
    /** True while Latency mode is selected; read by the Netty handler. */
    private volatile boolean latencyMode;
    /** True while Jitter mode is selected; read by the Netty handler. */
    private volatile boolean jitterMode;
    private volatile boolean ghostSnap = true;
    /** Set on the event loop when an attack packet is about to pass the hold. */
    private volatile boolean attackPassThrough;
    /** Disables the module on the next client tick, after the attack has passed. */
    private volatile boolean disableAfterAttack;

    private volatile double[] serverPos = new double[3];

    private final Object ghostLock = new Object();
    private double ghostX;
    private double ghostY;
    private double ghostZ;
    private boolean ghostSet;
    private long lastGhostFrameNanos;

    private final Object queueLock = new Object();
    private final ArrayDeque<Held> held = new ArrayDeque<>();
    /** Event-loop confined: a drain is already scheduled. */
    private boolean drainScheduled;

    private WorldClient lastWorld;
    private float lastHealth = -1.0F;
    private float lastAbsorption = -1.0F;

    public FakeLag() {
        super("FakeLag", Category.EXPLOITS);
        settings.add(modeSetting);
        settings.add(delaySetting);
        settings.add(serverPositionSetting);
        settings.add(disableOnHurtSetting);
        settings.add(disableOnAttackSetting);
        PacketHoldCoordinator.register("FakeLag", Direction.OUTBOUND, 80, this);
        // Backtrack's inbound hold keeps priority (80), so Latency only owns the incoming
        // stream while Backtrack is not holding it; Blink's inbound mode (100) also wins.
        PacketHoldCoordinator.register("FakeLag.inbound", Direction.INBOUND, 70, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean holds(Direction direction) {
        if (!isEnabled() || delayMillis <= 0L) return false;
        if (direction == Direction.INBOUND) return latencyMode;
        return direction == Direction.OUTBOUND && !latencyMode && !attackPassThrough;
    }

    @Override
    public boolean hold(Direction direction, Packet packet) {
        if (!isEnabled() || delayMillis <= 0L) return false;

        if (direction == Direction.INBOUND) {
            if (!latencyMode) return false;
            synchronized (queueLock) {
                held.add(new Held(packet, Direction.INBOUND,
                        System.nanoTime() + delayMillis * 1_000_000L));
            }
            schedule();
            return true;
        }

        if (direction != Direction.OUTBOUND || latencyMode) return false;
        if (!(packet instanceof C03PacketPlayer)) return false;

        C03PacketPlayer movement = (C03PacketPlayer) packet;
        if (!movement.isMoving()) return false;

        long delay = jitterMode ? jitterDelay() : delayMillis;
        if (delay <= 0L) {
            setServerPosition(movement.getPositionX(), movement.getPositionY(),
                    movement.getPositionZ(), false);
            return false;
        }

        synchronized (queueLock) {
            held.add(new Held(movement, Direction.OUTBOUND,
                    System.nanoTime() + delay * 1_000_000L));
        }
        schedule();
        return true;
    }

    @Override
    public void observe(Direction direction, Packet packet) {
        if (direction == Direction.OUTBOUND) {
            // AttackEntityEvent fires after PlayerControllerMP has already queued C02. Catch
            // the packet itself, flush the held movement from this same event-loop turn, and
            // only then let C02 continue. Clearing holds before the flush keeps the released
            // positions from being re-held by this module.
            if (packet instanceof C02PacketUseEntity
                    && ((C02PacketUseEntity) packet).getAction()
                    == C02PacketUseEntity.Action.ATTACK
                    && isEnabled() && disableOnAttackSetting.getValue()) {
                attackPassThrough = true;
                disableAfterAttack = true;
                flushNow();
            }
            return;
        }

        if (packet instanceof S08PacketPlayerPosLook) {
            // The server has moved us. Queued outbound positions predate that correction and
            // would drag us back once they were sent, so they are dropped and the marker follows
            // it. In Latency mode the correction is itself one of the delayed inbound packets,
            // so the incoming queue must stay intact.
            discardOutbound();
            S08PacketPlayerPosLook teleport = (S08PacketPlayerPosLook) packet;
            setServerPosition(teleport.getX(), teleport.getY(), teleport.getZ(), true);
        } else if (packet instanceof S07PacketRespawn) {
            discardOutbound();
        }
    }

    @Override
    public void flush() {
        PacketHoldCoordinator.runOnEventLoop(this::flushNow);
    }

    @Override
    public void discard() {
        synchronized (queueLock) {
            held.clear();
        }
    }

    /** Drops held outbound movement without touching delayed inbound packets. */
    private void discardOutbound() {
        synchronized (queueLock) {
            held.removeIf(entry -> entry.direction == Direction.OUTBOUND);
        }
    }

    @Override
    public void reset() {
        discard();
        drainScheduled = false;
    }

    private void schedule() {
        if (drainScheduled) return;

        long waitNanos;
        synchronized (queueLock) {
            Held next = held.peek();
            if (next == null) return;
            waitNanos = Math.max(0L, next.dueNanos - System.nanoTime());
        }

        drainScheduled = true;
        PacketHoldCoordinator.scheduleOnEventLoop(waitNanos / 1_000_000L, this::drain);
    }

    /** Runs on the event loop. Packets whose due time has passed leave in queue order. */
    private void drain() {
        drainScheduled = false;
        long now = System.nanoTime();

        while (true) {
            Held next;
            synchronized (queueLock) {
                next = held.peek();
                if (next == null || now - next.dueNanos < 0L) break;
                held.poll();
            }
            release(next);
        }
        schedule();
    }

    private void flushNow() {
        drainScheduled = false;
        while (true) {
            Held next;
            synchronized (queueLock) {
                next = held.poll();
                if (next == null) return;
            }
            release(next);
        }
    }

    private void release(Held entry) {
        Packet packet = entry.packet;
        if (entry.direction == Direction.OUTBOUND && packet instanceof C03PacketPlayer) {
            C03PacketPlayer movement = (C03PacketPlayer) packet;
            if (movement.isMoving()) {
                setServerPosition(movement.getPositionX(), movement.getPositionY(),
                        movement.getPositionZ(), false);
            }
        }
        PacketHoldCoordinator.release(entry.direction, packet);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        if (mc.thePlayer == null || mc.theWorld == null || mc.thePlayer.isDead) {
            lastHealth = -1.0F;
            lastAbsorption = -1.0F;
            return;
        }

        if (disableAfterAttack) {
            disableAfterAttack = false;
            setEnabled(false);
            return;
        }

        boolean latency = MODE_LATENCY.equals(modeSetting.getValue());
        jitterMode = MODE_JITTER.equals(modeSetting.getValue());
        if (latency != latencyMode) {
            latencyMode = latency;
            if (!latency && mc.thePlayer != null) {
                // Outbound movement was not held while Latency was active, so the server has
                // the player's current position. Reset the marker rather than easing it from
                // a stale position from before the mode switch.
                setServerPosition(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ, true);
            }
        }
        delayMillis = (long) delaySetting.getValue();

        if (mc.theWorld != lastWorld) {
            lastWorld = mc.theWorld;
            setServerPosition(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ, true);
            lastHealth = mc.thePlayer.getHealth();
            lastAbsorption = mc.thePlayer.getAbsorptionAmount();
            return;
        }

        // A golden apple's extra hearts take a hit before health moves, so a drop in either
        // pool means damage was taken. Both are tracked even when the option is off, so
        // enabling it mid-fight cannot compare against a stale value.
        float health = mc.thePlayer.getHealth();
        float absorption = mc.thePlayer.getAbsorptionAmount();
        boolean hurt = (lastHealth >= 0.0F && health < lastHealth - 0.01F)
                || (lastAbsorption >= 0.0F && absorption < lastAbsorption - 0.01F);
        if (disableOnHurtSetting.getValue() && hurt) {
            setEnabled(false);
            return;
        }
        lastHealth = health;
        lastAbsorption = absorption;
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || latencyMode || !serverPositionSetting.getValue()) return;
        if (mc.thePlayer == null || mc.theWorld == null) return;

        double[] target = serverPos;
        long now = System.nanoTime();
        double deltaSeconds = lastGhostFrameNanos == 0L ? 1.0D / 60.0D
                : Math.min(0.05D, (now - lastGhostFrameNanos) / 1.0e9D);
        lastGhostFrameNanos = now;

        double dx = target[0] - ghostX;
        double dy = target[1] - ghostY;
        double dz = target[2] - ghostZ;
        synchronized (ghostLock) {
            if (!ghostSet || ghostSnap
                    || dx * dx + dy * dy + dz * dz > GHOST_SNAP_DISTANCE * GHOST_SNAP_DISTANCE) {
                ghostX = target[0];
                ghostY = target[1];
                ghostZ = target[2];
                ghostSet = true;
                ghostSnap = false;
            } else {
                double share = 1.0D - Math.exp(-deltaSeconds / GHOST_RESPONSE_SECONDS);
                ghostX += dx * share;
                ghostY += dy * share;
                ghostZ += dz * share;
            }
        }

        drawGhostBox();
    }

    private void drawGhostBox() {
        double gx;
        double gy;
        double gz;
        synchronized (ghostLock) {
            if (!ghostSet) return;
            gx = ghostX;
            gy = ghostY;
            gz = ghostZ;
        }

        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;

        // The player's own hitbox, moved to where the server believes the player stands.
        AxisAlignedBB box = mc.thePlayer.getEntityBoundingBox()
                .offset(gx - mc.thePlayer.posX, gy - mc.thePlayer.posY, gz - mc.thePlayer.posZ);
        if (RenderUtil.pointNearBox(camX, camY, camZ, box, NEAR_CAMERA_MARGIN)) return;

        AxisAlignedBB relative = box.offset(-camX, -camY, -camZ);
        int color = Theme.ACCENT;
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;

        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableCull();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);

        Tessellator tessellator = Tessellator.getInstance();
        RenderUtil.drawFilledBox(tessellator,
                relative.minX, relative.minY, relative.minZ,
                relative.maxX, relative.maxY, relative.maxZ,
                r, g, b, 45);
        RenderUtil.drawOutlinedBox(tessellator, relative, r, g, b, 210);

        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
    }

    /** One packet's delay in Jitter mode: the configured delay, stretched unevenly either way. */
    private long jitterDelay() {
        long base = Math.max(1L, delayMillis);
        long low = Math.max(1L, Math.round(base * (1.0D - JITTER_SPREAD)));
        long high = Math.max(low, Math.round(base * (1.0D + JITTER_SPREAD)));
        return low + (long) (Math.random() * (high - low + 1L));
    }

    private void setServerPosition(double x, double y, double z, boolean snap) {
        if (snap) {
            serverPos = new double[]{x, y, z};
            ghostSnap = true;
            return;
        }
        double[] current = serverPos;
        if (Math.abs(current[0] - x) < 1.0E-4D
                && Math.abs(current[1] - y) < 1.0E-4D
                && Math.abs(current[2] - z) < 1.0E-4D) {
            return;
        }
        serverPos = new double[]{x, y, z};
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == serverPositionSetting) {
            return !MODE_LATENCY.equals(modeSetting.getValue());
        }
        return super.isSettingVisible(setting);
    }

    @Override
    public String getTag() {
        return Math.round(delaySetting.getValue()) + "ms";
    }

    @Override
    public void onEnable() {
        attackPassThrough = false;
        disableAfterAttack = false;
        latencyMode = MODE_LATENCY.equals(modeSetting.getValue());
        jitterMode = MODE_JITTER.equals(modeSetting.getValue());
        delayMillis = (long) delaySetting.getValue();
        lastWorld = mc.theWorld;
        lastHealth = mc.thePlayer == null ? -1.0F : mc.thePlayer.getHealth();
        lastAbsorption = mc.thePlayer == null ? -1.0F : mc.thePlayer.getAbsorptionAmount();
        ghostSnap = true;
        ghostSet = false;
        lastGhostFrameNanos = 0L;
        if (mc.thePlayer != null) {
            setServerPosition(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ, true);
        }
    }

    @Override
    public void onDisable() {
        attackPassThrough = false;
        disableAfterAttack = false;
        flush();

        ghostSet = false;
        lastHealth = -1.0F;
        lastAbsorption = -1.0F;
    }

    private static final class Held {

        private final Packet packet;
        private final Direction direction;
        private final long dueNanos;

        private Held(Packet packet, Direction direction, long dueNanos) {
            this.packet = packet;
            this.direction = direction;
            this.dueNanos = dueNanos;
        }
    }
}
