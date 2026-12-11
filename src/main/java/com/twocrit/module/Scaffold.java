package com.twocrit.module;

import com.twocrit.module.scaffold.PlacementFinder;
import com.twocrit.module.scaffold.ScaffoldEasing;
import com.twocrit.module.scaffold.ScaffoldPrediction;
import com.twocrit.module.scaffold.ScaffoldRender;
import com.twocrit.module.scaffold.ScaffoldSettings;
import com.twocrit.settings.Setting;
import com.twocrit.util.ClickArbiter;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.InventoryStateTracker;
import com.twocrit.util.RotationManager;
import com.twocrit.util.RotationUtil;
import com.twocrit.util.SlotSpoofer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockStairs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coolware's Scaffold, ported onto TwoCrit's event and silent-rotation plumbing.
 *
 * <p>The public source this follows is {@code cooldood-dev/Project-Coolware}'s movement
 * Scaffold: the same target scan, the same GCD brute-force rotation search, the same tower and
 * keep-Y stage machine, Telly_Plus's ground and air phases, slot switching and previous-block
 * fade, plus Rise's next-tick feet prediction and Expand look-ahead. One structural difference
 * is where a placement leaves: Coolware sets its rotation in a rotation event and clicks in a
 * player-update event; this client carries the aim in SilentLook's movement-packet window and
 * places with the aim the server already holds, from the position of its last movement packet,
 * exactly like the Builder. A manual click waits for the C03 that carries its own aim.</p>
 *
 * <p>Every Scaffold aim uses MoveFix's Silent correction, like Coolware's Movement Fix. The
 * walk stays on the camera direction while the server receives the block rotation, so the
 * player does not drift into the block the aim points at.</p>
 */
public class Scaffold extends Module {

    private static final Minecraft mc = Minecraft.getMinecraft();

    private final ScaffoldSettings options = new ScaffoldSettings();
    private final ScaffoldRender renderer = new ScaffoldRender(this);

    private static final Map<Block, Boolean> INTERACTABLE_CACHE = new ConcurrentHashMap<>();

    /** Coolware's shouldScaffold latch: conditions passed and the module has switched on. */
    private boolean active;
    private boolean manualPlaceRequest;
    private boolean didPlace;

    /** A slot change held back because this tick already placed a block. */
    private int pendingSlot = -1;
    /** True once this tick's click has placed, so the following C09 waits for the next tick. */
    private boolean placedThisTick;

    private int lastPlaceStack = -1;
    private boolean overridingSneak;
    /** This tick's solved aim: where the next placement is going. */
    private BlockTarget targetBlock;
    /** The solve armed for the next tick's click, aimed in the packet sent this tick. */
    private BlockTarget clickTarget;
    /** Feet at the start of the player tick, which is the position the server holds. */
    private Vec3 tickFeet;
    private boolean solvedThisTick;
    private boolean manualPlace;
    private int blocksPlaced;
    private int tellyTicksCounter;
    private int tellyPlaceDelayCounter;
    private boolean tellyBlockPlaced = true;
    private int tellyForwardTicksCount = -1;
    private boolean lastJump;
    private float diagonalSpinYaw;
    private boolean wasDiagonal;
    private int tellyPlusGroundBlocksPlaced;
    private float lastPlacedDeltaX = -1.0F;

    private int stage;
    private int startY = 256;
    private boolean shouldKeepY;
    private int tellyKeepY = 256;
    private boolean shouldTower;

    private int groundTicks;
    private int airTicks;
    private Rotation rotationForPacket;

    private int directRestoreSlot = -1;
    private int directSlot = -1;
    private int previousPerspective;
    private boolean f5Applied;
    private boolean scaffoldSpoof;
    /** The aim yaw of the last successful placement, for the duplicate-rotation check. */
    private float lastPlacedYaw = Float.NaN;
    private boolean sprintKeySuppressed;
    private static boolean sprintSuppressed;

    public Scaffold() {
        super("Scaffold", Category.MOVEMENT);
        settings.addAll(options.getSettings());
        MinecraftForge.EVENT_BUS.register(this);
    }

    public ScaffoldSettings getOptions() {
        return options;
    }

    /** Sprint modules must not re-enable sprint while Scaffold's Sprint mode is None. */
    public static boolean isSprintSuppressed() {
        return sprintSuppressed;
    }

    // ---- HUD and Builder ---------------------------------------------------

    public int getPlacedBlocks() {
        return blocksPlaced;
    }

    /** Builder yields its placement while this module has a click armed for the next tick. */
    public boolean isPlaceReady() {
        return isEnabled() && active && clickTarget != null;
    }

    /** Whether the HUD draws the Scaffold block counter row while this module is on. */
    public boolean showsBlockCounter() {
        return options.blockCounter.getValue();
    }

