package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.PacketHoldCoordinator;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.init.Blocks;
import net.minecraft.network.Packet;
import net.minecraft.network.ThreadQuickExitException;
import net.minecraft.network.play.server.S23PacketBlockChange;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

/**
 * Briefly withholds block removals close to the player.
 *
 * <p>Only incoming S23 block changes that turn a nearby collidable block into air are held.
 * The client keeps its floor for a moment, giving the player time to move before the removal
 * is applied. Anything farther away passes through immediately, and all other packets are
 * untouched.</p>
 */
public class AntiSpleef extends Module implements PacketHoldCoordinator.Holder {

    private static final int FILL_ALPHA = 60;

    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 4.0D, 1.0D, 8.0D, 1.0D);
    private final SliderSetting timeoutSetting =
            new SliderSetting("Timeout", 1.0D, 0.1D, 5.0D, 0.1D);
    private final ColorSetting colorSetting = new ColorSetting("Color", 0xFFFF4444);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Object lock = new Object();
    private final Deque<HeldBlock> held = new ArrayDeque<HeldBlock>();

    /**
     * Set by observe() before the coordinator chooses an owner for the same packet. The event
     * loop is serial, so the hold callback sees the value for its own packet.
     */
    private volatile boolean wantHold;
    private volatile boolean holding;
    private WorldClient lastWorld;

    public AntiSpleef() {
        super("AntiSpleef", Category.EXPLOITS);
        settings.add(rangeSetting);
        settings.add(timeoutSetting);
        settings.add(colorSetting);
        settings.add(throughWallsSetting);
        PacketHoldCoordinator.register("AntiSpleef", PacketHoldCoordinator.Direction.INBOUND,
                90, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public String getTag() {
        return Math.round(timeoutSetting.getValue() * 1000.0D) + "ms";
    }

    @Override
    public boolean holds(PacketHoldCoordinator.Direction direction) {
        return direction == PacketHoldCoordinator.Direction.INBOUND && isEnabled()
                && (holding || wantHold);
    }

    @Override
    public boolean hold(PacketHoldCoordinator.Direction direction, Packet packet) {
        if (direction != PacketHoldCoordinator.Direction.INBOUND || !isEnabled()) return false;

        boolean candidate = wantHold;
        wantHold = false;
        if (!candidate || !(packet instanceof S23PacketBlockChange)) return false;

        AxisAlignedBB box = collisionBox((S23PacketBlockChange) packet);
        if (box == null) return false;
        WorldClient world = mc.theWorld;
        if (world == null) return false;

        synchronized (lock) {
            held.addLast(new HeldBlock(packet, box, world, System.currentTimeMillis()));
            holding = true;
        }
        return true;
    }

    @Override
    public void observe(PacketHoldCoordinator.Direction direction, Packet packet) {
        if (direction != PacketHoldCoordinator.Direction.INBOUND || !isEnabled()) return;
        wantHold = packet instanceof S23PacketBlockChange
                && isCandidate((S23PacketBlockChange) packet);
    }

    private boolean isCandidate(S23PacketBlockChange packet) {
        if (mc.theWorld == null || mc.thePlayer == null) return false;
        if (packet.getBlockState().getBlock() != Blocks.air) return false;

        AxisAlignedBB box = collisionBox(packet);
        if (box == null) return false;
        double range = rangeSetting.getValue();
        return distanceSq(mc.thePlayer.getEntityBoundingBox(), box) <= range * range;
    }

    private AxisAlignedBB collisionBox(S23PacketBlockChange packet) {
        if (mc.theWorld == null) return null;
        BlockPos pos = packet.getBlockPosition();
        IBlockState oldState = mc.theWorld.getBlockState(pos);
        if (oldState.getBlock() == Blocks.air) return null;
        return oldState.getBlock().getCollisionBoundingBox(mc.theWorld, pos, oldState);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        WorldClient world = mc.theWorld;
        if (player == null || world == null) {
            discard();
            lastWorld = null;
            return;
        }
        if (world != lastWorld) {
            discard();
            lastWorld = world;
            return;
        }

        long now = System.currentTimeMillis();
        long timeout = Math.max(1L, Math.round(timeoutSetting.getValue() * 1000.0D));
        double range = rangeSetting.getValue();
        double rangeSquared = range * range;
        List<HeldBlock> release = new ArrayList<HeldBlock>();

        synchronized (lock) {
            Iterator<HeldBlock> iterator = held.iterator();
            while (iterator.hasNext()) {
                HeldBlock entry = iterator.next();
                boolean expired = now - entry.createdAt >= timeout;
                boolean outOfRange = distanceSq(player.getEntityBoundingBox(), entry.box)
                        > rangeSquared;
                if (!expired && !outOfRange) continue;

                iterator.remove();
                release.add(entry);
            }
            if (held.isEmpty()) holding = false;
        }
        apply(release);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;

        List<AxisAlignedBB> boxes = new ArrayList<AxisAlignedBB>();
        synchronized (lock) {
            if (held.isEmpty()) return;
            for (HeldBlock entry : held) boxes.add(entry.box);
        }

        boolean throughWalls = throughWallsSetting.getValue();
        int color = colorSetting.getValue();
        EspRenderer.beginWorldBatch(throughWalls);
        try {
            for (AxisAlignedBB box : boxes) {
                EspRenderer.renderWorldBox(box, EspRenderer.MODE_3D, color, throughWalls,
                        false, FILL_ALPHA);
            }
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    @Override
    public void flush() {
        List<HeldBlock> pending;
        synchronized (lock) {
            if (held.isEmpty()) {
                holding = false;
                wantHold = false;
                return;
            }
            pending = new ArrayList<HeldBlock>(held);
            held.clear();
            holding = false;
            wantHold = false;
        }
        apply(pending);
    }

    @Override
    public void discard() {
        synchronized (lock) {
            held.clear();
            holding = false;
            wantHold = false;
        }
    }

    @Override
    public void reset() {
        discard();
        lastWorld = null;
    }

    private void apply(List<HeldBlock> packets) {
        if (packets.isEmpty()) return;
        NetHandlerPlayClient netHandler = mc.getNetHandler();
        if (netHandler == null || mc.theWorld == null || mc.thePlayer == null) return;

        for (HeldBlock entry : packets) {
            // A queue that survived a world switch must never be applied to the new world.
            if (entry.world != mc.theWorld) continue;
            try {
                entry.packet.processPacket(netHandler);
            } catch (ThreadQuickExitException ignored) {
                // A delayed packet can race a world or entity teardown.
            }
        }
    }

    private static double distanceSq(AxisAlignedBB first, AxisAlignedBB second) {
        double dx = Math.max(Math.max(first.minX - second.maxX, second.minX - first.maxX), 0.0D);
        double dy = Math.max(Math.max(first.minY - second.maxY, second.minY - first.maxY), 0.0D);
        double dz = Math.max(Math.max(first.minZ - second.maxZ, second.minZ - first.maxZ), 0.0D);
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    public void onEnable() {
        discard();
        lastWorld = mc.theWorld;
    }

    @Override
    public void onDisable() {
        flush();
        lastWorld = null;
    }

    private static final class HeldBlock {

        final Packet packet;
        final AxisAlignedBB box;
        final WorldClient world;
        final long createdAt;

        HeldBlock(Packet packet, AxisAlignedBB box, WorldClient world, long createdAt) {
            this.packet = packet;
            this.box = box;
            this.world = world;
            this.createdAt = createdAt;
        }
    }
}
