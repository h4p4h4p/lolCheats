package com.twocrit.module;

import com.twocrit.command.CommandManager;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.FallDistanceTracker;
import com.twocrit.util.MovementBurst;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.PacketHoldCoordinator.Direction;
import com.twocrit.util.PlayerUtil;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;

/**
 * Walks the player through solid blocks.
 *
 * <p>The collision this has to defeat is the client's own: the server only ever sees movement
 * packets. NoClip and Normal therefore clear {@code EntityPlayerSP.noClip} and stop the
 * vertical motion while the hitbox is inside a block, so the local player can walk into and
 * along the inside of a wall instead of being stopped at its face. Nothing is removed from
 * the world; the phase holds as long as the server accepts positions it cannot reach.</p>
 *
 * <p>Normal and Skip also send the Sigma 2 position packets, which exist to make the entry
 * into the block look like ordinary movement to a server that measures packet spacing. Skip
 * is the full legacy chain and is loud (about two dozen C04s per phase tick): it is for
 * NCP-era servers, not for ones that count movement packets. NoClip is the quiet mode and
 * the one worth trying first; an anticheat that simulates block collision (Intave, Grim,
 * newer Verus) will flag or set back any of these, because the movement it simulates never
 * enters the block.</p>
 *
 * <p>VClip is separate: the 1.8 server's moved-too-quickly check only bounds horizontal
 * distance, so one vertical teleport of the configured height is accepted on vanilla. It
 * clips once and switches the module off, like a command; a server with a vertical envelope
 * check catches the Y delta.</p>
 *
 * <p>BlocksMC and Vulcan are Rise's in-block modes. BlocksMC repeats a three-tick jump burst
 * while no-clipping so the hitbox climbs through the block, and uses its sneak speed. Vulcan
 * drops one block into the floor on enable, walks at its own speed while inside, and turns
 * itself off once the player is back outside. Watchdog Semi Block nudges forward by a
 * configurable amount each tick, optionally as a packet, which trades speed for smaller
 * movements. Grim holds every outgoing movement packet and sends the semi-block packets when
 * the player enters a block; disabling it releases the queue and the chosen release teleports.
 * </p>
 */
public class Phase extends Module implements PacketHoldCoordinator.Holder {

    public static final String MODE_NOCLIP = "NoClip";
    public static final String MODE_NORMAL = "Normal";
    public static final String MODE_SKIP = "Skip";
    public static final String MODE_VCLIP = "VClip";
    public static final String DIRECTION_DOWN = "Down";
    public static final String DIRECTION_UP = "Up";
    public static final String MODE_BLOCKSMC = "BlocksMC";
    public static final String MODE_VULCAN = "Vulcan";
    public static final String MODE_WATCHDOG_SEMI = "Watchdog Semi Block";
    public static final String MODE_GRIM = "Grim";
    public static final String RELEASE_SIMPLE = "Simple";
    public static final String RELEASE_DOUBLE = "Double";
    public static final String RELEASE_DESYNC = "Desync";
    public static final String RELEASE_NONE = "None";

    /**
     * The step the packet modes report per tick. It is below sprint speed, so the server sees
     * an ordinary move instead of a teleport.
     */
    private static final double PACKET_STEP = 0.3D;
    /** How far ahead of the hitbox the wall probe reaches. */
    private static final double WALL_PROBE = 0.05D;

    /**
     * Sigma 2's Skip: the Y offsets sent before every stepped position. They are part of the
     * packet shape an old NCP move handler expects, not a movement of their own.
     */
    /** BlocksMC's three-tick jump burst while the hitbox is inside a block. */
    private static final double[] BLOCKSMC_Y = {0.42D, 0.33D, 0.25D};
    /** BlocksMC's sneak speed; the mode slows to a walk instead of sprint speed. */
    private static final double BLOCKSMC_SNEAK_SPEED = 0.179D;
    /** Vulcan's horizontal speed while phased into a block. */
    private static final double VULCAN_SPEED = 0.306D;
    /** Ticks Vulcan allows outside a block before it switches itself off. */
    private static final int VULCAN_GRACE_TICKS = 2;

