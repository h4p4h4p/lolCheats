package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * LiquidBounce's NoRotateSet, ported to lolCheats as NoRotate.
 *
 * <p>The bus sees {@code S08PacketPlayerPosLook} before {@code NetHandlerPlayClient} does and
 * replaces it with a packet whose yaw and pitch are the player's own rotation and which carries
 * no relative-rotation flags. The handler therefore applies the player's own angles, so a
 * teleport or lag-back moves the player but never snaps the camera. {@code Ignore On Spawn}
 * still lets the first rotation after spawn through.</p>
 *
 * <p>Two modes are available:</p>
 * <ul>
 *   <li><b>Force</b>: the confirmation packet the handler sends back reports the player's own
 *   rotation, so the server keeps the direction the player was already facing.</li>
 *   <li><b>SilentAccept</b>: the camera and the client's player rotation stay where they are,
 *   but the outgoing confirmation packet is rewritten once with the rotation the server asked
 *   for. The server therefore records the new direction without the camera moving. The one
 *   confirmation belonging to this S08 is recognised by arming the rewrite from the packet's
 *   own getters, which the handler calls immediately before it sends that confirmation.</li>
 * </ul>
 *
 * <p>Relative rotation flags are stripped from the packet the handler sees, so it cannot rotate
 * the camera, but SilentAccept keeps the original flag state and resolves it against the live
 * player rotation before writing the absolute angles into the confirmation.</p>
 */
public class NoRotate extends Module {

    private static final String FORCE = "Force";
    private static final String SILENT_ACCEPT = "SilentAccept";

    private static final String INBOUND_LISTENER = "NoRotate.inbound";
    private static final String OUTBOUND_LISTENER = "NoRotate.outbound";

