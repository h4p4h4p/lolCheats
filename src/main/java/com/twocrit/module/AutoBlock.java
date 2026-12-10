package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.BlinkBlockQueue;
import com.twocrit.util.InventoryStateTracker;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Random;

/**
 * Sword auto-blocking, split out of KillAura so it can run on its own.
 *
 * <p>Rise's KillAura does not keep one permanent block up. It runs a small state machine:
 * pre-block while the aura picks a target, attack, post-attack block, then a post-motion
 * block. Each mode changes one of those stages. Vanilla (re)blocks on the next tick without a
 * hit; Vanilla ReBlock one tick later; Grim swaps the held slot before the block; Old Intave
 * blocks with the client's use state and releases with a slot pair; Watchdog runs a timed
 * block/release cycle with a movement hold. This module keeps that stage machine rather than
 * pulsing a block on a fixed timer.</p>
 *
 * <p>A block or release is written in the pre-motion half of the tick wherever the mode allows
 * it. A C08 or C07 sent after the tick's movement packet is a post block place / post block dig,
 * which Vulcan, Grim and Intave-style BadPackets checks report. No mode schedules a block after
 * movement; the ClientTick END stage only watches health for Smart Blink.</p>
 *
 * <p>We keep our own additions as well: the standalone AutoBlock module, the target filters
 * and block range, the Blink pulse with its movement queue and HUD row, the Lag outbound hold,
 * and the {@link KillAura} attack hook. Watchdog uses the movement hold for its block window
 * because this client has no ping-spoof component. All modes only run while a sword is held
 * and a threat is inside Block Range, except Hypixel, which also watches incoming projectiles
 * and keeps its block for a short time after the threat leaves.</p>
 *
 * <p>The mode list starts with Rise 6.9.95's Auto Block set and keeps its stage order. Lag,
 * Rewound and Hypixel add the block techniques RavenInjection uses. What each mode puts on the
 * wire:</p>
 * <ul>
 *   <li>None: nothing.</li>
 *   <li>Fake: the client use only; the server never sees a block.</li>
 *   <li>Vanilla: client use plus a C08 on ticks without a hit.</li>
 *   <li>Vanilla ReBlock: the same, one tick after the hit.</li>
 *   <li>Lag: a short Vanilla block pulse; its release is held back by outbound lag.</li>
 *   <li>Rewound: a C08 after every attack, with no release before the hit.</li>
 *   <li>Legit: a short-range block held for two ticks before the hit is allowed.</li>
 *   <li>Blink: a held C08 with C03 queued, released together with the queue flush.</li>
 *   <li>Grim: a slot pair before the block, released with C07.</li>
 *   <li>Old Intave: client use plus a C08, released with a slot pair before an attack.</li>
 *   <li>Watchdog: block on one tick, hold C03 and swap to a random slot on the next.</li>
 *   <li>Hypixel: hold the block, release for each attack, and re-block after the hit. An
 *   optional random C09 pair can precede the C07.</li>
 * </ul>
 */
public class AutoBlock extends Module implements PacketHoldCoordinator.Holder {

    public static final String BLOCK_NONE = "None";
    public static final String BLOCK_FAKE = "Fake";
    public static final String BLOCK_VANILLA = "Vanilla";
    public static final String BLOCK_VANILLA_REBLOCK = "Vanilla ReBlock";
    public static final String BLOCK_LAG = "Lag";
    public static final String BLOCK_REWOUND = "Rewound";
    public static final String BLOCK_LEGIT = "Legit";
    public static final String BLOCK_BLINK = "Blink";
    public static final String BLOCK_GRIM = "Grim";
    public static final String BLOCK_OLD_INTAVE = "Old Intave";
    public static final String BLOCK_WATCHDOG = "Watchdog";
    public static final String BLOCK_HYPIXEL = "Hypixel";

    public static final String BLINK_TIMING_FIXED = "Fixed";
    public static final String BLINK_TIMING_SMART = "Smart";

    /** A Blink block is held this many ticks, then released for this many ticks. */
    private static final int BLINK_BLOCK_TICKS = 4;
    private static final int BLINK_GAP_TICKS = 2;

    private static AutoBlock instance;

