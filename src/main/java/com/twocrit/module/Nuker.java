package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.PacketBus;
import com.twocrit.util.RenderUtil;
import com.twocrit.util.RotationManager;
import com.twocrit.util.RotationUtil;
import com.twocrit.util.SilentLook;
import net.minecraft.block.Block;
import net.minecraft.block.BlockAir;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Nuker breaks the beds around the player. It is a port of Rise's Breaker, the bed-focused
 * version of Rise's Nuker.
 *
 * <p>Rise's Nuker walks a block cube and sends its dig packets directly instead of driving the
 * mouse; its Breaker is the bed-focused version of the same idea, and this module is a port of
 * the Breaker. Both modes send the C07 START/STOP pair themselves. Normal sends it for the bed
 * it has chosen after the number of ticks vanilla's own accumulator would have needed, so the
 * break takes the bed's real hardness and the server sees an ordinary dig. Instant sends the
 * same pair for every bed in range at once, which the server applies in one go, and then waits
 * Delay ticks before the next pulse.</p>
 *
 * <p>Normal does not go through {@code PlayerControllerMP}. Vanilla calls
 * {@code resetBlockRemoving()} on every tick the attack key is up, and that sends
 * ABORT_DESTROY_BLOCK and zeroes the accumulator, so a module that drives the controller while
 * the player is not holding left click aborts its own dig twenty times a second. The module
 * therefore owns the dig session: one START, the same hardness-based wait, one STOP, and an
 * ABORT when the target is dropped before the break finishes.</p>
 *
 * <p>The rest of the module is the rule set around that break:</p>
 *
 * <ul>
 * <li><b>Through Walls</b> off restricts the scan to beds the client can actually see, tested
 * with a ray from the eyes to the bed's own collision box, instead of every bed in the cube.</li>
 * <li><b>Empty Surrounding</b> first checks whether the bed has any open space beside it or one
 * block up. A bed walled in on every side has none, so the softest surrounding block is broken
 * instead to open it up; Rise does the same and lets that target be the module's block for the
 * next pulse.</li>
 * <li><b>Heypixel</b> narrows that surrounding search to the block directly above the bed,
 * which is the only direction the server's beds are exposed from in Rise's use of it.</li>
 * <li><b>Keep Progress</b> keeps the target for 2.5 more blocks once a
 * dig has started, and pauses the dig instead of resetting it, so drifting back and forth
 * across the range edge does not cost the progress already made.</li>
 * <li><b>Cancel Velocity</b> drops the server's knockback while a bed is being broken, which
 * keeps the player from being pushed off the bed mid-dig. <b>Hold Velocity</b> holds those
 * pushes instead and delivers them once the bed is gone, the setting
 * Rise adds for servers that expect the hit to move the player eventually.</li>
 * <li><b>Ground Spoof</b> rewrites the onGround flag of the C03 packets that follow a
 * dig packet until the player lands again. Vanilla divides dig speed by five while airborne;
 * Rise spoofs the flag around its break for the same reason.</li>
 * <li><b>Show Progress</b> draws the dig's progress as a rising box on the bed and a
 * small bar under the crosshair.</li>
 * <li><b>Rotate</b> aims silently through {@link SilentLook}. <b>Start/Stop Only</b> keeps that
 * aim off the ticks in between, so the server only sees the look that
 * starts the dig and the one just before it completes, as Rise's own rotation setting does.</li>
 * <li><b>Own Bed Safety</b> stops the module while the player is within 35 blocks of their
 * spawn bed, so a respawn point is never mined by accident.</li>
 * <li><b>Air Slowdown</b> on keeps vanilla's five-times slower digging while airborne; off
 * counts the break at the grounded speed, which is what Rise does for its Normal mode. The
 * server still times the dig from the onGround flag it actually receives, so pair this with
 * Ground Spoof where the server enforces the air penalty.</li>
 * <li><b>Stand Position</b> searches for a spot with a solid floor and two blocks of
 * air from which the bed is still inside Range, and draws it in green.</li>
 * </ul>
 *
 * <p>Two parts of Rise's class are not settings here. Its Movement Correction dropdown chooses
 * how the walk follows a silent aim, and this client already decides that once, in the MoveFix
 * module, which {@link SilentLook} consults; a second per-module copy would fight it. Its
 * Attack While Breaking flag is read by Rise's KillAura only, and lolCheats' Aura already
 * attacks independently of a running dig, so there is nothing to gate.</p>
 */