    private final ModeSetting modeSetting =
            new ModeSetting("Mode", new String[]{FORCE, SILENT_ACCEPT}, 0);
    private final BooleanSetting ignoreOnSpawnSetting =
            new BooleanSetting("Ignore On Spawn", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Fallback angles if the packet is applied while there is no player. */
    private float savedYaw;
    private float savedPitch;

    /**
     * Confirmations waiting to be rewritten for SilentAccept. The handler calls the packet's
     * getters and then sends its C06 on the client thread, so the queue order is the order of
     * the S08 packets. The outbound listener consumes one entry per C06.
     */
    private final ConcurrentLinkedQueue<PendingAccept> pendingAccepts =
            new ConcurrentLinkedQueue<PendingAccept>();

    private final PacketBus.Listener inboundListener = event -> {
        if (!isEnabled() || !(event.packet() instanceof S08PacketPlayerPosLook)) return;

        EntityPlayerSP player = mc.thePlayer;
        // LiquidBounce's shouldModify: an initial spawn rotation is allowed through on request.
        if (ignoreOnSpawnSetting.getValue() && (player == null || player.ticksExisted == 0)) return;

        S08PacketPlayerPosLook packet = (S08PacketPlayerPosLook) event.packet();
        if (player != null) {
            savedYaw = player.rotationYaw;
            savedPitch = player.rotationPitch;
        }

        Set<S08PacketPlayerPosLook.EnumFlags> originalFlags = packet.func_179834_f();
        boolean relativeX = originalFlags.contains(S08PacketPlayerPosLook.EnumFlags.X);
        boolean relativeY = originalFlags.contains(S08PacketPlayerPosLook.EnumFlags.Y);
        boolean relativeZ = originalFlags.contains(S08PacketPlayerPosLook.EnumFlags.Z);
        boolean relativeYaw = originalFlags.contains(S08PacketPlayerPosLook.EnumFlags.Y_ROT);
        boolean relativePitch = originalFlags.contains(S08PacketPlayerPosLook.EnumFlags.X_ROT);

        boolean silentAccept = silentAccept();
        if (!silentAccept) pendingAccepts.clear();

        // The rotation flags make the handler add the packet's angles to the player's own; drop
        // them so the absolute angles below are applied as they are.
        Set<S08PacketPlayerPosLook.EnumFlags> flags =
                EnumSet.noneOf(S08PacketPlayerPosLook.EnumFlags.class);
        flags.addAll(originalFlags);
        flags.remove(S08PacketPlayerPosLook.EnumFlags.Y_ROT);
        flags.remove(S08PacketPlayerPosLook.EnumFlags.X_ROT);

        PendingAccept pending = silentAccept
                ? new PendingAccept(packet.getX(), packet.getY(), packet.getZ(),
                        relativeX, relativeY, relativeZ,
                        packet.getYaw(), packet.getPitch(), relativeYaw, relativePitch)
                : null;
        event.replace(new NoRotatePacket(this, packet.getX(), packet.getY(), packet.getZ(),
                savedYaw, savedPitch, flags, pending));
    };

    private final PacketBus.Listener outboundListener = event -> {
        if (!isEnabled()) return;
        if (!silentAccept()) {
            // A mode switch back to Force must not leave an old accept waiting for a C06.
            pendingAccepts.clear();
            return;
        }
        if (!(event.packet() instanceof C03PacketPlayer.C06PacketPlayerPosLook)) return;

        C03PacketPlayer.C06PacketPlayerPosLook packet =
                (C03PacketPlayer.C06PacketPlayerPosLook) event.packet();
        PendingAccept pending = null;
        for (PendingAccept candidate : pendingAccepts) {
            if (candidate.matches(packet)) {
                pending = candidate;
                break;
            }
        }
        if (pending == null || !pendingAccepts.remove(pending)) return;

        EntityPlayerSP player = mc.thePlayer;
        float yaw = pending.serverYaw;
        float pitch = pending.serverPitch;
        if (player != null) {
            if (pending.relativeYaw) yaw += player.rotationYaw;
            if (pending.relativePitch) pitch += player.rotationPitch;
        }
        if (pitch > 90.0F) pitch = 90.0F;
        if (pitch < -90.0F) pitch = -90.0F;

        // The position and ground flag are the handler's; only the rotation is replaced. The
        // camera and the player's own rotation were left untouched by the inbound replacement.
        event.replace(new C03PacketPlayer.C06PacketPlayerPosLook(
                packet.getPositionX(), packet.getPositionY(), packet.getPositionZ(),
                yaw, pitch, packet.isOnGround()));
    };

    private boolean subscribed;

    public NoRotate() {
        super("NoRotate", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(ignoreOnSpawnSetting);
    }

    private boolean silentAccept() {
        return SILENT_ACCEPT.equals(modeSetting.getValue());
    }

    @Override
    public void onEnable() {
        if (subscribed) return;
        subscribed = true;
        pendingAccepts.clear();
        PacketBus.subscribe(INBOUND_LISTENER, PacketBus.Direction.INBOUND, 0, inboundListener);
        PacketBus.subscribe(OUTBOUND_LISTENER, PacketBus.Direction.OUTBOUND, 0, outboundListener);
    }

    @Override
    public void onDisable() {
        if (!subscribed) return;
        subscribed = false;
        pendingAccepts.clear();
        PacketBus.unsubscribe(INBOUND_LISTENER);
        PacketBus.unsubscribe(OUTBOUND_LISTENER);
    }

    /**
     * An S08 that reports the rotation the player has at the moment the handler reads it. Netty
     * processes packets on the event loop and the handler is queued to the client thread, so the
     * angles must not be frozen when the packet arrives: a captured angle can already be a frame
     * out of date and would pull the camera back. Position and flags are untouched.
     *
     * <p>For SilentAccept, the first getter call queues the original server rotation for the
     * outbound listener. The handler calls a getter just before it sends its C06, so that
     * confirmation is the next one written and gets the server's angles instead of the camera's.</p>
     */
    private static final class NoRotatePacket extends S08PacketPlayerPosLook {

        private final NoRotate owner;
        private final PendingAccept pending;
        private boolean pendingQueued;

        NoRotatePacket(NoRotate owner, double x, double y, double z, float yaw, float pitch,
                       Set<EnumFlags> flags, PendingAccept pending) {
            super(x, y, z, yaw, pitch, flags);
            this.owner = owner;
            this.pending = pending;
        }

        @Override
        public float getYaw() {
            arm();
            EntityPlayerSP player = Minecraft.getMinecraft().thePlayer;
            return player == null ? super.getYaw() : player.rotationYaw;
        }

        @Override
        public float getPitch() {
            arm();
            EntityPlayerSP player = Minecraft.getMinecraft().thePlayer;
            return player == null ? super.getPitch() : player.rotationPitch;
        }

        private void arm() {
            if (pendingQueued || pending == null) return;
            EntityPlayerSP player = Minecraft.getMinecraft().thePlayer;
            // The handler has not applied the position yet; resolving the relative
            // position here gives the exact position its confirmation will carry.
            if (player == null || !pending.resolveExpectedPosition(player)) return;
            pendingQueued = true;
            owner.pendingAccepts.add(pending);
        }
    }

    /** The server rotation and position from one SilentAccept S08, still packet-relative. */
    private static final class PendingAccept {

        private final double packetX;
        private final double packetY;
        private final double packetZ;
        private final boolean relativeX;
        private final boolean relativeY;
        private final boolean relativeZ;
        private final float serverYaw;
        private final float serverPitch;
        private final boolean relativeYaw;
        private final boolean relativePitch;

        private double expectedX;
        private double expectedY;
        private double expectedZ;
        private boolean hasExpectedPosition;

        PendingAccept(double packetX, double packetY, double packetZ,
                      boolean relativeX, boolean relativeY, boolean relativeZ,
                      float serverYaw, float serverPitch,
                      boolean relativeYaw, boolean relativePitch) {
            this.packetX = packetX;
            this.packetY = packetY;
            this.packetZ = packetZ;
            this.relativeX = relativeX;
            this.relativeY = relativeY;
            this.relativeZ = relativeZ;
            this.serverYaw = serverYaw;
            this.serverPitch = serverPitch;
            this.relativeYaw = relativeYaw;
            this.relativePitch = relativePitch;
        }

        private boolean resolveExpectedPosition(EntityPlayerSP player) {
            expectedX = packetX + (relativeX ? player.posX : 0.0D);
            expectedY = packetY + (relativeY ? player.posY : 0.0D);
            expectedZ = packetZ + (relativeZ ? player.posZ : 0.0D);
            hasExpectedPosition = true;
            return true;
        }

        /** True for the C06 the S08 handler sends for this packet. */
        private boolean matches(C03PacketPlayer.C06PacketPlayerPosLook packet) {
            return hasExpectedPosition
                    && !packet.isOnGround()
                    && Math.abs(packet.getPositionX() - expectedX) < 1.0E-4D
                    && Math.abs(packet.getPositionY() - expectedY) < 1.0E-4D
                    && Math.abs(packet.getPositionZ() - expectedZ) < 1.0E-4D;
        }
    }
}
