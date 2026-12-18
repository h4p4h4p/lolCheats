package com.twocrit.module;

import com.twocrit.module.scaffold.ScaffoldBlockFinder;
import com.twocrit.module.scaffold.ScaffoldPlacer;
import com.twocrit.module.scaffold.ScaffoldRender;
import com.twocrit.module.scaffold.ScaffoldRotation;
import com.twocrit.module.scaffold.ScaffoldSettings;
import com.twocrit.settings.Setting;
import com.twocrit.util.ClickArbiter;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.RotationManager;
import com.twocrit.util.SilentLook;
import com.twocrit.util.SlotSpoofer;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Moon Client 4.1.1's ScaffoldWalk, ported to this client.
 *
 * <p>The module is the source's ({@code ScaffoldWalkModule}) with its helpers: the level and
 * edge test, the nearest-block finder, the ray-traced rotation search, the placer, the sneak
 * controller, both tower modes and the sprint handlers. Settings, defaults, ranges, groups and
 * conditions are the source's rows.</p>
 *
 * <p>Forge has no hook inside the patched client methods Moon uses. The same points are
 * reached through PlayerTick: START runs before the player's movement, END runs after it and
 * before the movement packet is built. The block and aim are solved at END. The aim waits for
 * the next walk, so each movement packet carries the aim its own walk was built on. The click
 * is made at the end of the client tick, after that movement packet has gone out. The hotbar
 * is switched with SlotSpoofer for Silent switching. Rendering keeps the existing
 * {@link ScaffoldRender}.</p>
 *
 * <p>Telly is added on top of the walk: it jumps on its own while the player moves,
 * leaves the jump tick empty, then gives a moving player in the air one block a tick
 * under the feet, with the aim put straight on the face. A walk off an edge still places on
 * the tick it falls, as Normal does.</p>
 */
public class Scaffold extends Module {

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final String MODULE = "Scaffold";

    private static Scaffold instance;

    private final ScaffoldSettings options = new ScaffoldSettings();
    private final ScaffoldRender renderer = new ScaffoldRender(this);
    private final ScaffoldBlockFinder finder = new ScaffoldBlockFinder();
    private final ScaffoldRotation rotation = new ScaffoldRotation(this);
    private final ScaffoldPlacer placer = new ScaffoldPlacer(this);
    private final Random random = new Random();

    /** Moon's {@code nl}: the block level the bridge is built on. */
    private double levelY;
    private int previousSlot = -1;
    /** Moon's {@code nj}: a placement happened, so the next look has to keep the aim. */
    private boolean placed;
    private boolean placementDone;
    private boolean aimSentThisTick;
    private boolean sprintSuppressed;
    private int placedBlocks;

    private int sneakTicks;
    private double sneakDistance;
    /**
     * Air ticks: 0 on the ground and on the tick a jump starts. Telly keeps the jump tick
     * empty with it, and Rise's NCP tower uses it the same way the source does.
     */
    private int offGroundTicks;

    private boolean breezlyLeft;
    private int breezlyTicks;

    private float towerYaw;
    private boolean towerJumped;

    private final List<Packet> sprintQueue = new ArrayList<Packet>();
    private boolean flushingSprint;
    private int sprintCooldown;
    private boolean sprintHold;

    public Scaffold() {
        super("Scaffold", Category.MOVEMENT);
        settings.addAll(options.getSettings());
        MinecraftForge.EVENT_BUS.register(this);
        PacketBus.subscribe("Scaffold.outbound", PacketBus.Direction.OUTBOUND, 50,
                this::onOutbound);
        PacketBus.subscribe("Scaffold.inbound", PacketBus.Direction.INBOUND, 50,
                this::onInbound);
        instance = this;
    }

    // ---- Public state other modules use -----------------------------------

    public ScaffoldSettings getOptions() {
        return options;
    }

    public static Scaffold getInstance() {
        return instance;
    }

    public ScaffoldRotation rotation() {
        return rotation;
    }