    private static final double[] SKIP_Y_OFFSETS = {
            -0.02500000037252903D, -0.028571428997176036D, -0.033333333830038704D,
            -0.04000000059604645D, -0.05000000074505806D, -0.06666666766007741D,
            -0.10000000149011612D, 0.0D, -0.20000000298023224D, -0.04000000059604645D,
            -0.033333333830038704D, -0.028571428997176036D, -0.02500000037252903D
    };

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_NOCLIP, MODE_NORMAL, MODE_SKIP, MODE_VCLIP, MODE_BLOCKSMC,
                    MODE_VULCAN, MODE_WATCHDOG_SEMI, MODE_GRIM}, 0);
    private final BooleanSetting sneakOnlySetting =
            new BooleanSetting("Only While Sneaking", false);
    private final ModeSetting directionSetting = new ModeSetting("Direction",
            new String[]{DIRECTION_DOWN, DIRECTION_UP}, 0);
    private final SliderSetting distanceSetting =
            new SliderSetting("Distance", 8.0D, 1.0D, 20.0D, 1.0D);
    private final ModeSetting grimReleaseSetting = new ModeSetting("Release Mode",
            new String[]{RELEASE_SIMPLE, RELEASE_DOUBLE, RELEASE_DESYNC, RELEASE_NONE}, 0);
    private final SliderSetting grimPacketsSetting =
            new SliderSetting("Semi Packets", 2.0D, 1.0D, 15.0D, 1.0D);
    private final SliderSetting semiAmountSetting =
            new SliderSetting("Semi Amount", 1.0D, 0.1D, 1.5D, 0.1D);
    private final BooleanSetting semiPacketSetting = new BooleanSetting("Semi Packet", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** The mode last seen, so a switch while enabled can reset the mode's state. */
    private String lastMode;
    /** BlocksMC's position in the three-tick jump burst. */
    private int blocksMcStep;
    /** Whether Vulcan has entered its block since it was enabled. */
    private boolean vulcanEntered;
    /** Ticks Vulcan has spent outside a block, bounded by the grace above. */
    private int vulcanOutTicks;
    /** Whether Grim has sent its semi packets for this activation. */
    private boolean grimSemiSent;
    /** True while Grim should hold outgoing movement packets. */
    private volatile boolean grimHolding;
    private final ArrayDeque<Packet> grimHeld = new ArrayDeque<Packet>();

    /** True while this module is the one holding the player's noClip flag. */
    private boolean noClipOwned;
    /** The value noClip had before the module took it, restored on disable. */
    private boolean noClipBefore;
    /** The entity the flag was taken from; a respawn must not inherit it. */
    private EntityPlayerSP noClipHolder;
    /** The height the player entered the current block at, or NaN when not inside one. */
    private double holdY = Double.NaN;

    public Phase() {
        super("Phase", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(sneakOnlySetting);
        settings.add(directionSetting);
        settings.add(distanceSetting);
        settings.add(grimReleaseSetting);
        settings.add(grimPacketsSetting);
        settings.add(semiAmountSetting);
        settings.add(semiPacketSetting);
        PacketHoldCoordinator.register("Phase.grim", Direction.OUTBOUND, 130, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Runs before the player update, so the collision override and the gravity freeze apply
     * to this tick's movement.
     */
    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null) {
            releaseNoClip();
            grimHolding = false;
            return;
        }
        syncMode(player);

        // VClip clips once on enable, and Grim holds movement instead of owning noClip.
        if (MODE_VCLIP.equals(mode()) || MODE_GRIM.equals(mode())) {
            releaseNoClip();
            grimHolding = MODE_GRIM.equals(mode())
                    && (!sneakOnlySetting.getValue() || player.isSneaking());
            return;
        }

        if (sneakOnlySetting.getValue() && !player.isSneaking()) {
            releaseNoClip();
            grimHolding = false;
            return;
        }
        // Semi Block is a gradual push, not a collision override; it must keep collisions.
        if (MODE_WATCHDOG_SEMI.equals(mode())) {
            releaseNoClip();
            grimHolding = false;
            return;
        }

        grimHolding = false;
        ownNoClip(player);
    }

    /** Applies the state of a mode the module was switched to while it stayed enabled. */
    private void syncMode(EntityPlayerSP player) {
        String current = mode();
        if (current.equals(lastMode)) return;
        onModeChanged(lastMode, current, player);
        lastMode = current;
    }

    private void onModeChanged(String previous, String current, EntityPlayerSP player) {
        blocksMcStep = 0;
        vulcanEntered = false;
        vulcanOutTicks = 0;
        holdY = Double.NaN;
        if (MODE_GRIM.equals(previous)) {
            grimHolding = false;
            flushGrim();
        }
        grimSemiSent = false;
        if (MODE_GRIM.equals(current)) grimHolding = true;
        else if (MODE_VULCAN.equals(current)) enterVulcan(player);
    }

    /**
     * Runs after the player has moved and before the tick's own movement packet, which is
     * where the phase packets have to sit to stay in front of it.
     */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null) return;
        if (MODE_VCLIP.equals(mode())) return;
        if (sneakOnlySetting.getValue() && !player.isSneaking()) return;

        if (MODE_GRIM.equals(mode())) {
            grimTick(player);
            return;
        }
        if (MODE_BLOCKSMC.equals(mode())) {
            blocksMcTick(player);
            return;
        }
        if (MODE_VULCAN.equals(mode())) {
            vulcanTick(player);
            return;
        }

        freezeInsideBlock(player);

        if (MODE_WATCHDOG_SEMI.equals(mode())) {
            watchdogSemiTick(player);
            return;
        }

        double[] direction = inputDirection(player);
        if (direction == null || !pressingIntoWall(player, direction)) return;

        if (MODE_NORMAL.equals(mode())) {
            sendNormal(player, direction);
        } else if (MODE_SKIP.equals(mode())) {
            sendSkip(player, direction);
        }
    }

    /**
     * NoClip takes the collision flag away from the entity and keeps it until the module is
     * disabled. Gravity still runs before this event, so the player sinks a little every tick
     * while standing inside a block; the entry height is remembered and put back before the
     * tick's packet is built. Rising is allowed, so holding jump climbs through the block.
     */
    private void freezeInsideBlock(EntityPlayerSP player) {
        if (!insideBlock(player)) {
            holdY = Double.NaN;
            return;
        }

        if (Double.isNaN(holdY)) {
            holdY = player.posY;
        } else if (player.posY < holdY) {
            player.setPosition(player.posX, holdY, player.posZ);
        } else {
            holdY = player.posY;
        }

        player.motionY = 0.0D;
        player.onGround = true;
        player.fallDistance = 0.0F;
    }

    /** Sigma 2's Normal: one step into the wall, then a small drop that re-seats the move. */
    private void sendNormal(EntityPlayerSP player, double[] direction) {
        if (mc.getNetHandler() == null) return;

        double x = player.posX + direction[0] * PACKET_STEP;
        double z = player.posZ + direction[1] * PACKET_STEP;
        double y = player.posY;

        MovementBurst.begin();
        try {
            send(x, y, z, false);
            send(player.posX, y - 0.09D, player.posZ, false);
        } finally {
            MovementBurst.end();
        }
        player.setPosition(x, y, z);
    }

    /**
     * Sigma 2's Skip: a stepped position chain with the Y offsets above, a ground-marked
     * packet at the starting spot, and the real step as the last position. The intermediate
     * packets are what the old NCP move handler was reading.
     */
    private void sendSkip(EntityPlayerSP player, double[] direction) {
        if (mc.getNetHandler() == null) return;

        double x = player.posX;
        double y = player.posY;
        double z = player.posZ;
        double stepX = direction[0] * PACKET_STEP;
        double stepZ = direction[1] * PACKET_STEP;

        MovementBurst.begin();
        try {
            for (int i = 0; i < SKIP_Y_OFFSETS.length; i++) {
                send(x, y + SKIP_Y_OFFSETS[i], z, false);
                send(x + stepX * i, player.getEntityBoundingBox().minY, z + stepZ * i, false);
            }
            send(x, y, z, true);
            player.setPosition(x + stepX, y, z + stepZ);
            send(x + stepX, player.getEntityBoundingBox().minY, z + stepZ, false);
        } finally {
            MovementBurst.end();
        }
    }

    /**
     * BlocksMC: while the hitbox is inside a block, repeat the three Y boosts so the player
     * climbs through it, and slow to the mode's sneak speed instead of sprinting.
     */
    private void blocksMcTick(EntityPlayerSP player) {
        if (!insideBlock(player)) {
            blocksMcStep = 0;
            return;
        }

        player.motionY = BLOCKSMC_Y[blocksMcStep];
        blocksMcStep = (blocksMcStep + 1) % BLOCKSMC_Y.length;
        player.onGround = true;
        player.fallDistance = 0.0F;
        if (player.isSneaking() && PlayerUtil.isMoving(player)) {
            PlayerUtil.strafe(player, BLOCKSMC_SNEAK_SPEED);
        }
    }

    /**
     * Vulcan: hold the player inside the block it was dropped into, at the mode's speed, and
     * switch off once it has been outside long enough that the phase is no longer holding.
     */
    private void vulcanTick(EntityPlayerSP player) {
        if (!insideBlock(player)) {
            if (vulcanEntered && ++vulcanOutTicks > VULCAN_GRACE_TICKS) setEnabled(false);
            return;
        }

        vulcanEntered = true;
        vulcanOutTicks = 0;
        player.motionY = 0.0D;
        player.onGround = true;
        player.fallDistance = 0.0F;
        if (PlayerUtil.isMoving(player)) PlayerUtil.strafe(player, VULCAN_SPEED);
    }

    /**
     * Watchdog Semi Block: move the hitbox forward by the configured amount each tick, either
     * locally or as a position packet. It is slower than NoClip but sends smaller movements.
     */
    private void watchdogSemiTick(EntityPlayerSP player) {
        double[] direction = inputDirection(player);
        if (direction == null) return;
        if (!insideBlock(player) && !pressingIntoWall(player, direction)) return;

        double amount = semiAmountSetting.getValue();
        double x = player.posX + direction[0] * amount;
        double z = player.posZ + direction[1] * amount;
        if (semiPacketSetting.getValue()) {
            send(x, player.posY, z, player.onGround);
        } else {
            player.setPosition(x, player.posY, z);
        }
        player.motionX = 0.0D;
        player.motionZ = 0.0D;
    }

    /** Grim: once inside a block, send the configured number of semi-block packets. */
    private void grimTick(EntityPlayerSP player) {
        if (grimSemiSent || !insideBlock(player)) return;

        int packets = Math.max(1, (int) Math.round(grimPacketsSetting.getValue()));
        for (int i = 0; i < packets; i++) {
            PacketHoldCoordinator.release(Direction.OUTBOUND,
                    new C03PacketPlayer.C06PacketPlayerPosLook(player.posX, player.posY,
                            player.posZ, player.rotationYaw, player.rotationPitch,
                            player.onGround));
        }
        grimSemiSent = true;
    }

    /** Drops the last block into the floor; Vulcan needs the player to be standing. */
    private boolean enterVulcan(EntityPlayerSP player) {
        if (player == null || !player.onGround) return false;

        player.setPosition(player.posX, player.posY - 1.0D, player.posZ);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.fallDistance = 0.0F;
        FallDistanceTracker.reset();
        return true;
    }

    /**
     * Releases Grim's held queue, optionally after the release teleports that make the server
     * see a desync instead of a clean stop. The teleports and the queue go through the hold
     * coordinator's own writer, so they pass the hold handler in this order.
     */
    private void releaseGrim(boolean teleport) {
        grimHolding = false;
        EntityPlayerSP player = mc.thePlayer;
        if (teleport && grimSemiSent && player != null && mc.getNetHandler() != null) {
            double x = player.posX;
            double y = player.posY;
            double z = player.posZ;
            float yaw = player.rotationYaw;
            float pitch = player.rotationPitch;
            boolean onGround = player.onGround;
            String release = grimReleaseSetting.getValue();
            if (RELEASE_SIMPLE.equals(release)) {
                releaseAt(x - 5000.0D, y, z - 5000.0D, yaw, pitch, false);
                releaseAt(x, y, z, yaw, pitch, onGround);
            } else if (RELEASE_DOUBLE.equals(release)) {
                releaseAt(x - 5000.0D, y, z - 5000.0D, yaw, pitch, false);
                releaseAt(x + 5000.0D, y, z + 5000.0D, yaw, pitch, false);
                releaseAt(x, y, z, yaw, pitch, onGround);
            } else if (RELEASE_DESYNC.equals(release)) {
                releaseAt(x, y + 0.0625D, z, yaw, pitch, false);
                releaseAt(x, y, z, yaw, pitch, false);
                releaseAt(x, y + 0.03125D, z, yaw, pitch, true);
                releaseAt(x, y, z, yaw, pitch, onGround);
            }
        }
        grimSemiSent = false;
        flushGrim();
    }

    private void releaseAt(double x, double y, double z, float yaw, float pitch,
                           boolean onGround) {
        PacketHoldCoordinator.release(Direction.OUTBOUND,
                new C03PacketPlayer.C06PacketPlayerPosLook(x, y, z, yaw, pitch, onGround));
    }

    private void flushGrim() {
        PacketHoldCoordinator.runOnEventLoop(this::drainGrim);
    }

    private void drainGrim() {
        ArrayDeque<Packet> pending;
        synchronized (grimHeld) {
            if (grimHeld.isEmpty()) return;
            pending = new ArrayDeque<Packet>(grimHeld);
            grimHeld.clear();
        }
        Packet packet;
        while ((packet = pending.poll()) != null) {
            PacketHoldCoordinator.release(Direction.OUTBOUND, packet);
        }
    }

    private boolean hasHeldGrimPackets() {
        synchronized (grimHeld) {
            return !grimHeld.isEmpty();
        }
    }

    /** One vertical clip; the server accepts the Y jump on vanilla and never bounds it. */
    private void clipVertical() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;

        double distance = distanceSetting.getValue();
        double y = DIRECTION_UP.equals(directionSetting.getValue()) ? distance : -distance;
        player.setPosition(player.posX, player.posY + y, player.posZ);
        player.motionY = 0.0D;
        player.fallDistance = 0.0F;
        FallDistanceTracker.reset();
    }

    private void ownNoClip(EntityPlayerSP player) {
        if (!noClipOwned) {
            noClipBefore = player.noClip;
            noClipHolder = player;
            noClipOwned = true;
        }
        player.noClip = true;
    }

    private void releaseNoClip() {
        holdY = Double.NaN;
        if (!noClipOwned) return;
        noClipOwned = false;
        EntityPlayerSP player = noClipHolder;
        noClipHolder = null;
        if (player != null && mc.thePlayer == player) player.noClip = noClipBefore;
    }

    /**
     * The movement direction from the player's own input and yaw, as a unit vector. It is
     * read from the input rather than motionX/Z because a player pressed into a wall has
     * already had both motion components zeroed by the client.
     */
    private double[] inputDirection(EntityPlayerSP player) {
        if (player.movementInput == null) return null;

        float forward = player.movementInput.moveForward;
        float strafe = player.movementInput.moveStrafe;
        if (forward == 0.0F && strafe == 0.0F) return null;

        double length = Math.sqrt(forward * forward + strafe * strafe);
        forward /= length;
        strafe /= length;

        double yaw = Math.toRadians(player.rotationYaw);
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        return new double[]{strafe * cos - forward * sin, forward * cos + strafe * sin};
    }

    /**
     * Probes just in front of the hitbox. This has to be a world query, not the player's
     * collision flag: with noClip on, the entity's own collision checks never run and the
     * flag is stale.
     */
    private boolean pressingIntoWall(EntityPlayerSP player, double[] direction) {
        AxisAlignedBB probe = player.getEntityBoundingBox()
                .offset(direction[0] * WALL_PROBE, 0.0D, direction[1] * WALL_PROBE);
        return !mc.theWorld.getCollidingBoundingBoxes(player, probe).isEmpty();
    }

    /** True when any block's collision box overlaps the player's hitbox. */
    private boolean insideBlock(EntityPlayerSP player) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        int minX = MathHelper.floor_double(box.minX);
        int maxX = MathHelper.floor_double(box.maxX);
        int minY = MathHelper.floor_double(box.minY);
        int maxY = MathHelper.floor_double(box.maxY);
        int minZ = MathHelper.floor_double(box.minZ);
        int maxZ = MathHelper.floor_double(box.maxZ);

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    IBlockState state = mc.theWorld.getBlockState(pos);
                    Block block = state.getBlock();
                    AxisAlignedBB collision =
                            block.getCollisionBoundingBox(mc.theWorld, pos, state);
                    if (collision != null && box.intersectsWith(collision)) return true;
                }
            }
        }
        return false;
    }

    private void send(double x, double y, double z, boolean onGround) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(
                new C03PacketPlayer.C04PacketPlayerPosition(x, y, z, onGround));
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == directionSetting || setting == distanceSetting) {
            return MODE_VCLIP.equals(mode());
        }
        if (setting == grimReleaseSetting || setting == grimPacketsSetting) {
            return MODE_GRIM.equals(mode());
        }
        if (setting == semiAmountSetting || setting == semiPacketSetting) {
            return MODE_WATCHDOG_SEMI.equals(mode());
        }
        if (setting == sneakOnlySetting) return !MODE_VCLIP.equals(mode());
        return true;
    }

    @Override
    public boolean holds(Direction direction) {
        return direction == Direction.OUTBOUND && grimHolding;
    }

    @Override
    public boolean hold(Direction direction, Packet packet) {
        if (direction != Direction.OUTBOUND || !(packet instanceof C03PacketPlayer)) {
            return false;
        }
        synchronized (grimHeld) {
            grimHeld.add(packet);
        }
        return true;
    }

    @Override
    public void flush() {
        flushGrim();
    }

    @Override
    public void discard() {
        synchronized (grimHeld) {
            grimHeld.clear();
        }
        grimHolding = false;
    }

    @Override
    public void reset() {
        discard();
        grimSemiSent = false;
    }

    private String mode() {
        return modeSetting.getValue();
    }

    @Override
    public String getTag() {
        return mode();
    }

    @Override
    public void onEnable() {
        noClipOwned = false;
        noClipHolder = null;
        holdY = Double.NaN;
        EntityPlayerSP player = mc.thePlayer;
        noClipBefore = player != null && player.noClip;

        blocksMcStep = 0;
        vulcanEntered = false;
        vulcanOutTicks = 0;
        grimSemiSent = false;
        lastMode = mode();
        grimHolding = MODE_GRIM.equals(mode());

        if (MODE_VCLIP.equals(mode())) {
            clipVertical();
            // A clip is a one-shot action, like the command; staying on would not repeat it.
            setEnabled(false);
            return;
        }
        if (MODE_VULCAN.equals(mode()) && !enterVulcan(player)) {
            CommandManager.sendMessage(
                    "\u00a77[\u00a7fPhase\u00a77] \u00a7cVulcan needs you on the ground.");
            setEnabled(false);
        }
    }

    @Override
    public void onDisable() {
        releaseNoClip();
        noClipBefore = false;
        blocksMcStep = 0;
        vulcanEntered = false;
        vulcanOutTicks = 0;
        if (grimSemiSent || grimHolding || hasHeldGrimPackets()) {
            releaseGrim(true);
        } else {
            grimSemiSent = false;
        }
    }
}