public class Nuker extends Module {

    public static final String MODE_NORMAL = "Normal";
    public static final String MODE_INSTANT = "Instant";

    // Mode and Range stay at the top; the rest are grouped so an expanded module reads as a
    // few sections instead of a seventeen-row list. Labels are kept short for the panel width;
    // the config keys stay the old full names so existing saved settings keep loading.
    private static final String TARGET_GROUP = "Target";
    private static final String BREAKING_GROUP = "Breaking";
    private static final String VELOCITY_GROUP = "Velocity";
    private static final String ROTATION_GROUP = "Rotation";
    private static final String BYPASS_GROUP = "Bypass";
    private static final String VISUALS_GROUP = "Visuals";

    private static final String INBOUND_LISTENER = "NukerIn";
    private static final String OUTBOUND_LISTENER = "NukerOut";
    private static final int PACKET_PRIORITY = 20;

    /** Extra reach a dig keeps once it has started, matching Rise's 2.5 block margin. */
    private static final double KEEP_PROGRESS_MARGIN = 2.5D;
    /** Rise refuses to break anything this close to the spot a far teleport moved the player to. */
    private static final double OWN_BED_RADIUS = 35.0D;
    /** A server teleport has to move the player at least this far to become that spot. */
    private static final double WHITELIST_TRIGGER_DISTANCE = 40.0D;
    private static final int STAND_REFRESH_TICKS = 10;
    /** Ticks to wait for the server to remove the broken bed before trying another. */
    private static final int BREAK_COOLDOWN_TICKS = 10;

    private static final int PROGRESS_COLOR = 0xFFFF4F6E;
    private static final int STAND_COLOR = 0xFF55FF88;