    public void setPlaced(boolean placed) {
        this.placed = placed;
    }

    public static boolean isSprintSuppressed() {
        return instance != null && instance.isEnabled() && instance.sprintSuppressed;
    }

    public static float[] getAimOverride() {
        if (!isRenderingAim()) return null;
        return new float[]{instance.rotation.yaw(), instance.rotation.pitch()};
    }

    public static boolean isRenderingAim() {
        return instance != null && instance.isEnabled() && instance.aimSentThisTick
                && instance.options.rotate() && instance.rotation.hasTarget();
    }

    public float renderYaw(float partialTicks) {
        return rotation.renderYaw(partialTicks);
    }

    public float renderPitch(float partialTicks) {
        return rotation.renderPitch(partialTicks);
    }

    public int getPlacedBlocks() {
        return placedBlocks;
    }

    public boolean showsBlockCounter() {
        return options.blockCounter();
    }

    public int placeableBlocks() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return 0;
        int count = 0;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.inventory.getStackInSlot(slot);
            if (isBlockStack(stack)) count += stack.stackSize;
        }
        return count;
    }

    public ItemStack counterStack() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        int slot = SlotSpoofer.active() ? SlotSpoofer.serverSlot() : player.inventory.currentItem;
        ItemStack held = player.inventory.getStackInSlot(slot);
        if (isBlockStack(held)) return held;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.getStackInSlot(i);
            if (isBlockStack(stack)) return stack;
        }
        return null;
    }

    /** Builder asks this before it places, so the two never bridge into each other. */
    public boolean isPlaceReady() {
        return isEnabled() && mc.thePlayer != null && finder.getBlockPos() != null
                && needsSupport();
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        return options.isVisible(setting);
    }

    // ---- Lifecycle ---------------------------------------------------------

    @Override
    public void onEnable() {
        EntityPlayerSP player = mc.thePlayer;
        placed = false;
        placementDone = false;
        aimSentThisTick = false;
        sprintSuppressed = !options.allowSprinting();
        finder.clear();
        placedBlocks = 0;
        sneakTicks = 0;
        sneakDistance = 0;
        offGroundTicks = 0;
        breezlyLeft = false;
        breezlyTicks = 0;
        towerJumped = false;
        sprintQueue.clear();
        sprintCooldown = 0;
        sprintHold = false;
        previousSlot = player == null ? -1 : player.inventory.currentItem;
        levelY = player == null ? 0.0D
                : Math.floor(player.getEntityBoundingBox().minY);
        rotation.reset();
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            if (SlotSpoofer.active()) {
                SlotSpoofer.disable();
            } else if (previousSlot >= 0 && !options.switchSilently()) {
                player.inventory.currentItem = previousSlot;
            }
            flushSprint();
            sneakTicks = 0;
            sneakDistance = 0;
            restoreKey(mc.gameSettings.keyBindSneak);
            restoreKey(mc.gameSettings.keyBindLeft);
            restoreKey(mc.gameSettings.keyBindRight);
            restoreKey(mc.gameSettings.keyBindSprint);
        }
        MovementInputStack.uninstall(MODULE);
        finder.clear();
        placed = false;
        placementDone = false;
        aimSentThisTick = false;
        sprintSuppressed = false;
        sprintQueue.clear();
        sprintHold = false;
        previousSlot = -1;
    }

    // ---- Tick entry points -------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onClientTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        aimSentThisTick = false;
        placementDone = false;
        if (!isEnabled()) return;
        if (SlotSpoofer.active()) SlotSpoofer.syncWithServer();
        if (sprintCooldown > 0) sprintCooldown--;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null
                || mc.playerController == null || player.isDead || player.isSpectator()) {
            finder.clear();
            return;
        }

        installSafeWalkCancel();
        offGroundTicks = player.onGround ? 0 : offGroundTicks + 1;
        updateLevel(player);
        ensureBlockSelected();
        sprintTick(player);
        breezlyTick(player);
        limitSpeed(player);
        towerTick(player);
        tellyJumpTick(player);
    }

    /**
     * Solves the block and the aim after the player moved this tick, then asks SilentLook to
     * hold the aim for the next walk. The click runs at the end of the client tick, after
     * this tick's movement packet.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player) return;
        if (mc.theWorld == null || mc.playerController == null
                || player.isDead || player.isSpectator()) {
            finder.clear();
            return;
        }

        // Find the block after the player moved this tick. The old start-of-tick scan looked
        // at the cell the player just left, so the first air cell had no target and the
        // placement came one tick late. Keep the level from the start: after the move the feet
        // are already a little lower, and updating it here would aim one block below the bridge.
        BlockPos targetPos = targetPos(player);
        boolean needsPlace = needsPlace();
        boolean needsSupport = needsSupport();
        boolean targetAir = isReplaceable(targetPos);
        if (needsPlace || needsSupport) {
            finder.findNearestBlock(targetPos, options.searchRadius());
            if (targetAir && finder.getBlockPos() != null) {
                rotation.compute(finder.getBlockPos(), finder.getFacing());
            }
        } else {
            finder.clear();
        }
        // Telly turns the aim straight onto the face. The aim still goes out on the jump
        // tick and the ground ticks, although the click waits, so the server holds the block
        // look before the first air click instead of the forward jump look.
        rotation.step(options.telly() ? 180.0F : options.rotationSpeed(),
                options.useSensitivity());

        if (options.rotate() && rotation.hasTarget() && mc.currentScreen == null
                && (placed || needsSupport || options.keepRotation())) {
            // The row is gone, but the walk still has to follow the aim. MoveFix's Silent
            // correction is passed on every Scaffold aim, so removing the row cannot leave
            // the player walking on the aim and sending the camera.
            if (SilentLook.request(MODULE, CombatArbiter.PRIORITY_PLACE,
                    rotation.yaw(), rotation.pitch(), MoveFix.MODE_SILENT)) {
                aimSentThisTick = true;
            }
        }
        // Moon clears the flag after the look event used it.
        placed = false;
        MovementInputStack.uninstall(MODULE);
    }

    /**
     * Places after the movement packet has gone out. The server has applied this tick's C03
     * by then, so its position is the one the block was solved against. Sprint mode queues
     * the click behind that C03 and releases it here.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onClientTickEnd(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (isEnabled()) attemptPlacement();
        flushSprint();
    }

    /**
     * Moon's Safe-walk mode Normal cancels the SafeWalk event on the ground: with a bridge
     * under the feet, the player must keep walking. The layer sits above SafeWalk and puts the
     * keys the player holds back after SafeWalk zeroed them.
     */
    private void installSafeWalkCancel() {
        if (!ScaffoldSettings.SAFE_NORMAL.equals(options.safeWalkMode())) return;
        MovementInputStack.install(MODULE, MovementInputStack.PRIORITY_SCAFFOLD,
                ScaffoldInput::new);
    }

    private final class ScaffoldInput extends MovementInput {

        private final MovementInput delegate;

        private ScaffoldInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;
            EntityPlayerSP player = mc.thePlayer;
            if (player == null || !player.onGround) return;
            if (!ScaffoldSettings.SAFE_NORMAL.equals(options.safeWalkMode())) return;
            moveForward = keyAxis(mc.gameSettings.keyBindForward, mc.gameSettings.keyBindBack);
            moveStrafe = keyAxis(mc.gameSettings.keyBindLeft, mc.gameSettings.keyBindRight);
        }
    }

    private static float keyAxis(KeyBinding positive, KeyBinding negative) {
        float value = 0.0F;
        if (positive.isKeyDown()) value += 1.0F;
        if (negative.isKeyDown()) value -= 1.0F;
        return value;
    }

    // ---- Level, edge and target -------------------------------------------

    private void updateLevel(EntityPlayerSP player) {
        // A grounded player sets the bridge layer. After a step off, gravity lowers the feet by
        // a small amount before the next tick; following that floor would put the target one
        // block below the bridge and the aim would point at the block's underside. A tower
        // lifts the feet, and only an upward change may follow them; a fall must keep the
        // bridge layer.
        double floor = Math.floor(player.getEntityBoundingBox().minY);
        if (player.onGround || (options.tower() && floor > levelY)) {
            levelY = floor;
        }
    }

    /** Moon's {@code hV}: Keep Y is on and the jump key is not held. */
    private boolean keepYWithoutJump() {
        return options.keepY() && !mc.gameSettings.keyBindJump.isKeyDown();
    }

    private BlockPos targetPos(EntityPlayerSP player) {
        return new BlockPos(player.posX, levelY - 0.5D, player.posZ);
    }

    /** Moon's {@code hP}: Simple checks the cell, Box checks the support under the feet. */
    private boolean needsPlace() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return false;
        BlockPos pos = targetPos(player);
        if (ScaffoldSettings.EDGE_BOX.equals(options.edgeDetection())) {
            return !blockBelow();
        }
        return mc.theWorld.getBlockState(pos).getBlock().isReplaceable(mc.theWorld, pos);
    }

    /** Moon's {@code hQ}: a cell that still needs a block, or feet that still need support. */
    private boolean needsSupport() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return false;
        BlockPos pos = targetPos(player);
        return mc.theWorld.getBlockState(pos).getBlock().isReplaceable(mc.theWorld, pos)
                || !blockBelow();
    }

    /**
     * Telly only places during a moving jump: never on the ground, and never on the
     * tick the jump starts. A walk off an edge is still caught, because that tick falls with a
     * negative motion instead of rising.
     */
    private boolean tellyPlacement(EntityPlayerSP player) {
        if (!options.telly()) return true;
        if (player.onGround) return false;
        if (offGroundTicks == 0 && player.motionY > 0.0D) return false;
        return isMoving(player);
    }

    /**
     * Telly jumps on its own while the player moves. The tower keeps its own jump, and a
     * manual or module jump that already started this tick is left alone.
     */
    private void tellyJumpTick(EntityPlayerSP player) {
        if (!options.telly() || mc.currentScreen != null || !player.onGround) return;
        if (player.isDead || player.isSpectator() || player.isRiding()
                || player.isInWater() || player.isInLava() || player.isOnLadder()) {
            return;
        }
        if (player.motionY > 0.0D) return;
        if (mc.gameSettings.keyBindJump.isKeyDown()) return;
        if (player.movementInput != null && player.movementInput.jump) return;
        if (options.tower() && holdingBlock(player) && shouldTower(true)) return;

        float forward = keyAxis(mc.gameSettings.keyBindForward, mc.gameSettings.keyBindBack);
        float strafe = keyAxis(mc.gameSettings.keyBindLeft, mc.gameSettings.keyBindRight);
        if (forward == 0.0F && strafe == 0.0F) return;

        // Vanilla's sprint jump boost uses rotationYaw. SilentLook may hold the block aim
        // there for this walk, so jump with the camera yaw and put the aim back.
        float aimYaw = player.rotationYaw;
        player.rotationYaw = SilentLook.cameraYaw();
        try {
            player.jump();
        } finally {
            player.rotationYaw = aimYaw;
        }
    }

    /** Moon's {@code hR}: the feet box has a collision below it. */
    private boolean blockBelow() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return false;
        double offsetY = -0.1D;
        AxisAlignedBB box = new AxisAlignedBB(player.posX, player.posY, player.posZ,
                player.posX, player.posY, player.posZ)
                .expand(options.edgeBoxSize(), 0.0D, options.edgeBoxSize());
        for (AxisAlignedBB colliding : mc.theWorld.getCollidingBoundingBoxes(player,
                box.addCoord(0.0D, offsetY, 0.0D))) {
            offsetY = colliding.calculateYOffset(box, offsetY);
        }
        return offsetY == 0.0D;
    }

    // ---- Hotbar ------------------------------------------------------------

    private void ensureBlockSelected() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        if (!options.switchToBlock()) {
            if (SlotSpoofer.active()) SlotSpoofer.disable();
            return;
        }
        int slot = findBlockSlot();
        if (options.switchSilently()) {
            if (slot >= 0) SlotSpoofer.enable(slot);
            else if (SlotSpoofer.active()) SlotSpoofer.disable();
            return;
        }
        if (SlotSpoofer.active()) SlotSpoofer.disable();
        if (slot >= 0) player.inventory.currentItem = slot;
    }

    private int findBlockSlot() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return -1;
        for (int slot = 0; slot < 9; slot++) {
            if (isBlockStack(player.inventory.getStackInSlot(slot))) return slot;
        }
        return -1;
    }

    private boolean isBlockStack(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0 || !(stack.getItem() instanceof ItemBlock)) {
            return false;
        }
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        return block != null && block != Blocks.air;
    }

    // ---- Placement ---------------------------------------------------------

    /**
     * Moon's {@code MinecraftRunTickEvent3} block: up to three placements while the feet still
     * need support, then the jump/sneak/sprint/tower side effects. Runs at the end of the
     * client tick, after the movement packet. The target was solved after the player moved
     * this tick.
     */
    private void attemptPlacement() {
        if (!isEnabled() || placementDone) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null) return;
        if (mc.currentScreen != null || player.isDead || player.isSpectator()) return;
        placementDone = true;
        // Telly gates the bridge click, not the tower. Tower When = Jumping must still
        // place while the player stands on the jump key without a walk key.
        boolean towerPlacement = options.tower() && holdingBlock(player)
                && shouldTower(isMoving(player));
        if (!tellyPlacement(player) && !towerPlacement) {
            updateSneak();
            return;
        }

        BlockPos targetPos = targetPos(player);
        boolean needsSupport = needsSupport();
        if (needsSupport && isReplaceable(targetPos) && finder.getBlockPos() != null) {
            if (!ClickArbiter.tryUse(MODULE, ClickArbiter.PRIORITY_SCAFFOLD,
                    player.ticksExisted)) {
                updateSneak();
                return;
            }
            ClickArbiter.pinVanillaDelay(4);

            boolean spoof = SlotSpoofer.active();
            if (spoof) SlotSpoofer.swapClientToServer();
            try {
                for (int attempt = 0; attempt < 3; attempt++) {
                    BlockPos placePos = finder.getBlockPos();
                    EnumFacing facing = finder.getFacing();
                    if (placePos == null || facing == null) break;
                    if (options.raytrace() && !rotation.isLookingAt(placePos, facing)) break;
                    if (placer.place(placePos, facing)) placedBlocks++;
                    // Telly lays one block a tick for the rest of the jump.
                    if (options.telly() || blockBelow()) break;
                    finder.findNearestBlock(targetPos, options.searchRadius());
                }
            } finally {
                if (spoof) SlotSpoofer.restoreClient();
            }

            if (player.onGround && !blockBelow()
                    && ScaffoldSettings.SAFE_JUMP.equals(options.safeWalkMode())) {
                player.jump();
            }
            if (options.sneaks(ScaffoldSettings.SNEAK_EDGE)) {
                extendSneak(options.randomSneakDuration(random));
            }
            if (options.unSprintOnPlace()) {
                KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
                player.setSprinting(false);
            }
            if (options.tower() && (!keepYWithoutJump() || !isMoving(player))) {
                towerJumped = true;
            }
        } else if (!needsSupport && mc.objectMouseOver != null) {
            ensureBlockSelected();
            int roll = random.nextInt(100) + 1;
            boolean missClick = options.missClickChance() >= roll;
            if (missClick && mc.objectMouseOver.getBlockPos() != null) {
                boolean spoof = SlotSpoofer.active();
                if (spoof) SlotSpoofer.swapClientToServer();
                try {
                    ItemStack held = player.inventory.getCurrentItem();
                    if (isBlockStack(held)) {
                        mc.playerController.sendUseItem(player, mc.theWorld, held);
                        if (options.doubleClickChance() >= random.nextInt(100) + 1) {
                            mc.playerController.sendUseItem(player, mc.theWorld, held);
                        }
                    }
                } finally {
                    if (spoof) SlotSpoofer.restoreClient();
                }
            }
        }

        if (options.sneaks(ScaffoldSettings.SNEAK_DISTANCE)
                && sneakDistance >= options.sneakActivationDistance()) {
            extendSneak(options.randomSneakDuration(random));
        }
        if (options.sneaks(ScaffoldSettings.SNEAK_DELAY)
                && player.ticksExisted % options.sneakActivationDelay() == 0) {
            extendSneak(options.randomSneakDuration(random));
        }
        updateSneak();
    }

    // ---- Sneak -------------------------------------------------------------

    private void extendSneak(int ticks) {
        sneakTicks = Math.max(sneakTicks, ticks);
    }

    /** Moon's {@code MoonClass_lx}: hold sneak for the ticks, then let the key go. */
    private boolean isReplaceable(BlockPos pos) {
        return pos != null && mc.theWorld != null
                && mc.theWorld.getBlockState(pos).getBlock().isReplaceable(mc.theWorld, pos);
    }

    private void updateSneak() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        boolean physical = Keyboard.isCreated() && Keyboard.isKeyDown(key)
                && mc.currentScreen == null;
        boolean sneaking = physical || sneakTicks-- > 0;
        if (sneaking) {
            sneakDistance = 0.0D;
        } else {
            sneakDistance += Math.hypot(player.posX - player.prevPosX,
                    player.posZ - player.prevPosZ);
        }
        KeyBinding.setKeyBindState(key, sneaking);
    }

    // ---- Breezly -----------------------------------------------------------

    private void breezlyTick(EntityPlayerSP player) {
        int leftKey = mc.gameSettings.keyBindLeft.getKeyCode();
        int rightKey = mc.gameSettings.keyBindRight.getKeyCode();
        boolean inGame = mc.currentScreen == null && Keyboard.isCreated();
        KeyBinding.setKeyBindState(rightKey, inGame && Keyboard.isKeyDown(rightKey));
        KeyBinding.setKeyBindState(leftKey, inGame && Keyboard.isKeyDown(leftKey));

        boolean movingForward = player.onGround && player.moveForward > 0.0F && inGame;
        if (movingForward && options.breezlyPattern()) {
            if (breezlyTicks++ >= options.breezlyDelay()) {
                breezlyLeft = !breezlyLeft;
                breezlyTicks = 0;
            }
            KeyBinding.setKeyBindState(breezlyLeft ? leftKey : rightKey, true);
        }
    }

    // ---- Movement ----------------------------------------------------------

    private void limitSpeed(EntityPlayerSP player) {
        if (!options.limitSpeed()) return;
        if (motionSpeed(player) > options.speedLimit() && isMoving(player)
                && player.onGround) {
            setSpeed(options.speedLimit(), movementYaw(player));
        }
    }

    /** Moon's HypixelSprint speed handling. */
    private void sprintTick(EntityPlayerSP player) {
        sprintSuppressed = !options.allowSprinting();
        if (!options.allowSprinting()) {
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
            player.setSprinting(false);
            return;
        }
        if (!ScaffoldSettings.SPRINT_HYPIXEL.equals(options.sprintMode())) return;

        if (mc.gameSettings.keyBindJump.isKeyDown() && isMoving(player)) {
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
            player.setSprinting(false);
        }
        if (motionSpeed(player) > 0.216D && isMoving(player) && player.onGround
                && player.isPotionActive(Potion.moveSpeed)) {
            setSpeed(options.slowSprint() ? 0.108D : 0.126D, movementYaw(player));
        } else if (isMoving(player) && options.slowSprint()) {
            setSpeed(0.122D, movementYaw(player));
        }
    }

    private boolean holdingBlock(EntityPlayerSP player) {
        if (SlotSpoofer.active()) {
            int slot = SlotSpoofer.serverSlot();
            return slot >= 0 && isBlockStack(player.inventory.getStackInSlot(slot));
        }
        return isBlockStack(player.inventory.getCurrentItem());
    }

    private static double motionSpeed(EntityPlayerSP player) {
        return Math.hypot(player.motionX, player.motionZ);
    }

    private static boolean isMoving(EntityPlayerSP player) {
        return player.movementInput != null
                && (player.movementInput.moveForward != 0.0F
                || player.movementInput.moveStrafe != 0.0F);
    }

    /**
     * Moon's {@code MovementUtil.getMovementYaw}. The previous tick's keys were framed on
     * the last rotation the server received, which is not this tick's new aim when Scaffold
     * turns silently.
     */
    private static float movementYaw(EntityPlayerSP player) {
        float yaw = RotationManager.hasServerRotation()
                ? RotationManager.serverYaw() : player.rotationYaw;
        float sin = MathHelper.sin(yaw * 0.017453292F);
        float cos = MathHelper.cos(yaw * 0.017453292F);
        float moveX = player.moveStrafing * cos - player.moveForward * sin;
        float moveZ = player.moveForward * cos + player.moveStrafing * sin;
        return (float) Math.toDegrees(Math.atan2(moveZ, moveX)) - 90.0F;
    }

    private static void setSpeed(double speed, float yaw) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        double radians = Math.toRadians(yaw);
        player.motionX = -Math.sin(radians) * speed;
        player.motionZ = Math.cos(radians) * speed;
    }

    // ---- Towers ------------------------------------------------------------

    private void towerTick(EntityPlayerSP player) {
        if (!options.tower() || !holdingBlock(player)) return;
        // Rise stops its tower while a screen is open, as the source's tower block does.
        if (mc.currentScreen != null) return;

        boolean moving = isMoving(player);
        if (!shouldTower(moving)) return;

        if (ScaffoldSettings.TOWER_NCP.equals(options.towerMode())) {
            // Rise 6.1.30's NCPTower: a block within two blocks, then an item-only C08 each
            // tower tick so the server runs the use. The 0.42 rise starts only at a whole
            // block, so every jump is read as a fresh ground jump. Just above the floor the
            // player goes back onto the block and the rise stops (6.1.30 also zeroes the
            // motion here; 5.99 only snapped). Our Tower When row decides when this runs;
            // Rise gates the tower on the jump key.
            if (!blockNear(2)) return;
            sendFakeUse();
            double fraction = player.posY % 1.0D;
            if (fraction <= 0.00153598D) {
                player.setPosition(player.posX, Math.floor(player.posY), player.posZ);
                player.motionY = 0.42D;
            } else if (fraction < 0.1D && offGroundTicks != 0) {
                player.motionY = 0.0D;
                player.setPosition(player.posX, Math.floor(player.posY), player.posZ);
            }
            // Our walk tower keeps its speed. Rise's NCPTower does not touch the horizontal
            // motion.
            if (moving) {
                setSpeed(motionSpeed(player), movementYaw(player));
            }
            return;
        }

        // Hypixel: jump and stop the motion at the whole block. With Tower When on Jumping
        // the player towers while standing on the jump key; Moving needs a walk key.
        boolean aligned = round(player.posY, 2) == Math.round(player.posY);
        if (!moving) {
            if (player.onGround) {
                towerYaw = SilentLook.cameraYaw();
                player.motionY = 0.41988D;
                towerJumped = true;
            } else if (towerJumped && aligned) {
                player.motionY = 0.0D;
                towerJumped = false;
            }
            return;
        }
        if (player.onGround) {
            towerYaw = SilentLook.cameraYaw();
            player.motionY = 0.41988D;
            towerJumped = true;
        } else if (towerJumped && aligned) {
            player.motionY = 0.0D;
            towerJumped = false;
        }
        setSpeed(0.19D, towerYaw);
    }

    /**
     * The Tower When row: the walk keys or the jump key. Keep Y also stops a walk tower until
     * the jump key goes down, as Moon does.
     */
    private boolean shouldTower(boolean moving) {
        if (keepYWithoutJump() && moving) return false;
        if (ScaffoldSettings.TOWER_WHEN_JUMPING.equals(options.towerWhen())) {
            return mc.gameSettings.keyBindJump.isKeyDown();
        }
        return moving;
    }

    /** Rise's NCP tower needs a non-air block in the 5x5x5 cube around the player. */
    private boolean blockNear(int range) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return false;
        for (int x = -range; x <= range; x++) {
            for (int y = -range; y <= range; y++) {
                for (int z = -range; z <= range; z++) {
                    BlockPos pos = new BlockPos(player.posX + x, player.posY + y,
                            player.posZ + z);
                    if (mc.theWorld.getBlockState(pos).getBlock() != Blocks.air) return true;
                }
            }
        }
        return false;
    }

    /** Rise's item-only C08: no position, so the server runs a use without a block click. */
    private void sendFakeUse() {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement((ItemStack) null));
    }

    private static double round(double value, int decimals) {
        double scale = Math.pow(10.0D, decimals);
        return Math.round(value * scale) / scale;
    }

    // ---- Hypixel sprint packet order --------------------------------------

    private void onInbound(PacketBus.Event event) {
        if (!isEnabled() || !options.allowSprinting()
                || !ScaffoldSettings.SPRINT_HYPIXEL.equals(options.sprintMode())) {
            return;
        }
        if (event.packet() instanceof S08PacketPlayerPosLook) {
            sprintCooldown = 20;
            flushSprint();
        }
    }

    /**
     * Hypixel drops a placement made in the same tick as a jump, so the sprint handler holds
     * the use packet until the movement packet of the tick has gone out, then releases it.
     * The queue is flushed at the end of the tick if no movement packet came.
     */
    private void onOutbound(PacketBus.Event event) {
        if (flushingSprint || !isEnabled() || !options.allowSprinting()
                || !ScaffoldSettings.SPRINT_HYPIXEL.equals(options.sprintMode())) {
            return;
        }
        Packet packet = event.packet();
        boolean canSprint = !mc.gameSettings.keyBindJump.isKeyDown()
                || mc.thePlayer == null || !isMoving(mc.thePlayer);
        if (!canSprint || sprintCooldown > 0) {
            flushSprint();
            return;
        }
        if (packet instanceof C08PacketPlayerBlockPlacement
                || packet instanceof C0APacketAnimation) {
            event.cancel();
            sprintQueue.add(packet);
            sprintHold = true;
        } else if (packet instanceof C03PacketPlayer && sprintHold) {
            // The movement packet first, then the use packets it was held for.
            event.cancel();
            flushingSprint = true;
            try {
                PacketBus.send(packet);
                flushSprint();
            } finally {
                flushingSprint = false;
            }
        }
    }

    private void flushSprint() {
        if (!sprintHold || sprintQueue.isEmpty()) {
            sprintHold = false;
            return;
        }
        List<Packet> waiting = new ArrayList<Packet>(sprintQueue);
        sprintQueue.clear();
        sprintHold = false;
        flushingSprint = true;
        try {
            for (Packet packet : waiting) PacketBus.send(packet);
        } finally {
            flushingSprint = false;
        }
    }

    // ---- Keys --------------------------------------------------------------

    private static void restoreKey(KeyBinding binding) {
        int key = binding.getKeyCode();
        if (key < 0) return;
        KeyBinding.setKeyBindState(key, Keyboard.isCreated() && Keyboard.isKeyDown(key));
    }

}