    public int placeableBlocks() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return 0;
        if (mc.playerController != null
                && mc.playerController.getCurrentGameType() == WorldSettings.GameType.CREATIVE) {
            return Integer.MAX_VALUE;
        }
        int total = 0;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.inventory.mainInventory[slot];
            if (isValidBlock(stack)) total += stack.stackSize;
        }
        return total;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        return options.isVisible(setting);
    }

    @Override
    public String getTag() {
        return options.rotate.getValue() ? options.bridgingMode.getValue() : "No Rotate";
    }

    // ---- Tick ---------------------------------------------------------------

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) {
            clearSprintControl();
            if (active) deactivate();
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null
                || player.isDead || player.isSpectator()) {
            clearSprintControl();
            if (active) deactivate();
            return;
        }
        if (mc.currentScreen != null) {
            clearSprintControl();
            manualPlaceRequest = false;
            clickTarget = null;
            manualPlace = false;
            return;
        }
        // Vanilla's own held-use path must not place a second block beside the module's
        // click. It is pinned before the input loop runs, so the delay is already above zero
        // when Minecraft checks its right-click this tick. Only while a placement is running:
        // a held Silent swap leaves the server on the block slot even when the module is idle,
        // and pinning every tick would swallow the player's own right clicks.
        if (active || clickTarget != null) {
            suppressVanillaUse();
        }
        if (!conditions()) {
            if (active) deactivate();
            return;
        }
        WorldSettings.GameType type = mc.playerController.getCurrentGameType();
        if (type == WorldSettings.GameType.ADVENTURE || type == WorldSettings.GameType.SPECTATOR) {
            setEnabled(false);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null
                || mc.currentScreen != null || mc.playerController == null
                || player.isDead || player.isSpectator()) {
            return;
        }

        if (!conditions()) {
            if (active) deactivate();
            return;
        }

        // MovementUtil's counters, sampled before the player update that will consume them.
        if (player.onGround) {
            groundTicks++;
            airTicks = 0;
        } else {
            airTicks++;
            groundTicks = 0;
        }

        // The server still stands where this tick started: last tick's movement packet is
        // the last one it has. The click below is judged from this position.
        tickFeet = player.getPositionVector();
        solvedThisTick = false;
        placedThisTick = false;
        // A swap solved after last tick's placement happens here, before this tick's C08. The
        // server sees the new slot first; no C09 follows the placement packet.
        applyPendingSlot();

        // The solve armed at the end of the previous tick clicks here, before vanilla moves
        // the player: this is the position the movement packet the aim was solved with has
        // put the server at, and the world already contains the block the last click placed.
        if (!manualPlaceRequest && active && clickTarget != null) {
            placePending(player);
        }
        clickTarget = null;

        onKeyInput(player);
        onPlayerUpdate(player);
    }

    private void onKeyInput(EntityPlayerSP player) {
        if (!active || player.movementInput == null) return;
        tellyForwardTicksCount = player.onGround && tellyBlockPlaced
                ? tellyForwardTicksCount + 1 : -1;

        if (shouldTelly()) {
            boolean jump = shouldTellyJump(player.movementInput.jump);
            if (options.isTellyPlus() && jump && !player.movementInput.jump) {
                tellyPlusGroundBlocksPlaced = 0;
            }
            player.movementInput.jump = jump;
            tellyBlockPlaced &= !player.movementInput.jump;
        } else {
            player.movementInput.jump |= ScaffoldSettings.TOWER_LEGIT
                    .equals(options.towerMode.getValue()) && shouldTower();
        }

        lastJump = mc.gameSettings.keyBindJump.isKeyDown();
    }

    private void onPlayerUpdate(EntityPlayerSP player) {
        if (!active) return;
        boolean isTellyPlus = options.isTellyPlus();
        boolean manualJumpHeld = mc.gameSettings.keyBindJump.isKeyDown();

        if (player.onGround) {
            if (stage > 0) stage--;
            if (stage < 0) stage++;
            if (stage == 0
                    && (!ScaffoldSettings.KEEP_Y_NONE.equals(options.keepY.getValue())
                    || isTellyPlus)
                    && (!options.keepYonPress.getValue() || player.isUsingItem())
                    && (!options.disableWhileJumpActive.getValue()
                    || !player.isPotionActive(Potion.jump))
                    && !manualJumpHeld) {
                stage = 1;
            }
            if (isTellyKeepYActive()) {
                if (manualJumpHeld || tellyKeepY == 256
                        || MathHelper.floor_double(player.posY) > tellyKeepY) {
                    tellyKeepY = MathHelper.floor_double(player.posY);
                }
            } else {
                tellyKeepY = 256;
            }

            if (isTellyPlus) {
                if (manualJumpHeld || startY == 256
                        || MathHelper.floor_double(player.posY) > startY) {
                    startY = MathHelper.floor_double(player.posY);
                }
            } else {
                startY = (shouldKeepY && !manualJumpHeld)
                        ? startY : MathHelper.floor_double(player.posY);
                shouldKeepY = false;
            }
        } else if ((options.isKeepYExtra() || isTellyPlus) && stage > 0 && !manualJumpHeld) {
            int nextBlockY = MathHelper.floor_double(player.posY + player.motionY);
            if (nextBlockY <= startY && player.posY > (double) (startY + 1)) {
                shouldKeepY = true;
            }
        }

        if (isValidBlock() && options.crouchDownOnly.getValue()
                && options.uncrouchAuto.getValue()) {
            setSneak(false);
        }

        if (!shouldPlaceBlock() || !isValidBlock()) {
            if (overridingSneak && (player.onGround || !options.crouchInAir.getValue())) {
                restoreSneak();
                overridingSneak = false;
            }
            return;
        }

        if (shouldTower() && towerMovement(player)) setShouldTower(player);

        if (options.crouchOnEdge.getValue()
                && (player.onGround || options.crouchInAir.getValue())) {
            setSneak(true);
            overridingSneak = true;
        }
    }

    /**
     * Solves this tick's target after movement, so the C03 sent right after carries the
     * position and aim the next tick's start click is judged against. The solve runs after
     * this tick's click has updated the world, so the next cell it aims at is still air.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null
                || mc.playerController == null || mc.currentScreen != null) {
            return;
        }

        if (!conditions()) {
            if (active) deactivate();
            return;
        }

        boolean manual = manualPlaceRequest;
        if (manual) {
            // A manual click waits for the C03 that carries this tick's aim; onClientTickEnd
            // then places against exactly that look instead of the previous one.
            manualPlace = true;
        }

        boolean armed = solveTarget(player);
        if (armed && options.rotate.getValue()
                && !CombatArbiter.ownsRotation("Scaffold")) {
            armed = false;
        }
        clickTarget = manual || !armed ? null : targetBlock;
        manualPlaceRequest = false;
    }

    /** Sprint None releases the key after vanilla and the sprint modules have run. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickEndSprint(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || event.player != player
                || mc.theWorld == null || mc.playerController == null
                || mc.currentScreen != null || player.isDead || player.isSpectator()) {
            clearSprintControl();
            return;
        }

        if (!options.isSprintNone()) {
            clearSprintControl();
            return;
        }

        KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
        sprintKeySuppressed = true;
        player.setSprinting(false);
        sprintSuppressed = true;
    }

    /** Rise's Post placement for a manual click: after the C03, on the look it carries. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onClientTickEnd(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        boolean manual = manualPlace;
        manualPlace = false;
        manualPlaceRequest = false;
        if (!manual || !isEnabled() || !active) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null
                || mc.currentScreen != null || player.isDead || player.isSpectator()) {
            return;
        }
        Rotation rotation;
        if (options.rotate.getValue() && solvedThisTick) {
            if (!CombatArbiter.ownsRotation("Scaffold") || rotationForPacket == null) return;
            rotation = rotationForPacket;
        } else {
            rotation = new Rotation(player.rotationPitch, player.rotationYaw);
        }
        placeNow(player, player.getPositionEyes(1.0F), rotation, targetBlock, null);
    }

    /**
     * Places last tick's solve using the geometry the server has when the click arrives: its
     * position from the previous movement packet and the aim that packet carried. The target
     * was solved from that same position at the end of the previous tick, after movement.
     */
    private void placePending(EntityPlayerSP player) {
        if (!options.rotate.getValue()) {
            // No silent aim: the click uses the camera the server already has.
            placeNow(player, player.getPositionEyes(1.0F),
                    new Rotation(player.rotationPitch, player.rotationYaw), clickTarget, tickFeet);
            return;
        }
        if (!RotationManager.hasServerRotation()) return;
        Vec3 feet = tickFeet != null ? tickFeet : player.getPositionVector();
        Vec3 eyes = feet.addVector(0.0D, player.getEyeHeight(), 0.0D);
        placeNow(player, eyes, new Rotation(RotationManager.serverPitch(),
                RotationManager.serverYaw()), clickTarget, feet);
    }

    // ---- Target solve -------------------------------------------------------

    private boolean solveTarget(EntityPlayerSP player) {
        // A mode change mid-run is honoured: leaving Silent drops the held server slot, and
        // entering Silent first hands a visible Legit swap back to the player's hotbar.
        if (!options.isSilentSwap() && scaffoldSpoof) releaseSlot();
        else if (options.isSilentSwap() && !scaffoldSpoof && directRestoreSlot != -1) releaseSlot();
        boolean spoofing = SlotSpoofer.active();
        if (spoofing) {
            if (!scaffoldSpoof) {
                // Builder or another module owns the server slot; never place with its item.
                if (active) deactivate();
                return false;
            }
            SlotSpoofer.syncWithServer();
            spoofing = SlotSpoofer.active();
        }
        int heldSlot = spoofing ? SlotSpoofer.serverSlot() : player.inventory.currentItem;
        if (!spoofing) {
            scaffoldSpoof = false;
            if (options.isSilentSwap()) {
                directRestoreSlot = -1;
                directSlot = -1;
            }
        }
        didPlace |= heldSlot == lastPlaceStack && isSlotEmpty(heldSlot) && active;

        int bestStack = biggestBlockSlot();
        if ((!isValidBlock() && options.blocksOnly.getValue() && !didPlace)
                || bestStack == -1) {
            deactivate();
            return false;
        }

        if (!isValidBlock()
                || (options.useLargestStack.getValue()
                && blocksPlaced % options.swapTime() == 0)) {
            if (!options.isSilentSwap() && directRestoreSlot == -1) {
                directRestoreSlot = heldSlot;
            }
            // A C09 right after this tick's C08 reads as a held-slot change while placing.
            // Keep the swap for the start of the next tick, before its placement click.
            if (placedThisTick) pendingSlot = bestStack;
            else switchSlot(bestStack);
        }

        didPlace = false;
        if (!active) activate();

        // The click at the start of the next tick is judged against the position this tick's
        // movement packet will carry, which is where the player is right now. Aim from here,
        // and let prediction choose where the bridge is going through the anchor below.
        Vec3 solvePosition = player.getPositionVector();
        Vec3 lookahead = options.prediction.getValue()
                ? ScaffoldPrediction.nextFeet(player) : solvePosition;
        // Rise's Expand: the first gap along the direction of travel, and the point target
        // cells are ranked against. This is what makes the block land ahead of the player.
        Vec3 anchor = ScaffoldPrediction.anchor(player, lookahead, options.expand.getValue());

        targetBlock = getBestTargetBlock(player, solvePosition, anchor);
        solvedThisTick = true;
        if (targetBlock == null) {
            renderer.setTarget(null, options.targetBlockColour.getValue());
            return false;
        }

        boolean isKeepYTelly = options.isTellyKeepY();
        if ((shouldTelly() || isKeepYTelly) && player.onGround
                && (tellyBlockPlaced || options.tellyForwardTicksForMode() == 0 || isKeepYTelly)) {
            tellyTicksCounter = 0;
            tellyPlaceDelayCounter = 0;
        }

        if (shouldTelly() || isKeepYTelly) {
            tellyTicksCounter++;
            if (tellyTicksCounter <= options.tellyTicksForMode()) {
                renderer.setTarget(targetBlock.pos.offset(targetBlock.direction),
                        options.targetBlockColour.getValue());
                return false;
            }
        }

        tellyPlaceDelayCounter++;

        // Rise only places where the ground under the look-ahead has given out. Standing on
        // solid ground must not paint blocks around the player, while the Expand point and the
        // predicted feet both count as a bridge that is about to need a block. A tower is the
        // exception: the support directly below is solid, and the cell the feet just left is
        // exactly the one the tower has to fill.
        boolean towerPlacement = isTowerTarget(targetBlock, solvePosition);
        boolean bridge = manualPlaceRequest || towerPlacement
                || isOverAir(lookahead) || isOverAir(anchor) || isOverAir(solvePosition);

        if (options.rotate.getValue()) rotationForPacket = lastRotation();
        // Manual Place leaves the camera alone until a click actually asks for a placement.
        boolean manualOnly = options.manualPlace.getValue() && !manualPlaceRequest;
        boolean aimed = true;
        if (!manualOnly && shouldRotate(bridge)) {
            aimed = rotate(player, solvePosition, targetBlock);
        }

        boolean armed = aimed && bridge
                && (!options.manualPlace.getValue() || manualPlaceRequest);
        renderer.setTarget(targetBlock.pos.offset(targetBlock.direction),
                options.targetBlockColour.getValue());
        return armed;
    }

    /**
     * Rise's target sort: every exposed face around the look-ahead point is a candidate, and
     * the one whose filled cell is nearest to it wins. The cell is what is ranked, not the
     * solid block, so a face that fills the cell the bridge is heading into beats a closer
     * block whose face fills a cell behind the player.
     */
    private BlockTarget getBestTargetBlock(EntityPlayerSP player, Vec3 position, Vec3 anchor) {
        int playerY = MathHelper.floor_double(player.posY);
        int targetY;
        if (isTellyKeepYActive() && tellyKeepY != 256) {
            targetY = tellyKeepY;
        } else {
            targetY = (stage != 0 && !shouldKeepY ? Math.min(playerY, startY) : playerY);
        }

        BlockPos blockPosition = new BlockPos(anchor.xCoord, targetY, anchor.zCoord);
        double reach = options.blockReach();
        BlockPos point1 = blockPosition.add(-reach, -reach, -reach);
        BlockPos point2 = blockPosition.add(reach, -1.0D, reach);

        Vec3 eyes = position.addVector(0.0D, player.getEyeHeight(), 0.0D);
        Vec3 rankFrom = anchor.addVector(0.0D, -1.0D, 0.0D);
        double[] travel = ScaffoldPrediction.moveDirection(player);
        boolean overAir = isOverAir(player.getPositionVector());

        // A tower block goes into the cell the feet just left, so the scan's "not above the
        // feet" rule and the player-box check would both reject it. Pick the support directly
        // below the airborne player first; the normal bridge scan stays untouched.
        if (shouldTower() && !player.onGround) {
            BlockPos support = new BlockPos(player.posX, player.posY - 1.0D, player.posZ);
            BlockPos towerCell = support.up();
            Block supportBlock = mc.theWorld.getBlockState(support).getBlock();
            if (isSolidBlock(supportBlock) && !isBlockInteractable(supportBlock)
                    && mc.theWorld.getBlockState(towerCell).getBlock()
                    .isReplaceable(mc.theWorld, towerCell)) {
                Vec3 towerCentre = new Vec3(towerCell.getX() + 0.5D,
                        towerCell.getY() + 0.5D, towerCell.getZ() + 0.5D);
                if (eyes.distanceTo(towerCentre) <= reach + 0.5D) {
                    return new BlockTarget(support, EnumFacing.UP);
                }
            }
        }

        double bestScore = Double.MAX_VALUE;
        BlockTarget bestBlock = null;

        for (BlockPos blockPos : BlockPos.getAllInBox(point1, point2)) {
            Block currentBlock = mc.theWorld.getBlockState(blockPos).getBlock();
            if (currentBlock == null || isBlockInteractable(currentBlock)
                    || !isSolidBlock(currentBlock)) {
                continue;
            }

            for (EnumFacing facing : EnumFacing.values()) {
                BlockPos blockPosOffset = blockPos.offset(facing);

                if (facing == EnumFacing.DOWN) continue;
                if (facing == EnumFacing.UP && (shouldKeepY() || isSameYBlocking(facing))) continue;

                if (isSolidBlock(mc.theWorld.getBlockState(blockPosOffset).getBlock())) continue;
                if (!mc.theWorld.getBlockState(blockPosOffset).getBlock()
                        .isReplaceable(mc.theWorld, blockPosOffset)) continue;
                if (blockPosOffset.getY() + 1 > player.posY) continue;

                Vec3 offsetBlockCentre = new Vec3(blockPosOffset.getX() + 0.5D,
                        blockPosOffset.getY() + 0.5D, blockPosOffset.getZ() + 0.5D);
                // A cell the solved look cannot reach must not outrank one it can.
                if (eyes.distanceTo(offsetBlockCentre) > reach + 0.5D) continue;

                double score = rankFrom.distanceTo(offsetBlockCentre);
                if (travel != null) {
                    double dx = offsetBlockCentre.xCoord - anchor.xCoord;
                    double dz = offsetBlockCentre.zCoord - anchor.zCoord;
                    double along = dx * travel[0] + dz * travel[1];
                    double lateral = Math.abs(dx * travel[1] - dz * travel[0]);
                    // The bridge follows the feet, not the nearest free shoulder. A cell beside
                    // or behind the path only gets a look when the player is already falling.
                    if (along < -0.75D && !overAir) continue;
                    score += lateral * 1.25D;
                }
                if (score > bestScore) continue;

                bestScore = score;
                bestBlock = new BlockTarget(blockPos, facing);
            }
        }
        return bestBlock;
    }

    // ---- Rotation -----------------------------------------------------------

    private boolean rotate(EntityPlayerSP player, Vec3 playerPosition, BlockTarget blockTarget) {
        Rotation last = lastRotation();
        rotationForPacket = last;
        boolean towerTarget = isTowerTarget(blockTarget, playerPosition);

        if (options.isTellyPlus() && groundTicks >= 1
                && groundTicks <= Math.max(1, options.tellyTicksForMode())) {
            Rotation targetForward = new Rotation(player.rotationPitch, player.rotationYaw);
            Rotation next;
            if (options.smoothRotation()) {
                double lerp = Math.min(1.0D, (double) groundTicks
                        / Math.max(1, options.tellyTicksForMode()));
                next = easedRotation(last, targetForward, options.easingForMode(), lerp);
            } else {
                next = applyGcd(last, targetForward);
            }
            setRotation(next);
            return true;
        }

        if (options.isTellyPlus() && groundTicks == 0) {
            BlockPos targetBlockPos = blockTarget.pos.offset(blockTarget.direction);
            Vec3 eyePos = new Vec3(playerPosition.xCoord,
                    playerPosition.yCoord + player.getEyeHeight(), playerPosition.zCoord);
            double hitX = blockTarget.pos.getX() + 0.5D
                    + blockTarget.direction.getFrontOffsetX() * 0.45D;
            double hitY = blockTarget.pos.getY() + 0.5D
                    + blockTarget.direction.getFrontOffsetY() * 0.45D;
            double hitZ = blockTarget.pos.getZ() + 0.5D
                    + blockTarget.direction.getFrontOffsetZ() * 0.45D;
            Rotation directRot = getRotationTo(last, eyePos,
                    new Vec3(hitX, hitY, hitZ));
            MovingObjectPosition directRaycast = rayTraceFromFeet(
                    playerPosition, directRot, options.blockReach());

            if (directRaycast != null
                    && directRaycast.getBlockPos().offset(directRaycast.sideHit).equals(targetBlockPos)
                    && validTargetFace(directRaycast.sideHit, towerTarget)) {
                setRotation(options.smoothRotation()
                        ? easedRotation(last, directRot, options.easingForMode(), 0.5D)
                        : directRot);
                return true;
            }

            float bestPitch = 91.0F;
            float bestYaw = directRot.yaw;
            boolean foundRotation = false;

            for (float pitch = 90.0F; pitch >= 0.0F; pitch--) {
                Rotation candidate = applyGcd(last, new Rotation(pitch, directRot.yaw));
                MovingObjectPosition raycast = rayTraceFromFeet(
                        playerPosition, candidate, options.blockReach());
                if (raycast != null
                        && raycast.getBlockPos().offset(raycast.sideHit).equals(targetBlockPos)
                        && validTargetFace(raycast.sideHit, towerTarget)) {
                    bestPitch = candidate.pitch;
                    bestYaw = candidate.yaw;
                    foundRotation = true;
                    break;
                }
            }

            if (foundRotation) {
                Rotation targetRot = new Rotation(bestPitch, bestYaw);
                setRotation(options.smoothRotation()
                        ? easedRotation(last, targetRot, options.easingForMode(), 0.5D)
                        : targetRot);
                return true;
            }
        }

        MovingObjectPosition blockHitResult = rayTraceFromFeet(
                playerPosition, last, options.blockReach());
        BlockPos currentBlock = blockHitResult == null ? null
                : blockHitResult.getBlockPos().offset(blockHitResult.sideHit);
        BlockPos targetBlockPos = blockTarget.pos.offset(blockTarget.direction);

        // A current ray that hits nothing is not a reason to refuse the solve. Looking over
        // the gap or up a tower leaves the last look in the air, and the search below is what
        // finds a downward or sideways aim. The old early return made those ticks place
        // nothing at all.
        boolean currentIsTarget = blockHitResult != null
                && currentBlock.equals(targetBlockPos)
                && validTargetFace(blockHitResult.sideHit, towerTarget);
        if (currentIsTarget) {
            setRotation(last);
            return true;
        }

        // One ray straight at the face centre handles the normal case. The exhaustive
        // yaw/pitch sweep below costs tens of thousands of world raycasts and used to run on
        // every tick whose previous aim no longer landed on the new target. Keeping the sweep
        // as a fallback for an obscured centre removes that hitch without changing the aim.
        Vec3 faceCentre = new Vec3(
                blockTarget.pos.getX() + 0.5D
                        + blockTarget.direction.getFrontOffsetX() * 0.5D,
                blockTarget.pos.getY() + 0.5D
                        + blockTarget.direction.getFrontOffsetY() * 0.5D,
                blockTarget.pos.getZ() + 0.5D
                        + blockTarget.direction.getFrontOffsetZ() * 0.5D);
        Vec3 eyePosition = new Vec3(playerPosition.xCoord,
                playerPosition.yCoord + player.getEyeHeight(), playerPosition.zCoord);
        Rotation direct = getRotationTo(last, eyePosition, faceCentre);
        float directDeltaYaw = MathHelper.wrapAngleTo180_float(direct.yaw - last.yaw);
        boolean duplicateDirect = Math.abs(directDeltaYaw) > 2.0F
                && options.noDuplicateRot.getValue()
                && Math.abs(Math.abs(directDeltaYaw) - lastPlacedDeltaX) < 0.0001F;
        if (!duplicateDirect) {
            MovingObjectPosition directTrace = rayTraceFromFeet(
                    playerPosition, direct, options.blockReach());
            if (directTrace != null
                    && directTrace.getBlockPos().offset(directTrace.sideHit).equals(targetBlockPos)
                    && validTargetFace(directTrace.sideHit, towerTarget)) {
                if (shouldSmoothRotate()) {
                    setRotation(easedRotation(last, direct, options.easingForMode(),
                            getRotationLerp()));
                } else {
                    setRotation(direct);
                }
                return true;
            }
        }

        double velX = Math.abs(player.posX - player.prevPosX);
        double velZ = Math.abs(player.posZ - player.prevPosZ);
        boolean diagonal = velX > 0.02D && velZ > 0.02D;

        if (diagonal) {
            if (!wasDiagonal) diagonalSpinYaw = last.yaw;
            diagonalSpinYaw += 10.0F;
            if (diagonalSpinYaw > 180.0F) diagonalSpinYaw -= 360.0F;
        }
        wasDiagonal = diagonal;

        if (!currentIsTarget) {
            float closestPitch = 91.0F;
            float closestYaw = 181.0F;
            boolean foundRotation = false;

            if (diagonal) {
                float spinBase = diagonalSpinYaw - last.yaw;
                while (spinBase > 180.0F) spinBase -= 360.0F;
                while (spinBase < -180.0F) spinBase += 360.0F;

                for (float yawDelta = spinBase - 20.0F; yawDelta <= spinBase + 20.0F; yawDelta++) {
                    for (float pitch = 90.0F; pitch >= 0.0F; pitch--) {
                        Rotation gcdedRotation = applyGcd(last,
                                new Rotation(pitch, last.yaw + yawDelta));
                        float yawChange = gcdedRotation.yaw - last.yaw;
                        float deltaX = Math.abs(yawChange);
                        if (deltaX > 2.0F && options.noDuplicateRot.getValue()
                                && Math.abs(deltaX - lastPlacedDeltaX) < 0.0001F) {
                            continue;
                        }

                        MovingObjectPosition raycast = rayTraceFromFeet(
                                playerPosition, gcdedRotation, options.blockReach());
                        if (raycast == null) continue;
                        BlockPos raycastBlock = raycast.getBlockPos().offset(raycast.sideHit);
                        if (raycastBlock.equals(targetBlockPos)
                                && validTargetFace(raycast.sideHit, towerTarget)) {
                            float distToSpin = Math.abs(yawDelta - spinBase);
                            float bestDistToSpin = Math.abs(closestYaw - spinBase);
                            if (!foundRotation || distToSpin < bestDistToSpin) {
                                closestYaw = yawChange;
                                closestPitch = gcdedRotation.pitch;
                                foundRotation = true;
                            }
                        }
                    }
                }

                if (!foundRotation) {
                    float fallbackClosestYaw = 181.0F;
                    for (float yaw = -180.0F; yaw <= 180.0F; yaw++) {
                        for (float pitch = 90.0F; pitch >= 0.0F; pitch--) {
                            Rotation gcdedRotation = applyGcd(last,
                                    new Rotation(pitch, last.yaw + yaw));
                            float yawChange = gcdedRotation.yaw - last.yaw;
                            float deltaX = Math.abs(yawChange);
                            if (deltaX > 2.0F && options.noDuplicateRot.getValue()
                                    && Math.abs(deltaX - lastPlacedDeltaX) < 0.0001F) {
                                continue;
                            }

                            MovingObjectPosition raycast = rayTraceFromFeet(
                                    playerPosition, gcdedRotation, options.blockReach());
                            if (raycast == null) continue;
                            BlockPos raycastBlock = raycast.getBlockPos().offset(raycast.sideHit);
                            if (raycastBlock.equals(targetBlockPos)
                                    && validTargetFace(raycast.sideHit, towerTarget)) {
                                float bestRotationChange = Math.abs(last.pitch - closestPitch)
                                        + Math.abs(fallbackClosestYaw);
                                float currentRotationChange = Math.abs(last.pitch - gcdedRotation.pitch)
                                        + Math.abs(yawChange);
                                if (currentRotationChange < bestRotationChange) {
                                    fallbackClosestYaw = yawChange;
                                    closestPitch = gcdedRotation.pitch;
                                    foundRotation = true;
                                }
                            }
                        }
                    }
                    if (foundRotation) closestYaw = fallbackClosestYaw;
                }
            } else {
                for (float yaw = -180.0F; yaw <= 180.0F; yaw++) {
                    for (float pitch = 90.0F; pitch >= 0.0F; pitch--) {
                        Rotation gcdedRotation = applyGcd(last,
                                new Rotation(pitch, last.yaw + yaw));
                        float yawChange = gcdedRotation.yaw - last.yaw;
                        float deltaX = Math.abs(yawChange);
                        if (deltaX > 2.0F && options.noDuplicateRot.getValue()
                                && Math.abs(deltaX - lastPlacedDeltaX) < 0.0001F) {
                            continue;
                        }

                        MovingObjectPosition raycast = rayTraceFromFeet(
                                playerPosition, gcdedRotation, options.blockReach());
                        if (raycast == null) continue;
                        BlockPos raycastBlock = raycast.getBlockPos().offset(raycast.sideHit);
                        if (raycastBlock.equals(targetBlockPos)
                                && validTargetFace(raycast.sideHit, towerTarget)) {
                            float bestRotationChange = Math.abs(last.pitch - closestPitch)
                                    + Math.abs(closestYaw);
                            float currentRotationChange = Math.abs(last.pitch - gcdedRotation.pitch)
                                    + Math.abs(yawChange);
                            if (currentRotationChange < bestRotationChange) {
                                closestYaw = yawChange;
                                closestPitch = gcdedRotation.pitch;
                                foundRotation = true;
                            }
                        }
                    }
                }
            }

            if (foundRotation) {
                Rotation bestRotation = new Rotation(closestPitch, last.yaw + closestYaw);
                if (shouldSmoothRotate()) {
                    setRotation(easedRotation(last, bestRotation, options.easingForMode(),
                            getRotationLerp()));
                } else {
                    setRotation(bestRotation);
                }
                return true;
            }
        }

        if (!ScaffoldSettings.ROTATION_NORMAL.equals(options.bridgingMode.getValue())) {
            setRotation(last);
        }
        return false;
    }

    private boolean shouldSmoothRotate() {
        return shouldTelly()
                && tellyPlaceDelayCounter <= options.tellyRotationTicks()
                && options.smoothRotation();
    }

    private double getRotationLerp() {
        return (double) tellyPlaceDelayCounter / Math.max(1, options.tellyRotationTicks());
    }

    private void setRotation(Rotation rotation) {
        rotationForPacket = rotation;
        if (options.rotate.getValue()) {
            // Scaffold always uses MoveFix's Silent correction: the walk stays on the camera
            // while the server sees the block aim. Strict would walk the player into the block.
            RotationManager.request("Scaffold", CombatArbiter.PRIORITY_MOVEMENT,
                    rotation.yaw, rotation.pitch, false, MoveFix.MODE_SILENT);
        }
    }

    private Rotation lastRotation() {
        EntityPlayerSP player = mc.thePlayer;
        if (RotationManager.hasServerRotation()) {
            return new Rotation(RotationManager.serverPitch(), RotationManager.serverYaw());
        }
        return player == null ? new Rotation(0.0F, 0.0F)
                : new Rotation(player.rotationPitch, player.rotationYaw);
    }

    private static Rotation applyGcd(Rotation current, Rotation target) {
        double step = RotationUtil.mouseStep();
        if (step < 1.0E-4D) {
            return new Rotation(MathHelper.clamp_float(target.pitch, -90.0F, 90.0F),
                    wrap360(current.yaw, target.yaw));
        }
        float targetYaw = wrap360(current.yaw, target.yaw);
        float yawDelta = (float) Math.round((current.yaw - targetYaw) / step) * (float) step;
        float pitchDelta = (float) Math.round((current.pitch - target.pitch) / step)
                * (float) step;
        return new Rotation(
                MathHelper.clamp_float(current.pitch - pitchDelta, -90.0F, 90.0F),
                current.yaw - yawDelta);
    }

    private static Rotation easedRotation(Rotation from, Rotation to, String easing,
                                          double progress) {
        Rotation difference = to.subtract(from);
        double eased = ScaffoldEasing.ease(easing, progress);
        Rotation delta = new Rotation((float) (difference.pitch * eased),
                (float) (difference.yaw * eased));
        return applyGcd(from, delta.add(from));
    }

    private static Rotation getRotationTo(Rotation current, Vec3 from, Vec3 to) {
        Vec3 diff = to.subtract(from);
        double dist = Math.sqrt(diff.xCoord * diff.xCoord + diff.zCoord * diff.zCoord);
        float pitch = (float) Math.toDegrees(-Math.atan2(diff.yCoord, dist));
        float yaw = (float) Math.toDegrees(Math.atan2(diff.zCoord, diff.xCoord)) - 90.0F;
        return applyGcd(current, new Rotation(pitch, yaw));
    }

    private static float wrap360(float currentYaw, float targetYaw) {
        float delta = targetYaw - currentYaw;
        while (delta <= -180.0F) delta += 360.0F;
        while (delta > 180.0F) delta -= 360.0F;
        return currentYaw + delta;
    }

    private static MovingObjectPosition rayTraceFromFeet(Vec3 feet, Rotation rotation,
                                                         double reach) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        return PlacementFinder.rayTrace(feet.addVector(0.0D, player.getEyeHeight(), 0.0D),
                rotation.yaw, rotation.pitch, reach);
    }

    // ---- Placement ----------------------------------------------------------

    /**
     * Clicks a target through the given look. {@code collisionFeet} is the position the server
     * will judge the placement from; the live player box is used when it is null (a manual
     * click, after the C03 has made the live position the server's).
     */
    private void placeNow(EntityPlayerSP player, Vec3 eyes, Rotation rotation, BlockTarget target,
                          Vec3 collisionFeet) {
        if (!isEnabled() || !active || player == null
                || mc.theWorld == null || mc.playerController == null) return;

        MovingObjectPosition rayTrace = PlacementFinder.rayTrace(
                eyes, rotation.yaw, rotation.pitch, options.blockReach());
        if (rayTrace == null
                || rayTrace.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return;
        }
        BlockPos placed = rayTrace.getBlockPos().offset(rayTrace.sideHit);
        Vec3 feet = collisionFeet != null ? collisionFeet : player.getPositionVector();
        boolean towerCell = isTowerCell(placed, feet);
        if (isSameYBlocking(rayTrace.sideHit) && !towerCell) return;
        if (!isPlacementCell(placed, playerBoxAt(player, feet), towerCell)) return;
        if (options.rotate.getValue() && options.onlyPlaceBest.getValue()
                && target != null) {
            BlockPos wanted = target.pos.offset(target.direction);
            // A fraction of a block of prediction drift can turn a side face into the top
            // face beside it. Either cell still continues the bridge, so both count as the
            // solved target instead of dropping the tick.
            if (!placed.equals(wanted) && !isNeighbourCell(placed, wanted)) return;
        }
        if (!options.rotate.getValue() && shouldKeepY()
                && rayTrace.sideHit == EnumFacing.UP && !towerCell) {
            return;
        }
        if (placed.getY() > feet.yCoord) return;
        if (shouldTelly() && !options.isTellyPlus()
                && tellyPlaceDelayCounter < options.tellyPlaceDelayForMode()
                + Math.max(0, options.tellyRotationTicks() - 1)) {
            return;
        }

        ItemStack held = heldForPlacement(player);
        if (!isValidBlock(held)) return;
        if (!ClickArbiter.tryUse("Scaffold", ClickArbiter.PRIORITY_SCAFFOLD,
                player.ticksExisted)) {
            return;
        }
        int placeSlot = SlotSpoofer.active() ? SlotSpoofer.serverSlot()
                : player.inventory.currentItem;
        boolean swap = SlotSpoofer.active();
        if (swap) SlotSpoofer.swapClientToServer();
        boolean success;
        try {
            mc.objectMouseOver = rayTrace;
            success = mc.playerController.onPlayerRightClick(player, mc.theWorld, held,
                    rayTrace.getBlockPos(), rayTrace.sideHit, rayTrace.hitVec);
        } finally {
            if (swap) SlotSpoofer.restoreClient();
        }
        if (success) {
            player.swingItem();
            if (isSlotEmpty(placeSlot)) player.inventory.removeStackFromSlot(placeSlot);
            PlacementFinder.clearCache();

            lastPlacedDeltaX = Float.isNaN(lastPlacedYaw) ? -1.0F
                    : Math.abs(MathHelper.wrapAngleTo180_float(rotation.yaw - lastPlacedYaw));
            lastPlacedYaw = rotation.yaw;
            blocksPlaced++;
            placedThisTick = true;
            renderer.markPlaced(placed);
            lastPlaceStack = placeSlot;

            tellyBlockPlaced = player.onGround;
            if (player.onGround) {
                tellyPlusGroundBlocksPlaced++;
            }
        }
    }

    /** True when the ray's cell can take a block and does not cut into the given player box. */
    private static boolean isPlacementCell(BlockPos cell, AxisAlignedBB playerBox,
                                           boolean towerCell) {
        if (mc.theWorld == null) return false;
        if (!mc.theWorld.getBlockState(cell).getBlock().isReplaceable(mc.theWorld, cell)) {
            return false;
        }
        AxisAlignedBB box = new AxisAlignedBB(cell.getX(), cell.getY(), cell.getZ(),
                cell.getX() + 1.0D, cell.getY() + 1.0D, cell.getZ() + 1.0D);
        return towerCell || !playerBox.intersectsWith(box);
    }

    /**
     * The cell under an airborne tower player's feet. A tower block is intentionally placed
     * while the player is still inside that cell; the server's collision puts them on top of
     * it. Every other placement still has to stay out of the player box.
     */
    private boolean isTowerCell(BlockPos cell, Vec3 feet) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || player.onGround || !shouldTower()) return false;
        return cell.getX() == MathHelper.floor_double(feet.xCoord)
                && cell.getZ() == MathHelper.floor_double(feet.zCoord)
                && cell.getY() == MathHelper.floor_double(feet.yCoord)
                && feet.yCoord > cell.getY() + 0.01D;
    }

    /** The player box at a position, for judging a placement against the server's feet. */
    private static AxisAlignedBB playerBoxAt(EntityPlayerSP player, Vec3 feet) {
        double half = player.width / 2.0D;
        return new AxisAlignedBB(feet.xCoord - half, feet.yCoord, feet.zCoord - half,
                feet.xCoord + half, feet.yCoord + player.height, feet.zCoord + half);
    }

    /** The same level and at most one cell apart: one face's worth of prediction drift. */
    private static boolean isNeighbourCell(BlockPos first, BlockPos second) {
        if (first.getY() != second.getY()) return false;
        return Math.abs(first.getX() - second.getX())
                + Math.abs(first.getZ() - second.getZ()) <= 1;
    }

    // ---- Coolware conditions and movement ----------------------------------

    private boolean conditions() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.gameSettings == null) return false;
        return (!options.crouchDownOnly.getValue()
                || Keyboard.isKeyDown(mc.gameSettings.keyBindSneak.getKeyCode()))
                && (!options.rightClickOnly.getValue()
                || mc.gameSettings.keyBindUseItem.isKeyDown())
                && (!options.pitchRange.getValue()
                || (player.rotationPitch <= options.maxPitch.getValue()
                && player.rotationPitch >= options.minPitch.getValue()))
                && (!options.movingBackwards.getValue()
                || Keyboard.isKeyDown(mc.gameSettings.keyBindBack.getKeyCode()));
    }

    private boolean shouldPlaceBlock() {
        EntityPlayerSP player = mc.thePlayer;
        return player != null && shouldPlaceBlockAt(player.getPositionVector());
    }

    private boolean shouldPlaceBlockAt(Vec3 position) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || position == null) return false;
        return isOverAir(position)
                && (player.onGround || !shouldKeepY()
                || isOverAir(position.addVector(0.0D, -1.0D, 0.0D)));
    }

    private boolean shouldRotate(boolean bridge) {
        return options.rotate.getValue()
                && (!ScaffoldSettings.ROTATION_NORMAL.equals(options.bridgingMode.getValue())
                || bridge);
    }

    private boolean shouldKeepY() {
        if (options.isTellyPlus()) {
            return !mc.gameSettings.keyBindJump.isKeyDown() && stage > 0;
        }
        return !ScaffoldSettings.KEEP_Y_NONE.equals(options.keepY.getValue()) && stage > 0;
    }

    private boolean isTellyKeepYActive() {
        return shouldTelly()
                && (!ScaffoldSettings.KEEP_Y_NONE.equals(options.keepY.getValue())
                || options.isTellyPlus());
    }

    private boolean shouldTelly() {
        if (!options.rotate.getValue()) return false;
        if (options.isTellyPlus()) return true;
        return options.isWatchdog()
                && (!options.spaceDownOnly.getValue()
                || mc.gameSettings.keyBindJump.isKeyDown());
    }

    private boolean isSameYBlocking(EnumFacing sideHit) {
        if (!options.sameY.getValue()) return false;
        if (sideHit != EnumFacing.UP) return false;
        boolean jumpHeld = mc.gameSettings.keyBindJump.isKeyDown();
        boolean rightClickHeld = mc.gameSettings.keyBindUseItem.isKeyDown();
        return !(jumpHeld && rightClickHeld);
    }

    /**
     * A tower needs the top face of the block the feet just left; Keep Y and Same Y would
     * normally reject an up-facing placement, so that one target is exempt.
     */
    private boolean validTargetFace(EnumFacing side, boolean towerTarget) {
        if (towerTarget) return side == EnumFacing.UP;
        return (!shouldKeepY() || side != EnumFacing.UP) && !isSameYBlocking(side);
    }

    private boolean isTowerTarget(BlockTarget target, Vec3 position) {
        if (target == null || target.direction != EnumFacing.UP) return false;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || player.onGround || !shouldTower()) return false;
        BlockPos cell = target.pos.offset(EnumFacing.UP);
        return cell.getX() == MathHelper.floor_double(position.xCoord)
                && cell.getZ() == MathHelper.floor_double(position.zCoord)
                && cell.getY() == MathHelper.floor_double(position.yCoord);
    }

    private boolean shouldTellyJump(boolean jumpDown) {
        if (options.isTellyPlus()) {
            EntityPlayerSP player = mc.thePlayer;
            double dirX = player.posX - player.prevPosX;
            double dirZ = player.posZ - player.prevPosZ;
            double dist = Math.hypot(dirX, dirZ);

            boolean nearEdge;
            if (dist > 0.01D) {
                Vec3 edgeCheckPos = player.getPositionVector().addVector(
                        (dirX / dist) * 1.2D, 0.0D, (dirZ / dist) * 1.2D);
                nearEdge = isOverAir(edgeCheckPos);
            } else {
                float yawRad = (float) Math.toRadians(player.rotationYaw);
                Vec3 edgeCheckPos = player.getPositionVector().addVector(
                        -Math.sin(yawRad) * 1.2D, 0.0D, Math.cos(yawRad) * 1.2D);
                nearEdge = isOverAir(edgeCheckPos);
            }

            return groundTicks >= 1 && (nearEdge || tellyPlusGroundBlocksPlaced >= 2);
        }
        return (tellyBlockPlaced
                && tellyForwardTicksCount >= options.tellyForwardTicksForMode())
                || (jumpDown && !lastJump)
                || options.tellyForwardTicksForMode() == 0;
    }

    private boolean shouldTower() {
        if (ScaffoldSettings.TOWER_NONE.equals(options.towerMode.getValue())) return false;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return false;
        if (player.onGround || airTicks == 1) setShouldTower(player);
        return shouldTower;
    }

    private void setShouldTower(EntityPlayerSP player) {
        shouldTower = (!options.onlyOffGround.getValue() || !player.onGround)
                && (!options.onlyIfSpaceDown.getValue()
                || mc.gameSettings.keyBindJump.isKeyDown())
                && (!options.onlyTowerLookingUp.getValue()
                || (player.rotationPitch <= options.towerMaxPitch.getValue()
                && player.rotationPitch >= options.towerMinPitch.getValue()));
    }

    private boolean towerMovement(EntityPlayerSP player) {
        String mode = options.towerMode.getValue();
        if (ScaffoldSettings.TOWER_LEGIT.equals(mode)) return true;
        if (ScaffoldSettings.TOWER_VANILLA.equals(mode)) {
            int playerYto2Decimals = (int) ((player.posY % 1.0D) * 100.0D);
            switch (playerYto2Decimals) {
                case 0:
                    player.motionY = 0.42F;
                    break;
                case 41:
                    player.motionY = 0.33F;
                    break;
                case 75:
                    player.motionY = 1.0D - (player.posY % 1.0D);
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    private boolean isOverAir(Vec3 vec) {
        if (mc.theWorld == null) return false;
        BlockPos pos = new BlockPos(vec.xCoord, vec.yCoord - 1.0D, vec.zCoord);
        return mc.theWorld.getBlockState(pos).getBlock() == Blocks.air;
    }

    // ---- Activation and slot handling --------------------------------------

    private void activate() {
        active = true;
        blocksPlaced = 0;
        tellyPlusGroundBlocksPlaced = 0;
        lastJump = mc.gameSettings != null
                && mc.gameSettings.keyBindJump.isKeyDown();

        if (options.autoF5.getValue() && !f5Applied) {
            previousPerspective = mc.gameSettings.thirdPersonView;
            mc.gameSettings.thirdPersonView = 1;
            f5Applied = true;
        }
    }

    private void deactivate() {
        if (!active) return;
        active = false;
        shouldTower = false;
        targetBlock = null;
        clickTarget = null;
        tickFeet = null;
        solvedThisTick = false;
        manualPlace = false;
        lastPlacedYaw = Float.NaN;
        startY = 256;
        stage = 0;
        shouldKeepY = false;
        tellyKeepY = 256;
        diagonalSpinYaw = 0.0F;
        wasDiagonal = false;
        tellyPlusGroundBlocksPlaced = 0;
        tellyTicksCounter = 0;
        tellyPlaceDelayCounter = 0;
        tellyForwardTicksCount = -1;
        tellyBlockPlaced = true;
        lastJump = false;
        groundTicks = 0;
        airTicks = 0;
        lastPlacedDeltaX = -1.0F;
        lastPlaceStack = -1;
        didPlace = false;
        pendingSlot = -1;
        placedThisTick = false;
        manualPlaceRequest = false;
        rotationForPacket = null;
        renderer.setTarget(null, options.targetBlockColour.getValue());

        // Going idle is not going off: Silent keeps the server on the block slot until the
        // module itself is untoggled, so only the visible Legit swap is given back here.
        releaseSlot(false);
        if (f5Applied) {
            mc.gameSettings.thirdPersonView = previousPerspective;
            f5Applied = false;
        }
        overridingSneak = false;
        restoreSneak();
    }

    private void suppressVanillaUse() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || !isValidBlock(heldForPlacement(player))) return;
        ClickArbiter.pinVanillaDelay(4);
    }

    private void clearSprintControl() {
        restoreSprintKey();
        sprintSuppressed = false;
    }

    private void restoreSprintKey() {
        if (!sprintKeySuppressed) return;
        sprintKeySuppressed = false;
        int key = mc.gameSettings.keyBindSprint.getKeyCode();
        KeyBinding.setKeyBindState(key, key > 0 && key < 256 && Keyboard.isKeyDown(key));
    }

    /**
     * Legit swapping is visible, so the hotbar moves to a block as soon as the module turns on.
     * Silent swapping leaves the visible slot alone until a placement needs it, and any other
     * module's held spoof must not be taken over here.
     */
    private void switchSlotOnEnable() {
        EntityPlayerSP player = mc.thePlayer;
        if (options.isSilentSwap() || player == null || player.isDead || player.isSpectator()
                || mc.theWorld == null || mc.currentScreen != null || SlotSpoofer.active()
                || !conditions()) {
            return;
        }
        int best = biggestBlockSlot();
        if (best < 0 || best == player.inventory.currentItem) return;
        if (isValidBlock() && !options.useLargestStack.getValue()) return;
        directRestoreSlot = player.inventory.currentItem;
        switchSlotDirect(player, best);
        directSlot = best;
    }

    /** Applies a slot change that was held back after a placement. */
    private void applyPendingSlot() {
        if (pendingSlot < 0) return;
        int slot = pendingSlot;
        pendingSlot = -1;
        switchSlot(slot);
    }

    private void switchSlot(int slot) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || slot < 0 || slot > 8) return;
        if (options.isSilentSwap()) {
            if (SlotSpoofer.active() && SlotSpoofer.serverSlot() == slot) return;
            SlotSpoofer.enable(slot);
            scaffoldSpoof = SlotSpoofer.active();
            return;
        }
        switchSlotDirect(player, slot);
        directSlot = slot;
    }

    /** Full release: the module is being switched off, so nothing stays held. */
    private void releaseSlot() {
        releaseSlot(true);
    }

    /**
     * @param restoreSpoof false when the module is only going idle. Silent swapping keeps the
     *                     server on the block slot until Scaffold is untoggled, while a Legit
     *                     swap is visible and is handed back as soon as the module stops.
     */
    private void releaseSlot(boolean restoreSpoof) {
        EntityPlayerSP player = mc.thePlayer;
        if (scaffoldSpoof && !restoreSpoof) {
            directRestoreSlot = -1;
            directSlot = -1;
            return;
        }
        if (scaffoldSpoof) {
            SlotSpoofer.disable();
        } else if (!SlotSpoofer.active() && directRestoreSlot != -1 && player != null
                && directSlot == player.inventory.currentItem) {
            switchSlotDirect(player, directRestoreSlot);
        }
        directRestoreSlot = -1;
        directSlot = -1;
        scaffoldSpoof = false;
    }

    private void switchSlotDirect(EntityPlayerSP player, int slot) {
        if (player == null || slot < 0 || slot > 8) return;
        if (player.inventory.currentItem != slot) player.inventory.currentItem = slot;
        // Moving the client slot is enough when the server already holds this slot. A second
        // C09 here is the BadPackets (Hotbar) duplicate.
        if (InventoryStateTracker.serverSlot() != slot && mc.getNetHandler() != null) {
            InventoryStateTracker.noteSlot(slot);
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
        }
    }

    private void setSneak(boolean down) {
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        if (key > 0 && key < 256) KeyBinding.setKeyBindState(key, down);
    }

    private void restoreSneak() {
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        if (key > 0 && key < 256) KeyBinding.setKeyBindState(key, Keyboard.isKeyDown(key));
    }

    // ---- Block tests, copied from Coolware's InventoryUtil -----------------

    private boolean isValidBlock() {
        EntityPlayerSP player = mc.thePlayer;
        return player != null && isValidBlock(heldForPlacement(player));
    }

    private static ItemStack heldForPlacement(EntityPlayerSP player) {
        if (SlotSpoofer.active()) return InventoryStateTracker.heldStack();
        return player == null ? null : player.getHeldItem();
    }

    private static boolean isValidBlock(ItemStack stack) {
        if (stack == null) return false;
        Block block = Block.getBlockFromItem(stack.getItem());
        return block != null && isValidBlock(block);
    }

    private static boolean isValidBlock(Block block) {
        return !isBlockFalling(block) && !isBlockInteractable(block) && isFullBlock(block);
    }

    private static boolean isBlockFalling(Block block) {
        return block == Blocks.sand || block == Blocks.gravel
                || block == Blocks.dragon_egg || block == Blocks.anvil;
    }

    private static boolean isBlockInteractable(Block block) {
        if (block == Blocks.tnt || block instanceof BlockStairs
                || block == Blocks.end_stone || block == Blocks.redstone_ore
                || block == Blocks.cobblestone) {
            return false;
        }
        Boolean cached = INTERACTABLE_CACHE.get(block);
        if (cached != null) return cached;

        Class<?> clazz = block.getClass();
        boolean interactable = false;
        while (true) {
            boolean declares = false;
            for (java.lang.reflect.Method method : clazz.getDeclaredMethods()) {
                if (method.getName().equals("onBlockActivated")) {
                    declares = true;
                    break;
                }
            }
            if (declares) {
                interactable = true;
                break;
            }
            Class<?> superClass = clazz.getSuperclass();
            if (superClass == null || superClass == Block.class) break;
            clazz = superClass;
        }
        INTERACTABLE_CACHE.put(block, interactable);
        return interactable;
    }

    private static boolean isSolidBlock(Block block) {
        return block != null && block.isCollidable() && block.getMaterial().isSolid();
    }

    private static boolean isFullBlock(Block block) {
        if (block instanceof BlockStairs) return false;
        if (mc.theWorld == null) return false;
        net.minecraft.util.AxisAlignedBB box = block.getCollisionBoundingBox(
                mc.theWorld, BlockPos.ORIGIN, block.getDefaultState());
        if (box == null) return false;
        return box.minX == 0.0D && box.minY == 0.0D && box.minZ == 0.0D
                && box.maxX == 1.0D && box.maxY == 1.0D && box.maxZ == 1.0D;
    }

    private static boolean isSlotEmpty(int slot) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || slot < 0) return true;
        ItemStack stack = player.inventory.getStackInSlot(slot);
        return stack == null || stack.stackSize <= 0;
    }

    private static int biggestBlockSlot() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return -1;
        int biggestSlot = -1;
        for (int i = 0; i < 9; i++) {
            if (!isValidBlock(player.inventory.getStackInSlot(i))) continue;
            if (biggestSlot != -1
                    && player.inventory.getStackInSlot(i).stackSize
                    < player.inventory.getStackInSlot(biggestSlot).stackSize) {
                continue;
            }
            biggestSlot = i;
        }
        return biggestSlot;
    }

    // ---- Mouse --------------------------------------------------------------

    @SubscribeEvent
    public void onMouse(MouseEvent event) {
        if (!isEnabled() || !active || mc.currentScreen != null
                || event.button != 1 || !event.buttonstate || !isValidBlock()) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || !isOverAir(player.getPositionVector())) return;
        event.setCanceled(true);
        // With Manual Place off the click is only swallowed; the normal pre-motion solve
        // still owns the placement. Forcing a manual request here made every edge click wait
        // for the C03 and place after movement even when the module was in automatic mode.
        if (options.manualPlace.getValue()) manualPlaceRequest = true;
    }

    // ---- Lifetime -----------------------------------------------------------

    @Override
    public void onEnable() {
        clearSprintControl();
        releaseSlot();
        active = false;
        f5Applied = false;
        targetBlock = null;
        clickTarget = null;
        tickFeet = null;
        solvedThisTick = false;
        pendingSlot = -1;
        placedThisTick = false;
        manualPlace = false;
        lastPlacedYaw = Float.NaN;
        rotationForPacket = null;
        manualPlaceRequest = false;
        blocksPlaced = 0;
        tellyPlusGroundBlocksPlaced = 0;
        stage = 0;
        startY = 256;
        tellyKeepY = 256;
        shouldKeepY = false;
        shouldTower = false;
        overridingSneak = false;
        lastJump = false;
        lastPlacedDeltaX = -1.0F;
        didPlace = false;
        groundTicks = 0;
        airTicks = 0;
        tellyTicksCounter = 0;
        tellyPlaceDelayCounter = 0;
        tellyBlockPlaced = true;
        tellyForwardTicksCount = -1;
        lastPlaceStack = -1;
        renderer.clear();
        renderer.setTarget(null, options.targetBlockColour.getValue());
        switchSlotOnEnable();
    }

    @Override
    public void onDisable() {
        clearSprintControl();
        deactivate();
        renderer.setTarget(null, options.targetBlockColour.getValue());
        releaseSlot();
    }

    private static final class BlockTarget {
        final BlockPos pos;
        final EnumFacing direction;

        BlockTarget(BlockPos pos, EnumFacing direction) {
            this.pos = pos;
            this.direction = direction;
        }
    }

    private static final class Rotation {
        final float pitch;
        final float yaw;

        Rotation(float pitch, float yaw) {
            this.pitch = pitch;
            this.yaw = yaw;
        }

        Rotation add(Rotation other) {
            return new Rotation(pitch + other.pitch, yaw + other.yaw);
        }

        Rotation subtract(Rotation other) {
            return new Rotation(pitch - other.pitch, yaw - other.yaw);
        }
    }

}