    private final ModeSetting blockingModeSetting = new ModeSetting("Block Mode",
            new String[]{BLOCK_NONE, BLOCK_FAKE, BLOCK_VANILLA, BLOCK_VANILLA_REBLOCK,
                    BLOCK_LAG, BLOCK_REWOUND, BLOCK_LEGIT, BLOCK_BLINK, BLOCK_GRIM,
                    BLOCK_OLD_INTAVE, BLOCK_WATCHDOG, BLOCK_HYPIXEL}, 2);
    private final SliderSetting blockRangeSetting = new SliderSetting("Block Range", 6.0, 0.0, 8.0, 0.1);
    /** Restricts blocking to the aura's current target instead of any nearby threat. */
    private final BooleanSetting killAuraOnlySetting =
            new BooleanSetting("Only when KillAura Target", false);
    /** Rise's Right Click Only, inverted: on means blocking waits for the use key. */
    private final BooleanSetting onMouseDownSetting = new BooleanSetting("On Mouse Down", false);
    /** Shows a movable HUD row while a Blink block pulse is being held. */
    private final BooleanSetting blinkTextSetting = new BooleanSetting("Blink Text", true);
    private final ModeSetting blinkTimingSetting = new ModeSetting("Blink Timing",
            new String[]{BLINK_TIMING_FIXED, BLINK_TIMING_SMART}, 0);
    private final SliderSetting blinkHoldSetting = new SliderSetting("Blink Hold (ticks)", "Blink Hold",
            BLINK_BLOCK_TICKS, 2, 10, 1);
    private final SliderSetting blinkGapSetting = new SliderSetting("Blink Gap (ticks)", "Blink Gap",
            BLINK_GAP_TICKS, 1, 6, 1);
    private final SliderSetting lagHoldSetting = new SliderSetting("Lag Hold (ticks)", "Lag Hold",
            3, 1, 10, 1);
    private final SliderSetting lagChanceSetting = new SliderSetting("Lag Chance (%)", "Lag Chance",
            100, 0, 100, 5);
    private final SliderSetting lagDurationSetting = new SliderSetting("Lag Duration (ms)", "Lag Duration",
            200, 50, 500, 50);
    /** Hypixel blocks only while the player holds the real use key. */
    private final BooleanSetting holdRightClickSetting = new BooleanSetting("Hold Right Click", false);
    /** Hypixel: a random C09 pair before the C07 forces the server to drop the use state. */
    private final BooleanSetting hypixelSlotSwapSetting =
            new BooleanSetting("Random Slot Swap", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** The server has an outstanding C08 that this module still owns. */
    private boolean serverBlocking;
    /** The module started the client's sword use, so it may stop it again. */
    private boolean clientBlockActive;
    private ItemStack clientBlockStack;
    private int clientBlockSlot = -1;
    /** Mode that started the current block, for a clean release on a mode change. */
    private String activeMode;
    private String lastMode;
    /** Rise's per-mode cycle counter, in ticks. */
    private int blockTicks;
    /** Legit mode's guard time after a block starts. */
    private int legitBlockTicks;
    /** Rise's hitTicks: ticks since the last attack. */
    private int ticksSinceAttack;
    /** Legit and the Watchdog cycles can gate the aura's next click. */
    private boolean attackAllowed = true;
    /** Movement hold used by the packet-ping block cycles. */
    private boolean cycleHoldActive;
    /** A random Watchdog slot was sent and must be restored on release. */
    private boolean randomSlotSent;
    /** Client tick of the last C08, so one tick cannot send two block interactions. */
    private volatile int lastBlockPacketTick = -1;
    /** True while the use key is held down only because On Mouse Down is off. */
    private boolean spoofingUseKey;
    private int spoofedUseKeyCode;

    /** Outbound packets held while Lag delays a block release. */
    private final ArrayDeque<Packet> lagQueue = new ArrayDeque<>();
    private final Object lagQueueLock = new Object();
    private volatile boolean lagHolding;
    private boolean lagBlockActive;
    private int lagBlockStartedTick;
    private int lagNextBlockTick;
    private volatile int lagUntilTick = -1;
    /** Ticks of block left after the last Hypixel threat. */
    private int hypixelCombatTicks;
    /** Last visible slot used by Rewound, so a slot change re-arms its C08. */
    private int rewoundSlot = -1;
    /** The player entity the stored tick counters belong to. */
    private EntityPlayerSP lastPlayer;

    /** Blink blocking: the server block is pulsed while C03 packets are held. */
    private boolean blinkBlockActive;
    private int blinkBlockStartedTick;
    private int blinkNextBlockTick;
    private int blinkBlockHoldTicks = BLINK_BLOCK_TICKS;
    /** Health of the last tick, so a hit can make Smart Blink guard the follow-up. */
    private float lastBlinkHealth = -1.0F;
    private int lastBlinkDamageTick = -1;
    private final Random blinkRandom = new Random();
    /** PlayerControllerMP.curBlockDamageMP is private in MCP; cached once for the dig checks. */
    private static Field blockDamageField;
    private static boolean blockDamageFieldUnavailable;

    public AutoBlock() {
        super("AutoBlock", Category.COMBAT);
        instance = this;
        settings.add(blockingModeSetting);
        settings.add(blockRangeSetting);
        settings.add(killAuraOnlySetting);
        settings.add(onMouseDownSetting);
        settings.add(blinkTextSetting);
        settings.add(blinkTimingSetting);
        settings.add(blinkHoldSetting);
        settings.add(blinkGapSetting);
        settings.add(lagHoldSetting);
        settings.add(lagChanceSetting);
        settings.add(lagDurationSetting);
        settings.add(holdRightClickSetting);
        settings.add(hypixelSlotSwapSetting);
        lastMode = blockingMode();
        MinecraftForge.EVENT_BUS.register(this);
        PacketHoldCoordinator.register("AutoBlock.lag", PacketHoldCoordinator.Direction.OUTBOUND, 95, this);
    }

    public static AutoBlock instance() {
        return instance;
    }

    /**
     * Rise runs the pre-block stage before it chooses the attack, then the post-attack stage
     * after the click, and the final stage after movement. Our KillAura ticks at START, so the
     * high-priority start listener is the pre-block stage and the end listener is Rise's
     * PostMotion stage.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            onStartTick();
        } else {
            onEndTick();
        }
    }

    private void onStartTick() {
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null || player.isDead) {
            resetBlockState();
            return;
        }
        if (player != lastPlayer) {
            if (lastPlayer != null) resetBlockState();
            lastPlayer = player;
            lastMode = blockingMode();
        }

        if (ticksSinceAttack < 1000) ticksSinceAttack++;
        String mode = blockingMode();
        if (!BLOCK_BLINK.equals(mode)) stopBlinkBlock();
        if (lastMode == null || !lastMode.equals(mode)) {
            resetBlockState();
            lastMode = mode;
        }

        if (BLOCK_BLINK.equals(mode)) {
            if (activeMode != null) resetBlockState();
            attackAllowed = true;
            // The pulse starts and ends in the pre-motion half of the tick. A C08 sent at the
            // end of the tick would trail that tick's C03 and read as a post block place.
            maintainBlinkBlock();
            return;
        }
        if (BLOCK_NONE.equals(mode)) {
            resetBlockState();
            return;
        }
        if (BLOCK_LAG.equals(mode)) {
            if (activeMode != null && !activeMode.equals(mode)) resetBlockState();
            activeMode = mode;
            tickLagMode();
            return;
        }
        if (BLOCK_HYPIXEL.equals(mode)) {
            if (activeMode != null && !activeMode.equals(mode)) resetBlockState();
            activeMode = mode;
            preHypixel(blockThreat());
            return;
        }

        EntityLivingBase threat = blockThreat();
        if (!autoBlockWanted(threat)) {
            resetBlockState();
            return;
        }
        if (activeMode != null && !activeMode.equals(mode)) resetBlockState();
        activeMode = mode;
        preBlock(mode, threat);
    }

    /**
     * End half of the tick. Every mode arms its block in the pre-motion pass so the C08 never
     * trails the tick's C03; this pass only watches health for Smart Blink.
     */
    private void onEndTick() {
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null || player.isDead) {
            return;
        }
        updateBlinkHealth(player.ticksExisted);
    }