    private final ModeSetting modeSetting =
            new ModeSetting("Mode", new String[]{MODE_NORMAL, MODE_INSTANT}, 0);
    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 4.5D, 1.0D, 6.0D, 0.1D);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", true);
    private final BooleanSetting emptySurroundingSetting =
            new BooleanSetting("Empty Surrounding", false);
    private final BooleanSetting showStandSetting =
            new BooleanSetting("Stand Position", "Show Best Stand Position", false);
    private final BooleanSetting heypixelSetting = new BooleanSetting("Heypixel", false);
    private final BooleanSetting keepProgressSetting =
            new BooleanSetting("Keep Progress",
                    "Keep Break Progress When Out Of Range", true);
    private final BooleanSetting cancelVelocitySetting =
            new BooleanSetting("Cancel Velocity", "Cancel Velocity Whilst Breaking", true);
    private final BooleanSetting holdVelocitySetting =
            new BooleanSetting("Hold Velocity",
                    "Delay Velocity Until Bed Broken", false);
    private final BooleanSetting watchdogGroundSetting =
            new BooleanSetting("Ground Spoof", "Watchdog Ground Spoof", false);
    private final BooleanSetting showProgressSetting =
            new BooleanSetting("Show Progress", "Show Breaker Percentage", true);
    private final BooleanSetting rotateSetting = new BooleanSetting("Rotate", true);
    private final BooleanSetting onlyRotateSetting =
            new BooleanSetting("Start/Stop Only",
                    "Only Rotate at Start and Stop", true);
    private final BooleanSetting whitelistBedSetting =
            new BooleanSetting("Own Bed Safety", "Whitelist Own Bed", true);
    private final BooleanSetting slowDownInAirSetting =
            new BooleanSetting("Air Slowdown", "Slow Down In Air", true);
    private final BooleanSetting swingSetting = new BooleanSetting("Swing", true);
    /** Rise's Breaker waits 20 ticks after an instant break before starting the next bed. */
    private final SliderSetting delaySetting =
            new SliderSetting("Delay", 20.0D, 0.0D, 40.0D, 1.0D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<BlockPos> beds = new ArrayList<BlockPos>();
    /** Knockback held by Hold Velocity; drained on the client thread. */
    private final List<Packet> heldVelocity =
            Collections.synchronizedList(new ArrayList<Packet>());

    /** Read on the packet thread. */
    private volatile boolean active;
    private volatile boolean breaking;
    private volatile boolean cancelVelocity;
    private volatile boolean holdVelocity;
    private volatile boolean spoofGroundWanted;
    private volatile int playerId = -1;
    /** Written by the teleport listener on the channel's thread, read by the client tick. */
    private volatile BlockPos whitelistPoint;

    /** Normal mode's current bed or opening block. Instant mode's nearest bed for the aim. */
    private BlockPos target;
    /** The block the module has sent START_DESTROY_BLOCK for, or null between digs. */
    private BlockPos digging;
    /** Ticks the current dig has run, and how many its hardness needs. */
    private int digElapsed;
    private int digTicks;
    /** Set after a STOP so the module waits for the server's block change before retrying. */
    private int digCooldown;

    /** Cleared when the client really lands, after a dig packet asked for a ground spoof. */
    private volatile boolean groundSpoof;

    private float aimYaw;
    private float aimPitch;
    private BlockPos aimBlock;
    private Vec3 aimPoint;

    private BlockPos standPosition;
    private BlockPos standTarget;
    private int standRefresh;
    private int delayTicks;

    public Nuker() {
        super("Nuker", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(rangeSetting);
        settings.add(throughWallsSetting);
        settings.add(emptySurroundingSetting);
        settings.add(heypixelSetting);
        settings.add(whitelistBedSetting);
        settings.add(keepProgressSetting);
        settings.add(swingSetting);
        settings.add(delaySetting);
        settings.add(cancelVelocitySetting);
        settings.add(holdVelocitySetting);
        settings.add(rotateSetting);
        settings.add(onlyRotateSetting);
        settings.add(watchdogGroundSetting);
        settings.add(slowDownInAirSetting);
        settings.add(showStandSetting);
        settings.add(showProgressSetting);

        throughWallsSetting.setGroup(TARGET_GROUP);
        emptySurroundingSetting.setGroup(TARGET_GROUP);
        heypixelSetting.setGroup(TARGET_GROUP);
        whitelistBedSetting.setGroup(TARGET_GROUP);
        keepProgressSetting.setGroup(BREAKING_GROUP);
        swingSetting.setGroup(BREAKING_GROUP);
        delaySetting.setGroup(BREAKING_GROUP);
        cancelVelocitySetting.setGroup(VELOCITY_GROUP);
        holdVelocitySetting.setGroup(VELOCITY_GROUP);
        rotateSetting.setGroup(ROTATION_GROUP);
        onlyRotateSetting.setGroup(ROTATION_GROUP);
        watchdogGroundSetting.setGroup(BYPASS_GROUP);
        slowDownInAirSetting.setGroup(BYPASS_GROUP);
        showStandSetting.setGroup(VISUALS_GROUP);
        showProgressSetting.setGroup(VISUALS_GROUP);
        MinecraftForge.EVENT_BUS.register(this);
        PacketBus.subscribe(INBOUND_LISTENER, PacketBus.Direction.INBOUND, PACKET_PRIORITY,
                this::onInbound);
        PacketBus.subscribe(OUTBOUND_LISTENER, PacketBus.Direction.OUTBOUND, PACKET_PRIORITY,
                this::onOutbound);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        boolean normal = !instant();
        if (setting == delaySetting) return !normal;
        if (setting == onlyRotateSetting) return normal && rotateSetting.getValue();
        if (setting == heypixelSetting) return normal && emptySurroundingSetting.getValue();
        if (setting == emptySurroundingSetting || setting == keepProgressSetting
                || setting == showStandSetting || setting == slowDownInAirSetting
                || setting == showProgressSetting) {
            return normal;
        }
        return true;
    }

    @Override
    public String getTag() {
        return modeSetting.getDisplayValue();
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_NORMAL : mode;
    }

    private boolean instant() {
        return MODE_INSTANT.equals(mode());
    }

    /** Picks this tick's target before the player moves, so the aim uses the pre-move eyes. */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        snapshotSettings();

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null
                || player.isDead || player.isSpectator()) {
            reset();
            return;
        }
        playerId = player.getEntityId();
        if (player.onGround) groundSpoof = false;
        if (!spoofGroundWanted) groundSpoof = false;

        if (mc.currentScreen != null) {
            breaking = false;
            releaseVelocity();
            return;
        }

        if (instant()) tickInstant(player);
        else tickNormal(player);

        // A hold only lives while a break does; a push must not stay stuck in the bus.
        if (!breaking) releaseVelocity();
    }

    /** Values the packet listeners read; they run on Netty's thread, off the config objects. */
    private void snapshotSettings() {
        active = true;
        cancelVelocity = cancelVelocitySetting.getValue();
        holdVelocity = holdVelocitySetting.getValue();
        spoofGroundWanted = watchdogGroundSetting.getValue();
    }

    private void tickInstant(EntityPlayerSP player) {
        digging = null;
        standPosition = null;
        standTarget = null;

        if (delayTicks > 0) {
            delayTicks--;
            target = null;
            beds.clear();
            breaking = false;
            return;
        }
        if (ownBedBlocked(player)) {
            target = null;
            beds.clear();
            breaking = false;
            return;
        }

        beds.clear();
        collectBeds(player, beds);
        target = nearestBed(player, beds);
        breaking = !beds.isEmpty();
        if (target != null) aimAt(target);
    }

    private void tickNormal(EntityPlayerSP player) {
        if (digCooldown > 0) {
            digCooldown--;
            breaking = false;
            return;
        }

        if (target != null && !isValidTarget(target)) finishBreak();
        if (target != null && distanceToBox(player.getPositionEyes(1.0F), target) > dropRange()) {
            finishBreak();
        }

        if (target == null) {
            if (ownBedBlocked(player)) {
                beds.clear();
                breaking = false;
                standPosition = null;
                return;
            }
            beds.clear();
            collectBeds(player, beds);
            target = chooseTarget(player, beds);
            digging = null;
            standTarget = null;
            standPosition = null;
        }

        if (target == null) {
            breaking = false;
            standPosition = null;
            return;
        }

        breaking = true;
        if (!isInRange(player, target)) {
            // Keep the dig session open, but stop counting ticks until the bed is back in reach.
            standPosition = null;
            return;
        }
        aimAt(target);
        refreshStandPosition();
    }

    /** Runs in the window where a silent aim has been installed but the packet is not built. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player) return;
        if (mc.theWorld == null || mc.playerController == null) return;
        if (delayTicks > 0 || mc.currentScreen != null || !breaking) return;

        if (instant()) {
            if (beds.isEmpty()) return;
        } else {
            if (target == null || !isInRange(player, target)) return;
            if (!shouldRotate()) {
                breakTargets();
                return;
            }
        }

        // A silent aim and the break it justifies have to leave in the same tick. When the
        // claim is lost the dig still goes out: 1.8 judges a dig by distance, not by look.
        if (rotateSetting.getValue() && !player.isRiding()
                && RotationManager.request("Nuker", CombatArbiter.PRIORITY_MOVEMENT,
                aimYaw, aimPitch, true)) {
            SilentLook.afterAim(this::breakTargets);
            return;
        }
        breakTargets();
    }

    private void breakTargets() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.currentScreen != null) return;

        if (instant()) {
            nukeBeds(player);
            return;
        }
        if (target == null || !isInRange(player, target)) return;
        digBed(player, target);
    }

    /**
     * Rise's Breaker's Instant mode: one C07 START/STOP pair per bed. The server applies the
     * pair immediately, so the client never starts a dig and nothing has to be ticked.
     */
    private void nukeBeds(EntityPlayerSP player) {
        if (mc.getNetHandler() != null) {
            for (int i = 0; i < beds.size(); i++) {
                BlockPos pos = beds.get(i);
                if (!isBed(pos) || !isInRange(player, pos)) continue;
                sendDig(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, pos);
                sendDig(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK, pos);
                if (swingSetting.getValue()) player.swingItem();
            }
        }
        beds.clear();
        target = null;
        digging = null;
        digElapsed = 0;
        breaking = false;
        delayTicks = Math.max(0, (int) Math.round(delaySetting.getValue()));
        // The beds these pushes belonged to are gone, so the held knockback can land now.
        releaseVelocity();
    }

    /**
     * Normal mode: one START, the ticks the bed's relative hardness needs, one STOP. That is
     * the same pair vanilla sends for a held click, at the same tick, without the controller
     * aborting it because the attack key is up.
     */
    private void digBed(EntityPlayerSP player, BlockPos pos) {
        if (digging == null || !digging.equals(pos)) {
            digging = pos;
            digElapsed = 0;
            digTicks = requiredTicks(player, pos);
            sendDig(C07PacketPlayerDigging.Action.START_DESTROY_BLOCK, pos);
            if (swingSetting.getValue()) player.swingItem();
            // The click tick only opens the session; vanilla's first damage tick is next
            // tick, so counting this one would send STOP a tick early.
            return;
        }

        digElapsed++;
        if (swingSetting.getValue()) player.swingItem();
        if (digElapsed < digTicks) return;

        sendDig(C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK, pos);
        digging = null;
        digElapsed = 0;
        digCooldown = BREAK_COOLDOWN_TICKS;
        // The break the held pushes belonged to has been sent; they can land now.
        releaseVelocity();
    }

    /**
     * Ticks vanilla's accumulator would take for this block: it adds the block's relative
     * hardness every tick and finishes at 1.0. Air Slowdown off measures the hardness with
     * the player counted as standing, which removes vanilla's five-times air penalty from the
     * count.
     */
    private int requiredTicks(EntityPlayerSP player, BlockPos pos) {
        boolean spoofGround = !slowDownInAirSetting.getValue() && !player.onGround;
        boolean wasOnGround = player.onGround;
        if (spoofGround) player.onGround = true;
        float relative;
        try {
            relative = blockAt(pos).getPlayerRelativeBlockHardness(player, mc.theWorld, pos);
        } finally {
            if (spoofGround) player.onGround = wasOnGround;
        }
        if (relative <= 1.0E-4F) return 1;
        return Math.max(1, (int) Math.ceil(1.0F / relative));
    }

    private void sendDig(C07PacketPlayerDigging.Action action, BlockPos pos) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(action, pos,
                action == C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK
                        ? EnumFacing.DOWN : EnumFacing.UP));
    }

    /** Ends a dig the module started without finishing it, as vanilla's ABORT would. */
    private void abortDig() {
        if (digging == null) return;
        sendDig(C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, digging);
        digging = null;
        digElapsed = 0;
    }

    /** Every bed block inside Range, filtered by the visibility rule. */
    private void collectBeds(EntityPlayerSP player, List<BlockPos> out) {
        double range = range();
        int radius = (int) Math.ceil(range);
        int baseX = MathHelper.floor_double(player.posX);
        int baseY = MathHelper.floor_double(player.posY);
        int baseZ = MathHelper.floor_double(player.posZ);
        Vec3 eyes = player.getPositionEyes(1.0F);

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = new BlockPos(baseX + dx, baseY + dy, baseZ + dz);
                    if (!isBed(pos)) continue;
                    if (distanceToBox(eyes, pos) > range) continue;
                    if (!throughWallsSetting.getValue() && !isVisible(eyes, pos)) continue;
                    out.add(pos);
                }
            }
        }
    }

    /**
     * A bed is visible when the ray to the point the module would aim at reaches the bed
     * itself. The bed's collision box is only nine sixteenths tall, so the ray uses that box
     * instead of the block centre, which would pass over the bed and hit the floor behind it.
     */
    private boolean isVisible(Vec3 eyes, BlockPos pos) {
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes, aimPoint(pos), false, true,
                false);
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                && isBed(hit.getBlockPos());
    }

    /** The nearest bed, or with Empty Surrounding on the block that has to be opened first. */
    private BlockPos chooseTarget(EntityPlayerSP player, List<BlockPos> candidates) {
        BlockPos bed = nearestBed(player, candidates);
        if (bed == null) return null;
        if (!emptySurroundingSetting.getValue()) return bed;
        if (hasOpenSurrounding(bed)) return bed;
        return softestNeighbour(bed);
    }

    private BlockPos nearestBed(EntityPlayerSP player, List<BlockPos> candidates) {
        if (candidates.isEmpty()) return null;
        Vec3 eyes = player.getPositionEyes(1.0F);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < candidates.size(); i++) {
            BlockPos pos = candidates.get(i);
            double distance = distanceToBox(eyes, pos);
            if (distance > bestDistance) continue;
            bestDistance = distance;
            best = pos;
        }
        return best;
    }

    /**
     * Whether any block beside the bed or one block up is air or a liquid. Rise treats a bed
     * with no such space as walled in and opens it before mining the bed itself.
     */
    private boolean hasOpenSurrounding(BlockPos bed) {
        int horizontal = heypixelSetting.getValue() ? 0 : 4;
        int minY = heypixelSetting.getValue() ? 1 : 0;
        for (int dx = -horizontal; dx <= horizontal; dx++) {
            for (int dz = -horizontal; dz <= horizontal; dz++) {
                for (int dy = minY; dy <= 1; dy++) {
                    BlockPos pos = bed.add(dx, dy, dz);
                    if (pos.equals(bed)) continue;
                    Block block = blockAt(pos);
                    if (block instanceof BlockAir || block instanceof BlockLiquid) return true;
                }
            }
        }
        return false;
    }

    /** The softest surrounding block the player can reach, used to open a walled-in bed. */
    private BlockPos softestNeighbour(BlockPos bed) {
        double range = range();
        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        int horizontal = heypixelSetting.getValue() ? 0 : 4;
        int minY = heypixelSetting.getValue() ? 1 : 0;
        BlockPos best = null;
        float bestHardness = Float.MAX_VALUE;

        for (int dx = -horizontal; dx <= horizontal; dx++) {
            for (int dz = -horizontal; dz <= horizontal; dz++) {
                for (int dy = minY; dy <= 1; dy++) {
                    BlockPos pos = bed.add(dx, dy, dz);
                    if (pos.equals(bed)) continue;
                    Block block = blockAt(pos);
                    if (block instanceof BlockAir || block instanceof BlockLiquid
                            || block instanceof BlockBed) {
                        continue;
                    }
                    float hardness = block.getBlockHardness(mc.theWorld, pos);
                    if (hardness < 0.0F || hardness >= bestHardness) continue;
                    if (distanceToBox(eyes, pos) > range) continue;
                    best = pos;
                    bestHardness = hardness;
                }
            }
        }
        return best;
    }

    private void aimAt(BlockPos pos) {
        float[] aim = RotationUtil.getRotations(aimPoint(pos));
        aimYaw = aim[0];
        aimPitch = aim[1];
    }

    /**
     * The point this module aims at, cached per block: the centre of the block's collision box
     * with Rise's small jitter inside it, so repeated digs at the same bed keep one aim rather
     * than twitching every tick.
     */
    private Vec3 aimPoint(BlockPos pos) {
        if (aimPoint != null && pos.equals(aimBlock)) return aimPoint;

        AxisAlignedBB box = collisionBox(pos);
        double x = (box.minX + box.maxX) * 0.5D
                + (Math.random() - 0.5D) * (box.maxX - box.minX) * 0.4D;
        double y = (box.minY + box.maxY) * 0.5D
                + (Math.random() - 0.5D) * (box.maxY - box.minY) * 0.4D;
        double z = (box.minZ + box.maxZ) * 0.5D
                + (Math.random() - 0.5D) * (box.maxZ - box.minZ) * 0.4D;
        aimPoint = new Vec3(x, y, z);
        aimBlock = pos;
        return aimPoint;
    }

    /**
     * Rise only turns the aim on the tick a dig starts and the tick just before it finishes
     * when Start/Stop Only is on; every tick in between is sent at the rotation
     * the server already holds.
     */
    private boolean shouldRotate() {
        if (!rotateSetting.getValue()) return false;
        if (!onlyRotateSetting.getValue() || instant()) return true;
        return digging == null || digElapsed >= digTicks - 1;
    }

    /** Searches for a spot with a solid floor and two blocks of air that can reach the bed. */
    private void refreshStandPosition() {
        if (!showStandSetting.getValue() || target == null) {
            standPosition = null;
            standTarget = null;
            return;
        }
        if (target.equals(standTarget) && standRefresh > 0) {
            standRefresh--;
            return;
        }
        standTarget = target;
        standRefresh = STAND_REFRESH_TICKS;
        standPosition = findStandPosition(target);
    }

    private BlockPos findStandPosition(BlockPos bed) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;

        int radius = (int) Math.ceil(range()) + 1;
        double eyeHeight = player.getEyeHeight();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos feet = bed.add(dx, dy, dz);
                    if (!mc.theWorld.isAirBlock(feet) || !mc.theWorld.isAirBlock(feet.up())) {
                        continue;
                    }
                    if (!isSolidGround(feet.down())) continue;
                    Vec3 eyes = new Vec3(feet.getX() + 0.5D, feet.getY() + eyeHeight,
                            feet.getZ() + 0.5D);
                    if (distanceToBox(eyes, bed) > range()) continue;
                    double score = player.getDistanceSq(feet.getX() + 0.5D, feet.getY(),
                            feet.getZ() + 0.5D);
                    if (score >= bestScore) continue;
                    bestScore = score;
                    best = feet;
                }
            }
        }
        return best;
    }

    private boolean isSolidGround(BlockPos pos) {
        return blockAt(pos).getMaterial().isSolid();
    }

    /**
     * Rise refuses every bed while the player is within 35 blocks of the spot a far server
     * teleport moved them to, so a home or spawn bed is never mined by accident. Rise reads
     * that spot from the teleport packet; the client's own respawn point is not used, because
     * servers do not always send it.
     */
    private boolean ownBedBlocked(EntityPlayerSP player) {
        if (!whitelistBedSetting.getValue()) return false;
        BlockPos point = whitelistPoint;
        if (point == null) return false;
        return player.getDistanceSq(point.getX(), point.getY(), point.getZ())
                < OWN_BED_RADIUS * OWN_BED_RADIUS;
    }

    private boolean isValidTarget(BlockPos pos) {
        if (isBed(pos)) return true;
        if (!emptySurroundingSetting.getValue()) return false;
        Block block = blockAt(pos);
        return !(block instanceof BlockAir) && !(block instanceof BlockLiquid);
    }

    private boolean isBed(BlockPos pos) {
        return mc.theWorld != null && mc.theWorld.getBlockState(pos).getBlock() instanceof BlockBed;
    }

    private Block blockAt(BlockPos pos) {
        return mc.theWorld.getBlockState(pos).getBlock();
    }

    private AxisAlignedBB collisionBox(BlockPos pos) {
        IBlockState state = mc.theWorld.getBlockState(pos);
        AxisAlignedBB box = state.getBlock().getCollisionBoundingBox(mc.theWorld, pos, state);
        if (box != null) return box;
        return new AxisAlignedBB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1.0D, pos.getY() + 1.0D, pos.getZ() + 1.0D);
    }

    private double distanceToBox(Vec3 point, BlockPos pos) {
        AxisAlignedBB box = collisionBox(pos);
        double dx = Math.max(box.minX - point.xCoord, Math.max(0.0D, point.xCoord - box.maxX));
        double dy = Math.max(box.minY - point.yCoord, Math.max(0.0D, point.yCoord - box.maxY));
        double dz = Math.max(box.minZ - point.zCoord, Math.max(0.0D, point.zCoord - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean isInRange(EntityPlayerSP player, BlockPos pos) {
        return distanceToBox(player.getPositionEyes(1.0F), pos) <= range();
    }

    private double range() {
        return rangeSetting.getValue();
    }

    private double dropRange() {
        return range() + (keepProgressSetting.getValue() ? KEEP_PROGRESS_MARGIN : 0.0D);
    }

    private float progress() {
        if (instant()) return beds.isEmpty() ? 0.0F : 1.0F;
        if (digging == null || digTicks <= 0) return 0.0F;
        return MathHelper.clamp_float(digElapsed / (float) digTicks, 0.0F, 1.0F);
    }

    /**
     * Runs on the channel's event loop and reads two packets. A far set-back stores the spot
     * the server moved the player to, which is what Whitelist Own Bed protects. While a bed is
     * being broken, the local player's knockback is dropped, or held for Delay Velocity Until
     * Bed Broken. It only touches the settings snapshot and the volatile state.
     */
    private void onInbound(PacketBus.Event event) {
        if (!active) return;
        Packet packet = event.packet();

        if (packet instanceof S08PacketPlayerPosLook) {
            S08PacketPlayerPosLook teleport = (S08PacketPlayerPosLook) packet;
            EntityPlayerSP player = mc.thePlayer;
            // A small correction is not a new home; Rise only keeps a teleport past 40 blocks.
            if (player != null && player.getDistance(teleport.getX(), teleport.getY(),
                    teleport.getZ()) > WHITELIST_TRIGGER_DISTANCE) {
                whitelistPoint = new BlockPos(teleport.getX(), teleport.getY(), teleport.getZ());
            }
            return;
        }

        if (!breaking) return;
        if (!(packet instanceof S12PacketEntityVelocity)) return;
        S12PacketEntityVelocity velocity = (S12PacketEntityVelocity) packet;
        int id = playerId;
        if (id < 0 || velocity.getEntityID() != id) return;

        if (holdVelocity) {
            heldVelocity.add(packet);
            event.cancel();
            return;
        }
        if (cancelVelocity) event.cancel();
    }

    /**
     * Ground Spoof: a dig packet arms the spoof, and every C03 after it reports the
     * player as standing until the player really lands. Rebuilding the packet keeps its exact
     * subclass and values, so only the ground flag changes.
     */
    private void onOutbound(PacketBus.Event event) {
        if (!active) return;
        Packet packet = event.packet();

        if (packet instanceof C07PacketPlayerDigging) {
            C07PacketPlayerDigging.Action action =
                    ((C07PacketPlayerDigging) packet).getStatus();
            if (spoofGroundWanted && (action
                    == C07PacketPlayerDigging.Action.START_DESTROY_BLOCK
                    || action == C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK)) {
                groundSpoof = true;
            }
            return;
        }
        if (packet instanceof C03PacketPlayer && groundSpoof) {
            event.replace(withGround((C03PacketPlayer) packet));
        }
    }

    private static Packet withGround(C03PacketPlayer packet) {
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            return new C03PacketPlayer.C06PacketPlayerPosLook(packet.getPositionX(),
                    packet.getPositionY(), packet.getPositionZ(), packet.getYaw(),
                    packet.getPitch(), true);
        }
        if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            return new C03PacketPlayer.C04PacketPlayerPosition(packet.getPositionX(),
                    packet.getPositionY(), packet.getPositionZ(), true);
        }
        if (packet instanceof C03PacketPlayer.C05PacketPlayerLook) {
            return new C03PacketPlayer.C05PacketPlayerLook(packet.getYaw(), packet.getPitch(),
                    true);
        }
        return new C03PacketPlayer(true);
    }

    /** Sends every held push now that the bed it belonged to is gone. */
    private void releaseVelocity() {
        List<Packet> release;
        synchronized (heldVelocity) {
            if (heldVelocity.isEmpty()) return;
            release = new ArrayList<Packet>(heldVelocity);
            heldVelocity.clear();
        }
        for (int i = 0; i < release.size(); i++) {
            PacketBus.deliver(release.get(i));
        }
    }

    /** The break that owned the target is over: clear it and let any held push land. */
    private void finishBreak() {
        abortDig();
        target = null;
        digCooldown = 0;
        standPosition = null;
        standTarget = null;
        breaking = false;
        releaseVelocity();
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;

        BlockPos stand = standPosition;
        if (stand != null) {
            AxisAlignedBB box = new AxisAlignedBB(stand.getX() + 0.05D, stand.getY(),
                    stand.getZ() + 0.05D, stand.getX() + 0.95D, stand.getY() + 1.8D,
                    stand.getZ() + 0.95D);
            EspRenderer.renderWorldBox(box, EspRenderer.MODE_3D, STAND_COLOR, false, false, 40);
        }

        BlockPos bed = target;
        float progress = showProgressSetting.getValue() ? progress() : 0.0F;
        if (bed != null && progress > 0.0F) {
            AxisAlignedBB box = new AxisAlignedBB(bed.getX(), bed.getY(), bed.getZ(),
                    bed.getX() + 1.0D, bed.getY() + 0.02D + progress, bed.getZ() + 1.0D);
            EspRenderer.renderWorldBox(box, EspRenderer.MODE_3D, PROGRESS_COLOR, false, false, 120);
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || !showProgressSetting.getValue() || target == null) return;

        float progress = progress();
        if (progress <= 0.0F) return;

        ScaledResolution resolution = new ScaledResolution(mc);
        int width = 80;
        int height = 4;
        int x = resolution.getScaledWidth() / 2 - width / 2;
        int y = resolution.getScaledHeight() / 2 + 26;

        RenderUtil.drawRect(x - 1, y - 1, width + 2, height + 2, 0x90000000);
        RenderUtil.drawRect(x, y, width * Math.min(1.0F, progress), height, PROGRESS_COLOR);
        String label = Math.round(progress * 100.0F) + "%";
        RenderUtil.drawString(label, x + (width - RenderUtil.getTextWidth(label)) / 2.0F,
                y + height + 2, 0xFFFFFFFF);
    }

    @Override
    public void onEnable() {
        reset();
        active = true;
        snapshotSettings();
    }

    @Override
    public void onDisable() {
        reset();
        active = false;
    }

    private void reset() {
        // A world change has no connection to abort on, and the position would be stale.
        if (mc.thePlayer != null && mc.theWorld != null) {
            abortDig();
        } else {
            digging = null;
            digElapsed = 0;
        }
        target = null;
        digCooldown = 0;
        digTicks = 0;
        beds.clear();
        standPosition = null;
        standTarget = null;
        aimBlock = null;
        aimPoint = null;
        delayTicks = 0;
        breaking = false;
        groundSpoof = false;
        releaseVelocity();
    }
}
