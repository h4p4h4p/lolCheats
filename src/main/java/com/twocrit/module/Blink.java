package com.twocrit.module;

import com.twocrit.gui.Theme;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MovementBurst;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.PacketHoldCoordinator.Direction;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;

/**
 * Holds movement (and optionally server) packets so the server keeps seeing an older position.
 *
 * <p>The box is drawn where the server currently has the player: the position of the last
 * movement packet that actually left the client. Held outbound packets therefore leave the
 * marker standing still, and releasing them makes it jump forward; while only inbound packets
 * are held, normal movement packets still go out and the marker follows the player.</p>
 *
 * <p>Buffering is owned by {@link PacketHoldCoordinator}. That gives Blink one ordered queue
 * per direction and guarantees that a released packet cannot be caught by another hold module
 * on its way out.</p>
 */
public class Blink extends Module implements PacketHoldCoordinator.Holder {

    public static final String MODE_INBOUND = "Inbound";
    public static final String MODE_OUTBOUND = "Outbound";
    public static final String MODE_BOTH = "Both";
    public static final String MODE_PULSE = "Pulse";

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_INBOUND, MODE_OUTBOUND, MODE_BOTH, MODE_PULSE}, ModeSetting.UNSET);
    private final ModeSetting pulseDirectionSetting = new ModeSetting("Pulse Direction",
            new String[]{MODE_OUTBOUND, MODE_INBOUND, MODE_BOTH}, 2);
    private final SliderSetting pulseDelaySetting = new SliderSetting("Pulse Delay (ms)", "Pulse Delay", 500, 10, 5000, 50);

    private final Minecraft mc = Minecraft.getMinecraft();

    private final Object queueLock = new Object();
    private final ArrayDeque<Packet> inbound = new ArrayDeque<>();
    private final ArrayDeque<Packet> outbound = new ArrayDeque<>();
    /** Wall-clock start of the packets currently held, 0 when the hold is empty. */
    private volatile long holdStartedAt;

    /** Pulse phase. Owned by the event loop, like the cycle end. */
    private volatile boolean holdPhase = true;
    private long cycleEnd;

    /** Position of the last movement packet the server received; volatile for the render thread. */
    private volatile double[] serverPos = new double[3];
    private volatile boolean serverPosSet;
    private WorldClient lastWorld;

    public Blink() {
        super("Blink", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(pulseDirectionSetting);
        settings.add(pulseDelaySetting);
        PacketHoldCoordinator.register("Blink.outbound", Direction.OUTBOUND, 100, this);
        PacketHoldCoordinator.register("Blink.inbound", Direction.INBOUND, 100, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == pulseDelaySetting) return pulse();
        if (setting == pulseDirectionSetting) return pulse();
        return super.isSettingVisible(setting);
    }

    private void setServerPosition(double x, double y, double z) {
        double[] current = serverPos;
        if (serverPosSet
                && Math.abs(current[0] - x) < 1.0E-4D
                && Math.abs(current[1] - y) < 1.0E-4D
                && Math.abs(current[2] - z) < 1.0E-4D) {
            return;
        }
        serverPos = new double[]{x, y, z};
        serverPosSet = true;
    }

    @Override
    public boolean holds(Direction direction) {
        if (!isEnabled()) return false;
        if (direction == Direction.INBOUND) return holdsInbound();
        return holdsOutbound();
    }

    @Override
    public boolean hold(Direction direction, Packet packet) {
        if (!isEnabled()) return false;

        if (direction == Direction.INBOUND) {
            // Inbound mode freezes the whole server stream, not just movement.
            synchronized (queueLock) {
                if (holdStartedAt == 0L) holdStartedAt = System.currentTimeMillis();
                inbound.add(packet);
            }
            return true;
        }

        if (!(packet instanceof C03PacketPlayer)) return false;
        synchronized (queueLock) {
            if (holdStartedAt == 0L) holdStartedAt = System.currentTimeMillis();
            outbound.add(packet);
        }
        return true;
    }

    @Override
    public void observe(Direction direction, Packet packet) {
        if (direction == Direction.INBOUND) {
            if (packet instanceof S08PacketPlayerPosLook) {
                // A correction is the server's own position, authoritative even while held.
                S08PacketPlayerPosLook correction = (S08PacketPlayerPosLook) packet;
                setServerPosition(correction.getX(), correction.getY(), correction.getZ());
            }
            return;
        }

        if (!(packet instanceof C03PacketPlayer)) return;
        C03PacketPlayer movement = (C03PacketPlayer) packet;
        if (!movement.isMoving()) return;
        // Held packets are noted when they are released; only the ones going straight out now
        // tell us where the server is.
        if (!isEnabled() || !holdsOutbound() || MovementBurst.isActive()) {
            setServerPosition(movement.getPositionX(), movement.getPositionY(),
                    movement.getPositionZ());
        }
    }

    @Override
    public void flush() {
        PacketHoldCoordinator.runOnEventLoop(this::drain);
    }

    @Override
    public void discard() {
        synchronized (queueLock) {
            inbound.clear();
            outbound.clear();
            holdStartedAt = 0L;
        }
    }

    @Override
    public void reset() {
        discard();
        holdPhase = true;
        cycleEnd = 0L;
        serverPosSet = false;
    }

    private void drain() {
        ArrayDeque<Packet> pendingInbound;
        ArrayDeque<Packet> pendingOutbound;
        synchronized (queueLock) {
            if (inbound.isEmpty() && outbound.isEmpty()) {
                holdStartedAt = 0L;
                return;
            }
            pendingInbound = new ArrayDeque<>(inbound);
            pendingOutbound = new ArrayDeque<>(outbound);
            inbound.clear();
            outbound.clear();
            holdStartedAt = 0L;
        }

        Packet packet;
        while ((packet = pendingOutbound.poll()) != null) {
            if (packet instanceof C03PacketPlayer) {
                C03PacketPlayer movement = (C03PacketPlayer) packet;
                if (movement.isMoving()) {
                    setServerPosition(movement.getPositionX(), movement.getPositionY(),
                            movement.getPositionZ());
                }
            }
            PacketHoldCoordinator.release(Direction.OUTBOUND, packet);
        }
        while ((packet = pendingInbound.poll()) != null) {
            PacketHoldCoordinator.release(Direction.INBOUND, packet);
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        if (mc.thePlayer != null && (mc.theWorld != lastWorld || !serverPosSet)) {
            lastWorld = mc.theWorld;
            setServerPosition(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
        }
        if (!pulse()) return;

        final long delay = (long) pulseDelaySetting.getValue();
        PacketHoldCoordinator.runOnEventLoop(() -> pulseCycle(delay));
    }

    /** Runs on the event loop, so the drain cannot race a live write. */
    private void pulseCycle(long delay) {
        long now = System.currentTimeMillis();
        if (now < cycleEnd) return;
        cycleEnd = now + delay;
        if (holdPhase) {
            holdPhase = false;
            drain();
        } else {
            holdPhase = true;
        }
    }

    private void rearm(long delay) {
        holdPhase = true;
        cycleEnd = System.currentTimeMillis() + delay;
        holdStartedAt = 0L;
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null) return;

        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;

        double[] pos = serverPos;
        double sx = serverPosSet ? pos[0] : mc.thePlayer.posX;
        double sy = serverPosSet ? pos[1] : mc.thePlayer.posY;
        double sz = serverPosSet ? pos[2] : mc.thePlayer.posZ;
        AxisAlignedBB bb = mc.thePlayer.getEntityBoundingBox();

        AxisAlignedBB serverBox = AxisAlignedBB.fromBounds(
                bb.minX - mc.thePlayer.posX + sx,
                bb.minY - mc.thePlayer.posY + sy,
                bb.minZ - mc.thePlayer.posZ + sz,
                bb.maxX - mc.thePlayer.posX + sx,
                bb.maxY - mc.thePlayer.posY + sy,
                bb.maxZ - mc.thePlayer.posZ + sz);
        if (RenderUtil.pointNearBox(camX, camY, camZ, serverBox, 1.2D)) return;

        int r = (Theme.ACCENT >> 16) & 0xFF;
        int g = (Theme.ACCENT >> 8) & 0xFF;
        int b = Theme.ACCENT & 0xFF;
        int a = 255;

        // Drawn the same way as the 3D ESP: a translucent fill under the outline.
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableCull();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);

        Tessellator tessellator = Tessellator.getInstance();
        double pad = 0.1D;
        AxisAlignedBB box = AxisAlignedBB.fromBounds(
                bb.minX - mc.thePlayer.posX + sx - camX - pad,
                bb.minY - mc.thePlayer.posY + sy - camY - pad,
                bb.minZ - mc.thePlayer.posZ + sz - camZ - pad,
                bb.maxX - mc.thePlayer.posX + sx - camX + pad,
                bb.maxY - mc.thePlayer.posY + sy - camY + pad,
                bb.maxZ - mc.thePlayer.posZ + sz - camZ + pad);
        RenderUtil.drawFilledBox(tessellator,
                box.minX, box.minY, box.minZ,
                box.maxX, box.maxY, box.maxZ,
                r, g, b, 100);
        RenderUtil.drawOutlinedBox(tessellator, box, r, g, b, a);

        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
    }

    private String mode() {
        return modeSetting.getValue();
    }

    private boolean pulse() {
        return MODE_PULSE.equals(mode());
    }

    private boolean holdsInbound() {
        String m = mode();
        if (MODE_PULSE.equals(m)) return holdPhase && pulseHoldsInbound();
        return MODE_INBOUND.equals(m) || MODE_BOTH.equals(m);
    }

    private boolean holdsOutbound() {
        String m = mode();
        if (MODE_PULSE.equals(m)) return holdPhase && pulseHoldsOutbound();
        return MODE_OUTBOUND.equals(m) || MODE_BOTH.equals(m);
    }

    private boolean pulseHoldsInbound() {
        String d = pulseDirectionSetting.getValue();
        return MODE_BOTH.equals(d) || MODE_INBOUND.equals(d);
    }

    private boolean pulseHoldsOutbound() {
        String d = pulseDirectionSetting.getValue();
        return MODE_BOTH.equals(d) || MODE_OUTBOUND.equals(d);
    }

    @Override
    public void onEnable() {
        lastWorld = mc.theWorld;
        serverPosSet = false;
        if (mc.thePlayer != null) {
            setServerPosition(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
        }
        holdStartedAt = 0L;

        final long delay = (long) pulseDelaySetting.getValue();
        PacketHoldCoordinator.runOnEventLoop(() -> rearm(delay));
    }

    @Override
    public void onDisable() {
        flush();
        holdPhase = true;
        cycleEnd = 0L;
    }

    /**
     * How long the current hold has lasted, in ticks, as the module list tag. It reads the
     * moment the first packet was buffered and clears again when the hold drains, so the row
     * reads "Blink 16" after sixteen ticks of held packets and drops back to "Blink" between
     * pulses. Nothing is shown before a full tick has passed: "Blink 0" would just flicker on
     * every packet.
     */
    @Override
    public String getTag() {
        if (!isEnabled()) return null;
        long started = holdStartedAt;
        if (started <= 0L) return null;
        long ticks = (System.currentTimeMillis() - started) / 50L;
        return ticks <= 0L ? null : Long.toString(ticks);
    }
}