    /**
     * Pre-motion post-attack stage. Runs after KillAura's start-tick click decision and before
     * the player update sends the C03, so the Vanilla-family block is on the wire ahead of the
     * movement packet instead of trailing it.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onStartTickLate(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null || player.isDead) {
            return;
        }
        String mode = blockingMode();
        if (BLOCK_BLINK.equals(mode) || BLOCK_NONE.equals(mode)
                || BLOCK_LAG.equals(mode) || BLOCK_REWOUND.equals(mode)
                || BLOCK_HYPIXEL.equals(mode)) return;
        if (!autoBlockWanted()) return;
        postAttackBlock(mode, blockThreat());
    }

    private void preBlock(String mode, EntityLivingBase threat) {
        switch (mode) {
            case BLOCK_GRIM:
                // A slot pair before the block masks the C08 as a slot change. The pair makes
                // vanilla drop the use state server-side, so the block below starts a fresh
                // use even though the flag was still set.
                sendSlotSwap();
                serverBlocking = false;
                block(false, false);
                attackAllowed = true;
                return;
            case BLOCK_OLD_INTAVE:
                // The client use state is the point of this mode: a hit thrown while the
                // client is not using the sword reads as an instant attack. The server block
                // has to be up too, or the pre-attack slot release has nothing to release.
                ensureClientBlock();
                block(false, false);
                attackAllowed = true;
                return;
            case BLOCK_LEGIT:
                preLegit(threat);
                return;
            case BLOCK_WATCHDOG:
                preWatchdog();
                return;
            case BLOCK_REWOUND:
                preRewound();
                return;
            case BLOCK_FAKE:
            case BLOCK_VANILLA:
            case BLOCK_VANILLA_REBLOCK:
                ensureClientBlock();
                attackAllowed = true;
                return;
            default:
                attackAllowed = true;
        }
    }

    /**
     * Rise's postAttackBlock, run before movement: Vanilla only blocks on ticks without a hit
     * and Vanilla ReBlock one tick later.
     */
    private void postAttackBlock(String mode, EntityLivingBase threat) {
        switch (mode) {
            case BLOCK_VANILLA:
                if (ticksSinceAttack != 0) block(false, true);
                return;
            case BLOCK_VANILLA_REBLOCK:
                if (ticksSinceAttack == 1) block(false, true);
                return;
            default:
        }
    }

    /** Legit: press into a block only in Rise's short range/hit window, then allow the hit. */
    private void preLegit(EntityLivingBase threat) {
        EntityPlayerSP player = mc.thePlayer;
        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) {
            attackAllowed = true;
            return;
        }

        boolean shouldBlock = hitDistance(threat) < 3.0D && ticksSinceAttack <= 5;
        if (shouldBlock) {
            ensureClientBlock();
            if (!serverBlocking) block(false, true);
            legitBlockTicks++;
            attackAllowed = legitBlockTicks >= 2;
        } else {
            releaseClientBlock();
            unblock(false);
            legitBlockTicks = 0;
            attackAllowed = true;
        }
    }

    /** Rewound: keep a C08 on the server, and re-send it after every attack. */
    private void preRewound() {
        if (isMiningBlock()) {
            unblock(false);
            attackAllowed = true;
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        ItemStack held = player == null ? null : player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) {
            attackAllowed = true;
            return;
        }
        // A held-item change drops the server's use state. Re-arm so this tick can send C08.
        int slot = player.inventory.currentItem;
        if (rewoundSlot >= 0 && rewoundSlot != slot) serverBlocking = false;
        rewoundSlot = slot;
        // No release before the hit: the block stays up through the attack, then a fresh
        // C08 follows on the first tick after it.
        if (!serverBlocking || ticksSinceAttack == 1) {
            sendBlockPacket(held, true);
            serverBlocking = true;
        }
        attackAllowed = true;
    }

    /** Watchdog: block every other tick and swap to a random slot on the held tick. */
    private void preWatchdog() {
        if (isMiningBlock()) {
            blockTicks = 0;
            unblock(false);
            endCycleHold();
            attackAllowed = true;
            return;
        }

        blockTicks++;
        if (blockTicks >= 3) blockTicks = 1;
        if (blockTicks == 1) {
            endCycleHold();
            block(false, true);
        } else if (blockTicks == 2) {
            beginCycleHold();
            if (mc.thePlayer.ticksExisted % 2 == 0) sendRandomSlot();
        }
        attackAllowed = blockTicks >= 2;
    }

    /** Hypixel: hold the block, drop it for the hit, then put it back after the C02. */
    private void preHypixel(EntityLivingBase threat) {
        if (isMiningBlock() || blockRangeSetting.getValue() <= 0.0D) {
            releaseHypixelBlock();
            hypixelCombatTicks = 0;
            attackAllowed = true;
            return;
        }

        KillAura aura = KillAura.instance();
        boolean auraTarget = aura != null && aura.isEnabled() && aura.getTarget() != null;
        boolean combat = threat != null || auraTarget || hasProjectileThreat();
        if (combat) {
            hypixelCombatTicks = 10;
        } else if (hypixelCombatTicks > 0) {
            hypixelCombatTicks--;
        }

        if (hypixelCombatTicks <= 0 || !hypixelWanted()) {
            releaseHypixelBlock();
            attackAllowed = true;
            return;
        }
        ensureClientBlock();
        block(false, false);
        attackAllowed = true;
    }

    private boolean hypixelWanted() {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return false;
        if (usingOtherItem()) return false;
        if (holdRightClickSetting.getValue()) {
            int key = mc.gameSettings.keyBindUseItem.getKeyCode();
            if (!isUseKeyPhysicallyDown(key)) return false;
        }
        return true;
    }

    private void releaseHypixelBlock() {
        if (serverBlocking && hypixelSlotSwapSetting.getValue()) sendHypixelSlotSwap();
        releaseClientBlock();
        unblock(false);
    }

    /**
     * Sends a random C09 and then the current slot before the C07. Myau uses this pair to
     * force the server-side use state to drop before the release packet.
     */
    private void sendHypixelSlotSwap() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null) return;
        int current = player.inventory.currentItem;
        if (current < 0 || current > 8) return;
        int random = randomDifferentSlot(current);
        if (random < 0) return;
        sendSlotPacket(random);
        sendSlotPacket(current);
    }

    /** Incoming arrows and throwables that move toward the player. */
    private boolean hasProjectileThreat() {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        double range = blockRangeSetting.getValue();
        if (range <= 0.0D) return false;
        double rangeSq = range * range;
        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (entity == null || entity.isDead || !isEnemyProjectile(entity)) continue;
            double motionSq = entity.motionX * entity.motionX
                    + entity.motionY * entity.motionY
                    + entity.motionZ * entity.motionZ;
            if (motionSq < 0.04D) continue;
            double dx = eyes.xCoord - entity.posX;
            double dy = eyes.yCoord - (entity.posY + entity.height * 0.5D);
            double dz = eyes.zCoord - entity.posZ;
            double distanceSq = dx * dx + dy * dy + dz * dz;
            if (distanceSq > rangeSq) continue;
            if (distanceSq <= 1.0E-6D) return true;
            double dot = (entity.motionX * dx + entity.motionY * dy + entity.motionZ * dz)
                    / Math.sqrt(motionSq * distanceSq);
            if (dot > 0.7D) return true;
        }
        return false;
    }

    private boolean isEnemyProjectile(Entity entity) {
        if (entity instanceof EntityArrow) {
            return ((EntityArrow) entity).shootingEntity != mc.thePlayer;
        }
        if (entity instanceof EntityFireball) {
            return ((EntityFireball) entity).shootingEntity != mc.thePlayer;
        }
        if (entity instanceof EntityThrowable) {
            return ((EntityThrowable) entity).getThrower() != mc.thePlayer;
        }
        if (entity instanceof EntityFishHook) {
            return ((EntityFishHook) entity).angler != mc.thePlayer;
        }
        return false;
    }

    /**
     * Lag: pulse a Vanilla block, then hold the release in the outbound queue. The server
     * keeps the block while no packet can leave, and the next block starts after the flush.
     */
    private void tickLagMode() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            stopLagBlock();
            releaseLag();
            return;
        }
        int tick = player.ticksExisted;
        if (isMiningBlock()) {
            stopLagBlock();
            releaseLag();
            lagNextBlockTick = tick + 1;
            return;
        }
        if (lagUntilTick >= 0) {
            if (tick < lagUntilTick) return;
            releaseLag();
            lagNextBlockTick = tick + 1;
            return;
        }
        if (lagBlockActive) {
            int hold = Math.max(1, Math.min(10, (int) Math.round(lagHoldSetting.getValue())));
            if (tick - lagBlockStartedTick < hold) return;
            if (shouldStartLag()) {
                startLag(tick);
                stopLagBlock();
                return;
            }
            stopLagBlock();
            lagNextBlockTick = tick + 1;
            return;
        }
        if (tick < lagNextBlockTick) return;
        EntityLivingBase threat = blockThreat();
        if (!autoBlockWanted(threat)) {
            stopLagBlock();
            return;
        }
        startLagBlock(tick);
    }

    private void startLagBlock(int tick) {
        ensureClientBlock();
        block(false, false);
        lagBlockActive = clientBlockActive || serverBlocking;
        lagBlockStartedTick = tick;
    }

    private void stopLagBlock() {
        lagBlockActive = false;
        releaseClientBlock();
        unblock(false);
    }

    private boolean shouldStartLag() {
        double chance = lagChanceSetting.getValue();
        if (chance <= 0.0D) return false;
        if (chance >= 100.0D) return true;
        return blinkRandom.nextDouble() * 100.0D < chance;
    }

    private void startLag(int tick) {
        synchronized (lagQueueLock) {
            if (lagHolding) return;
            lagHolding = true;
        }
        lagUntilTick = tick + Math.max(1, (int) Math.ceil(lagDurationSetting.getValue() / 50.0D));
    }

    private void releaseLag() {
        boolean empty;
        synchronized (lagQueueLock) {
            lagHolding = false;
            empty = lagQueue.isEmpty();
        }
        lagUntilTick = -1;
        if (empty) return;
        flushLag();
    }

    private void flushLag() {
        while (true) {
            Packet packet;
            synchronized (lagQueueLock) {
                packet = lagQueue.poll();
                if (packet == null) return;
            }
            PacketHoldCoordinator.release(PacketHoldCoordinator.Direction.OUTBOUND, packet);
        }
    }

    private void discardLag() {
        synchronized (lagQueueLock) {
            lagHolding = false;
            lagQueue.clear();
        }
        lagUntilTick = -1;
    }

    /** Starts or refreshes the client-only use that gives Vanilla/Fake/Legit their animation. */
    private void ensureClientBlock() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return;
        // A held-item change cancels the server's use state. Re-arm so the caller can send
        // a fresh C08 for the new slot instead of trusting the old block flag.
        int slot = player.inventory.currentItem;
        if (clientBlockActive && clientBlockSlot >= 0 && clientBlockSlot != slot) {
            serverBlocking = false;
        }
        clientBlockSlot = slot;
        // Vanilla can drop the use state on a key release or a screen change. Reassert it
        // while the mode still owns the block instead of leaving a stale active flag.
        if (clientBlockActive && clientBlockStack == held && player.isUsingItem()) return;
        if (clientBlockActive) releaseClientBlock();
        if (player.isUsingItem() && !isBlockingWithSword()) return;

        player.setItemInUse(held, held.getMaxItemUseDuration());
        holdUseKey();
        clientBlockActive = true;
        clientBlockStack = held;
    }

    private void releaseClientBlock() {
        if (!clientBlockActive) {
            releaseUseKey();
            return;
        }
        clientBlockActive = false;
        clientBlockStack = null;
        clientBlockSlot = -1;
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            ItemStack using = player.getItemInUse();
            if (using != null && using.getItem() instanceof ItemSword) player.stopUsingItem();
        }
        releaseUseKey();
    }

    /** Starts the movement hold used by the Watchdog cycles, if a channel exists. */
    private void beginCycleHold() {
        if (cycleHoldActive) return;
        if (BlinkBlockQueue.beginHold()) cycleHoldActive = true;
    }

    /** Releases held C03 after the C07, so movement never arrives while the block is up. */
    private void endCycleHold() {
        if (!cycleHoldActive) return;
        cycleHoldActive = false;
        BlinkBlockQueue.stopHolding();
        BlinkBlockQueue.flush();
    }

    private boolean isMiningBlock() {
        if (mc.playerController == null || mc.objectMouseOver == null
                || mc.objectMouseOver.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return false;
        }
        return blockDamage() > 0.0F;
    }

    private static float blockDamage() {
        if (blockDamageField == null && !blockDamageFieldUnavailable) {
            try {
                blockDamageField = ReflectionHelper.findField(PlayerControllerMP.class,
                        "curBlockDamageMP", "field_78770_f");
                blockDamageField.setAccessible(true);
            } catch (Exception ignored) {
                blockDamageFieldUnavailable = true;
                return 0.0F;
            }
        }
        if (blockDamageField == null) return 0.0F;
        try {
            return blockDamageField.getFloat(Minecraft.getMinecraft().playerController);
        } catch (Exception ignored) {
            blockDamageFieldUnavailable = true;
            return 0.0F;
        }
    }

    /** Send a C09 to a different hotbar slot and back, Rise's Grim/Watchdog mask. */
    private void sendSlotSwap() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null) return;
        int current = player.inventory.currentItem;
        if (current < 0 || current > 8) return;
        int alternate = (current % 8) + 1;
        sendSlotPacket(alternate);
        sendSlotPacket(current);
    }

    /** Rise's Watchdog random slot, restored to the real slot when the mode releases. */
    private void sendRandomSlot() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        int slot = randomDifferentSlot(player.inventory.currentItem);
        if (slot < 0) return;
        sendSlotPacket(slot);
        // The slot change makes vanilla drop the server's use state, so the next block has
        // to start a fresh C08 instead of being suppressed by the old block flag.
        serverBlocking = false;
        randomSlotSent = true;
    }

    private void restoreServerSlot() {
        if (!randomSlotSent) return;
        randomSlotSent = false;
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) sendSlotPacket(player.inventory.currentItem);
    }

    /**
     * A hotbar slot that is neither the visible one nor the server's current one. Sending the
     * slot the server already has is a duplicate C09, which Vulcan/Grim BadPackets report.
     */
    private int randomDifferentSlot(int visible) {
        int server = InventoryStateTracker.serverSlot();
        for (int attempt = 0; attempt < 16; attempt++) {
            int slot = blinkRandom.nextInt(9);
            if (slot != visible && slot != server) return slot;
        }
        for (int slot = 0; slot < 9; slot++) {
            if (slot != visible && slot != server) return slot;
        }
        return -1;
    }

    /** Sends a C09 only when it changes the server's slot, keeping the tracker in step. */
    private void sendSlotPacket(int slot) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null || slot < 0 || slot > 8) return;
        if (InventoryStateTracker.serverSlot() == slot) return;
        InventoryStateTracker.noteSlot(slot);
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
    }

    /**
     * True while any sword block this module started is up. KillAura's Stop on Block reads
     * this to tell AutoBlock's block from one the player is holding themselves.
     */
    public static boolean isBlocking() {
        AutoBlock block = instance;
        return block != null && (block.serverBlocking || block.clientBlockActive
                || block.blinkBlockActive);
    }

    /** Lets the Legit and Watchdog cycles hold the aura's next click. */
    public static boolean canKillAuraAttack() {
        AutoBlock block = instance;
        return block == null || !block.isEnabled() || block.attackAllowed;
    }

    /**
     * Releases the server-side block before KillAura queues its attack packet for the modes
     * that need a clean attack order. Rewound keeps the block up on purpose. The post-attack
     * stage puts the other modes' blocks back before movement.
     */
    public static void beforeKillAuraAttack() {
        AutoBlock block = instance;
        if (block != null && block.isEnabled()) block.prepareForAttack();
    }

    private void prepareForAttack() {
        ticksSinceAttack = 0;
        if (blinkBlockActive) stopBlinkBlock();

        String mode = blockingMode();
        switch (mode) {
            case BLOCK_REWOUND:
                // Keep the server block up through the hit. The next pre-motion pass sends
                // the fresh C08 that gives this mode its name.
                return;
            case BLOCK_LAG:
                // A held C07 would delay the attack. Flush the lag, then release the block.
                releaseLag();
                stopLagBlock();
                return;
            case BLOCK_HYPIXEL:
                releaseHypixelBlock();
                return;
            case BLOCK_OLD_INTAVE:
                // This target reads a C07 immediately before a C02 as an invalid order. A
                // slot pair drops the server's use state the same way a held-item change
                // does, without the release packet.
                releaseViaSlotSwap();
                return;
            case BLOCK_VANILLA:
            case BLOCK_VANILLA_REBLOCK:
            case BLOCK_LEGIT:
                unblock(false);
                return;
            default:
                // The cycle modes have no pre-attack stage of their own. A C02 with the
                // server's use item still up is an invalid attack order, so release here and
                // let the next pre-motion cycle re-block.
                unblock(false);
        }
    }

    /**
     * The post-attack stage, called by KillAura after its click decision and again by the late
     * start pass when KillAura is off. Both calls are pre-motion; only the Vanilla pair blocks
     * here.
     */
    public static void afterKillAuraTick() {
        AutoBlock block = instance;
        if (block == null || !block.isEnabled()) return;
        block.runPostAttackStage();
    }

    private void runPostAttackStage() {
        String mode = blockingMode();
        if (BLOCK_BLINK.equals(mode) || BLOCK_NONE.equals(mode)
                || BLOCK_LAG.equals(mode) || BLOCK_REWOUND.equals(mode)
                || BLOCK_HYPIXEL.equals(mode)) return;
        EntityLivingBase threat = blockThreat();
        if (!autoBlockWanted(threat)) return;
        postAttackBlock(mode, threat);
    }

    /**
     * Forge fires this from PlayerControllerMP.attackEntity after the C02 has been queued, so
     * there is no pre-attack release to do here. KillAura's beforeKillAuraAttack hook owns the
     * release that must precede its click; this records the hit for the post stages, and
     * Hypixel puts its block back after the attack packet.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackEntity(AttackEntityEvent event) {
        if (!isEnabled() || event.entityPlayer != mc.thePlayer) return;
        // A C07 here would trail the C02; it is not a legal substitute for a pre-attack
        // release. Keep the stage bookkeeping only.
        ticksSinceAttack = 0;
        // Hypixel puts the block back after the attack packet, before this tick's movement.
        if (BLOCK_HYPIXEL.equals(blockingMode()) && hypixelCombatTicks > 0 && hypixelWanted()) {
            ensureClientBlock();
            block(false, false);
        }
    }

    private void block(boolean check, boolean interact) {
        // The interact half of Rise's block() only exists to right-click an entity on the
        // client's mouse-over. We keep the parameter so the call sites match the source, but
        // do not place or use another item while blocking.
        // A live server block is already a use item. Another C08 without a release first is a
        // duplicate block-place packet, which is what the BadPackets checks report, so any
        // live block wins regardless of the caller's check flag.
        if (serverBlocking) return;
        ItemStack held = mc.thePlayer == null ? null : mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return;
        if (sendBlockPacket(held, false)) serverBlocking = true;
    }

    private void unblock(boolean swingCheck) {
        if (swingCheck && mc.thePlayer != null && mc.thePlayer.isSwingInProgress) return;
        if (!serverBlocking) return;
        sendReleasePacket();
        serverBlocking = false;
    }

    /**
     * Drops the server's use state with a slot pair instead of C07. Old Intave treats a
     * release immediately before an attack as an invalid order, while a held item change
     * cancels the use on the server just as well.
     */
    private void releaseViaSlotSwap() {
        if (!serverBlocking) return;
        sendSlotSwap();
        serverBlocking = false;
    }

    private boolean sendBlockPacket(ItemStack stack, boolean force) {
        if (mc.getNetHandler() == null || mc.thePlayer == null) return false;
        int tick = mc.thePlayer.ticksExisted;
        if (!force && tick == lastBlockPacketTick) return false;
        lastBlockPacketTick = tick;
        mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(stack));
        return true;

    }

    /**
     * Written directly so a release stays ahead of a held C03 flush, and ahead of this tick's
     * own movement packet; a queued C07 could be overtaken by those writes.
     */
    private void sendReleasePacket() {
        com.twocrit.util.PacketBus.send(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN));
    }

    private String blockingMode() {
        String mode = blockingModeSetting.getValue();
        return mode == null ? BLOCK_VANILLA : mode;
    }

    /** Releases everything this module started and forgets the active stage. */
    private void resetBlockState() {
        stopBlinkBlock();
        releaseLag();
        discardLag();
        lagBlockActive = false;
        lagBlockStartedTick = 0;
        lagNextBlockTick = 0;
        hypixelCombatTicks = 0;
        rewoundSlot = -1;
        if (serverBlocking) sendReleasePacket();
        serverBlocking = false;
        releaseClientBlock();
        endCycleHold();
        restoreServerSlot();
        activeMode = null;
        blockTicks = 0;
        legitBlockTicks = 0;
        attackAllowed = true;
        // A pulse that just stopped flushed its held C03s. Do not put a fresh C08 behind them
        // in the same tick; the next pre-motion pass arms the new mode's block.
        lastBlockPacketTick = mc.thePlayer == null ? -1 : mc.thePlayer.ticksExisted;
    }

    private boolean autoBlockWanted() {
        return autoBlockWanted(blockThreat());
    }

    private boolean autoBlockWanted(EntityLivingBase threat) {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        // On Mouse Down follows the interact key; without it the module keeps blocking on its
        // own whenever a threat is in Block Range.
        if (onMouseDownSetting.getValue() && !mc.gameSettings.keyBindUseItem.isKeyDown()) return false;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return false;
        // Do not block over food, a potion or a bow the player is using.
        if (usingOtherItem()) return false;
        return threat != null;
    }

    /**
     * The nearest entity inside Block Range. KillAura's target is preferred when it is close
     * enough; otherwise a wider scan lets blocking start before the target enters attack Range.
     * With Only when KillAura Target on, that target is the only thing the module will block
     * for.
     */
    private EntityLivingBase blockThreat() {
        if (mc.thePlayer == null || mc.theWorld == null) return null;
        KillAura aura = KillAura.instance();
        EntityLivingBase current = aura != null && aura.isEnabled() ? aura.getTarget() : null;
        double range = blockRangeSetting.getValue();
        if (killAuraOnlySetting.getValue()) {
            if (current == null || !canThreat(current)) return null;
            return hitDistance(current) <= range ? current : null;
        }
        if (range <= 0.0D) return null;
        if (current != null && canThreat(current) && hitDistance(current) <= range) return current;

        EntityLivingBase nearest = null;
        double nearestDistance = range;
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (!canThreat(living)) continue;

            double distance = hitDistance(living);
            if (distance > nearestDistance) continue;
            nearestDistance = distance;
            nearest = living;
        }
        return nearest;
    }

    /** Threats use the same shared Targets filter as every other combat module. */
    private boolean canThreat(EntityLivingBase living) {
        return Targets.canTarget(living);
    }

    /**
     * Blink blocking: the server is told to block for a few ticks, then released. C03 is held
     * for the whole pulse, so the server never sees the player moving while its use-item flag
     * is up. The release flushes the held movement after C07, which is what lets the player
     * attack and sprint away at full speed without a NoSlow movement packet.
     */
    private void maintainBlinkBlock() {
        EntityLivingBase threat = blockThreat();
        if (mc.thePlayer == null || !autoBlockWanted(threat)) {
            stopBlinkBlock();
            return;
        }

        int tick = mc.thePlayer.ticksExisted;
        if (blinkBlockActive) {
            if (tick - blinkBlockStartedTick >= blinkBlockHoldTicks) stopBlinkBlock(threat);
            return;
        }
        if (tick < blinkNextBlockTick || tick == lastBlockPacketTick) return;

        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return;
        if (!BlinkBlockQueue.beginHold()) return;

        blinkBlockHoldTicks = blinkHoldTicks(threat);
        if (!sendBlockPacket(held, false)) {
            // A C08 already went out this tick; leave the pulse off and retry next tick.
            BlinkBlockQueue.stopHolding();
            BlinkBlockQueue.flush();
            return;
        }
        blinkBlockActive = true;
        blinkBlockStartedTick = tick;
    }

    /**
     * Smart timing holds longer when the threat is inside sword reach and keeps the gap short
     * after a hit, while still leaving a real release window so C03 can flow. Fixed keeps the
     * exact pulse the user configured.
     */
    private int blinkHoldTicks(EntityLivingBase threat) {
        int base = Math.max(2, Math.min(10, (int) Math.round(blinkHoldSetting.getValue())));
        if (!isSmartBlink()) return base;

        int hold = base;
        double distance = hitDistance(threat);
        if (distance <= 3.2D) hold += 2;
        else if (distance > 4.5D) hold = Math.max(2, hold - 1);
        if (recentlyDamaged()) hold += 1;
        return Math.max(2, hold + blinkRandom.nextInt(2));
    }

    private int blinkGapTicks(EntityLivingBase threat) {
        int base = Math.max(1, Math.min(6, (int) Math.round(blinkGapSetting.getValue())));
        if (!isSmartBlink() || threat == null) return base;
        if (recentlyDamaged()) return 1;

        double distance = hitDistance(threat);
        if (distance <= 3.2D) return 1;
        if (distance <= 4.5D) return Math.max(1, base - 1);
        return Math.min(6, base + 1);
    }

    private boolean isSmartBlink() {
        return BLINK_TIMING_SMART.equals(blinkTimingSetting.getValue());
    }

    private boolean recentlyDamaged() {
        return mc.thePlayer != null && lastBlinkDamageTick >= 0
                && mc.thePlayer.ticksExisted - lastBlinkDamageTick <= 20;
    }

    private void updateBlinkHealth(int tick) {
        float health = mc.thePlayer.getHealth();
        if (lastBlinkHealth >= 0.0F && health < lastBlinkHealth - 1.0E-4F) {
            lastBlinkDamageTick = tick;
        }
        lastBlinkHealth = health;
    }

    /** Ends the current Blink block, sends C07, then releases the held movement. */
    private void stopBlinkBlock() {
        if (!blinkBlockActive) return;
        stopBlinkBlock(mc.thePlayer == null ? null : blockThreat());
    }

    private void stopBlinkBlock(EntityLivingBase threat) {
        if (!blinkBlockActive) return;
        blinkBlockActive = false;
        BlinkBlockQueue.stopHolding();
        sendReleasePacket();
        BlinkBlockQueue.flush();
        if (mc.thePlayer != null) {
            blinkNextBlockTick = mc.thePlayer.ticksExisted + blinkGapTicks(threat);
        }
    }

    /**
     * Keeps a visible auto-block alive when On Mouse Down is off. Vanilla releases an item as
     * soon as it is in use while the use key is up, sending a C07 that defeats the client-side
     * modes. Setting the key's held state, without adding a press to its pressTime, stops that
     * release without firing a normal right-click.
     */
    private void holdUseKey() {
        boolean hypixel = BLOCK_HYPIXEL.equals(blockingMode());
        if ((!hypixel && onMouseDownSetting.getValue())
                || mc.gameSettings.keyBindUseItem.isKeyDown()) {
            return;
        }
        int keyCode = mc.gameSettings.keyBindUseItem.getKeyCode();
        if (keyCode == 0) return;
        if (spoofingUseKey && spoofedUseKeyCode != keyCode) releaseUseKey();
        KeyBinding.setKeyBindState(keyCode, true);
        spoofingUseKey = true;
        spoofedUseKeyCode = keyCode;
    }

    /**
     * Releases the block before a manual left-click's C02. Forge's AttackEntityEvent fires
     * after the C02 has already been queued, so this event is the last point where the
     * release can still precede the attack.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackMouse(MouseEvent event) {
        if (!isEnabled() || event.button != 0 || !event.buttonstate) return;
        if (mc.currentScreen != null || mc.thePlayer == null || !isBlocking()) return;
        prepareForAttack();
    }

    /**
     * The synthetic use key is held, not clicked. If vanilla's held-right-click path runs
     * anyway, cancellable right-click interactions stop it from sending a second C08.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        // The integrated server fires this too; only cancel the local client's synthetic
        // right-click, never the server's processing of the C08 we sent on purpose.
        if (event.entityPlayer != mc.thePlayer) return;
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR
                && event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (clientBlockActive && spoofingUseKey) {
            event.setCanceled(true);
            return;
        }

        // Rise cancels the player's own right-click while a packet block is active, so a
        // second C08 from vanilla cannot race the mode's own block. Legit, Fake and None
        // keep the player's interaction; Old Intave watches the client's use-item state.
        if (!isEnabled() || !autoBlockWanted()) return;
        String mode = blockingMode();
        if (BLOCK_LEGIT.equals(mode) || BLOCK_FAKE.equals(mode) || BLOCK_NONE.equals(mode)
                || BLOCK_OLD_INTAVE.equals(mode)) {
            return;
        }
        event.setCanceled(true);
    }

    private void releaseUseKey() {
        if (!spoofingUseKey) return;
        spoofingUseKey = false;
        int keyCode = spoofedUseKeyCode;
        spoofedUseKeyCode = 0;
        if (keyCode != 0 && !isUseKeyPhysicallyDown(keyCode)) {
            KeyBinding.setKeyBindState(keyCode, false);
        }
    }

    private boolean isUseKeyPhysicallyDown(int keyCode) {
        if (keyCode < 0) {
            int button = keyCode + 100;
            return button >= 0 && Mouse.isButtonDown(button);
        }
        return keyCode > 0 && Keyboard.isKeyDown(keyCode);
    }

    /** Eating, drinking or drawing a bow; a sword block is not another item in use. */
    private boolean usingOtherItem() {
        return mc.thePlayer.isUsingItem() && !isBlockingWithSword();
    }

    private boolean isBlockingWithSword() {
        ItemStack held = mc.thePlayer.getHeldItem();
        return mc.thePlayer.isUsingItem() && held != null && held.getItem() instanceof ItemSword;
    }

    /** Distance from the player's eyes to the closest point on the target's hitbox. */
    private double hitDistance(EntityLivingBase target) {
        net.minecraft.util.Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        AxisAlignedBB box = target.getEntityBoundingBox();
        double x = MathHelper.clamp_double(eyes.xCoord, box.minX, box.maxX);
        double y = MathHelper.clamp_double(eyes.yCoord, box.minY, box.maxY);
        double z = MathHelper.clamp_double(eyes.zCoord, box.minZ, box.maxZ);
        double dx = eyes.xCoord - x;
        double dy = eyes.yCoord - y;
        double dz = eyes.zCoord - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** True while the server is held in a Blink block pulse. */
    public boolean isBlinkBlockActive() {
        return blinkBlockActive;
    }

    /** Whether Blink is the selected mode. */
    public boolean isBlinkModeSelected() {
        return BLOCK_BLINK.equals(blockingMode());
    }

    /** Whether the Blink Text indicator is switched on. */
    public boolean isBlinkTextEnabled() {
        return blinkTextSetting.getValue();
    }

    @Override
    public boolean holds(PacketHoldCoordinator.Direction direction) {
        return direction == PacketHoldCoordinator.Direction.OUTBOUND && lagHolding;
    }

    @Override
    public boolean hold(PacketHoldCoordinator.Direction direction, Packet packet) {
        if (direction != PacketHoldCoordinator.Direction.OUTBOUND) return false;
        synchronized (lagQueueLock) {
            if (!lagHolding) return false;
            lagQueue.add(packet);
            return true;
        }
    }

    @Override
    public void flush() {
        flushLag();
    }

    @Override
    public void discard() {
        discardLag();
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        // The indicator and timing rows only mean anything while Blink is the mode blocking.
        if (setting == blinkTextSetting || setting == blinkTimingSetting
                || setting == blinkHoldSetting || setting == blinkGapSetting) {
            return BLOCK_BLINK.equals(blockingMode());
        }
        if (setting == lagHoldSetting || setting == lagChanceSetting
                || setting == lagDurationSetting) {
            return BLOCK_LAG.equals(blockingMode());
        }
        if (setting == holdRightClickSetting || setting == hypixelSlotSwapSetting) {
            return BLOCK_HYPIXEL.equals(blockingMode());
        }
        if (setting == onMouseDownSetting) {
            return !BLOCK_HYPIXEL.equals(blockingMode());
        }
        return true;
    }

    @Override
    public void onEnable() {
        lastBlinkHealth = -1.0F;
        lastBlinkDamageTick = -1;
        blinkBlockHoldTicks = BLINK_BLOCK_TICKS;
        ticksSinceAttack = 0;
        attackAllowed = true;
        lagBlockActive = false;
        lagBlockStartedTick = 0;
        lagNextBlockTick = 0;
        hypixelCombatTicks = 0;
        rewoundSlot = -1;
        discardLag();
        lastMode = blockingMode();
    }

    @Override
    public void onDisable() {
        resetBlockState();
        discardLag();
        stopBlinkBlock();
        lastBlinkHealth = -1.0F;
        lastBlinkDamageTick = -1;
        blinkBlockHoldTicks = BLINK_BLOCK_TICKS;
        lagBlockActive = false;
        hypixelCombatTicks = 0;
        rewoundSlot = -1;
        lastPlayer = null;
        lastMode = null;
        attackAllowed = true;
    }
}
