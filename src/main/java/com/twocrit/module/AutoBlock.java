package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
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

/**
 * Sword auto-blocking, split out of Aura so it can run on its own.
 *
 * <p>The modes are Moon Client's Blocking mode list: Pre, Post, Watchdog, Fake, Spoof and
 * Invalid. All of them only run while a sword is held and a threat is inside Block Range,
 * and all of them use the shared Targets filter.</p>
 *
 * <p>What each mode puts on the wire:</p>
 * <ul>
 *   <li>Pre: a C08 with the sword in the pre-motion half of the tick, before the C03.</li>
 *   <li>Post: the same C08 after the C03, at the end of the tick.</li>
 *   <li>Watchdog: one C08 with a null stack, held until the target or the sword is gone.
 *   Moon sends its 1.12-only packets on this mode; this client is 1.8.9, so it uses Moon's
 *   Alternative bypass packet, which is the null-stack C08.</li>
 *   <li>Fake: no packet at all. Only the client holds the sword use, so the pose and the
 *   swing look like a block.</li>
 *   <li>Spoof: a C08 with the sword, then a held-item change and back on the next tick to
 *   clear the server's use state. The block is re-sent every tick.</li>
 *   <li>Invalid: one C08 with a null stack, held until the target or the sword is gone.
 *   It clears the server's use state with a slot change when it turns off.</li>
 * </ul>
 *
 * <p>Unblock On Attack drops the server block before every hit; the mode arms a fresh one on
 * its next pass. Animation holds a pose-only sword use for the modes that keep no client use
 * of their own.</p>
 */
public class AutoBlock extends Module {

    public static final String BLOCK_PRE = "Pre";
    public static final String BLOCK_POST = "Post";
    public static final String BLOCK_WATCHDOG = "Watchdog";
    public static final String BLOCK_FAKE = "Fake";
    public static final String BLOCK_SPOOF = "Spoof";
    public static final String BLOCK_INVALID = "Invalid";

    private static AutoBlock instance;

    private final ModeSetting blockingModeSetting = new ModeSetting("Block Mode",
            new String[]{BLOCK_PRE, BLOCK_POST, BLOCK_WATCHDOG, BLOCK_FAKE,
                    BLOCK_SPOOF, BLOCK_INVALID}, 1);
    private final SliderSetting blockRangeSetting =
            new SliderSetting("Block Range", 6.0, 0.0, 8.0, 0.1);
    /** Restricts blocking to the aura's current target instead of any nearby threat. */
    private final BooleanSetting auraOnlySetting =
            new BooleanSetting("Only when Aura Target", false);
    /** On means blocking waits for the use key. */
    private final BooleanSetting onMouseDownSetting = new BooleanSetting("On Mouse Down", false);
    /** Shows the sword block pose for the modes that keep no client use state. */
    private final BooleanSetting animationSetting = new BooleanSetting("Animation", true);
    /** Drops the server block before every hit; the mode arms a fresh one on its next pass. */
    private final BooleanSetting unblockOnAttackSetting =
            new BooleanSetting("Unblock On Attack", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** The server has an outstanding C08 that this module still owns. */
    private boolean serverBlocking;
    /** Visible slot the live C08 was sent for; a slot change drops the server's use state. */
    private int blockSlot = -1;
    /** Spoof sent its C08 and the next tick's slot change still has to clear it. */
    private boolean spoofBlocking;
    /** The module started the client's sword use, so it may stop it again. */
    private boolean clientBlockActive;
    /** The Animation setting holds a pose-only use that no other state depends on. */
    private boolean animationActive;
    private ItemStack clientBlockStack;
    /** Mode that started the current block, for a clean release on a mode change. */
    private String activeMode;
    private String lastMode;
    /** Client tick of the last C07 or C08, so an attack can be held out of that tick. */
    private int lastBlockPacketTick = -1;
    /** Client tick of the last C08, so one tick cannot send two block interactions. */
    private int lastC08Tick = -1;
    /** Client tick of the last attack, so a C08 cannot follow it in the same tick. */
    private int lastAttackTick = -1;
    /** Invalid's last C08 tick, so the post-attack pass does not repeat it. */
    private int lastInvalidBlockTick = -1;
    /** True while the use key is held down only because On Mouse Down is off. */
    private boolean spoofingUseKey;
    private int spoofedUseKeyCode;
    /** The player entity the stored tick counters belong to. */
    private EntityPlayerSP lastPlayer;
    /** PlayerControllerMP.curBlockDamageMP is private in MCP; cached once for the dig checks. */
    private static Field blockDamageField;
    private static boolean blockDamageFieldUnavailable;

    public AutoBlock() {
        super("AutoBlock", Category.COMBAT);
        instance = this;
        settings.add(blockingModeSetting);
        settings.add(blockRangeSetting);
        settings.add(auraOnlySetting);
        settings.add(onMouseDownSetting);
        settings.add(animationSetting);
        settings.add(unblockOnAttackSetting);
        lastMode = blockingMode();
        MinecraftForge.EVENT_BUS.register(this);
    }

    public static AutoBlock instance() {
        return instance;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        // Fake is the client use itself, so the pose row would do nothing.
        if (setting == animationSetting) return !BLOCK_FAKE.equals(blockingMode());
        return true;
    }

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
            lastC08Tick = -1;
            lastInvalidBlockTick = -1;
        }

        // A hotbar change drops the server's use state without sending a release, so a block
        // armed for another slot is already gone. Do not hold the stale flag; the next arm
        // sends a fresh C08 for the new slot.
        if ((serverBlocking || spoofBlocking) && blockSlot >= 0
                && blockSlot != player.inventory.currentItem) {
            serverBlocking = false;
            spoofBlocking = false;
            blockSlot = -1;
        }

        String mode = blockingMode();
        if (lastMode == null || !lastMode.equals(mode)) {
            resetBlockState();
            lastMode = mode;
        }

        EntityLivingBase threat = blockThreat();
        if (!autoBlockWanted(threat)) {
            stopBlocking(mode);
            return;
        }

        if (activeMode != null && !activeMode.equals(mode)) resetBlockState();
        activeMode = mode;

        ItemStack held = heldSword();
        if (held == null) {
            stopBlocking(mode);
            return;
        }

        // Fake holds a real client use, so it is that pose. The other modes send only packets
        // and get a pose-only use instead.
        if (!BLOCK_FAKE.equals(mode)) ensureAnimationBlock();

        switch (mode) {
            case BLOCK_PRE:
                // Moon's Pre: the C08 goes out before this tick's C03.
                block();
                break;
            case BLOCK_POST:
                // Moon's Post: the C08 waits for the end of the tick, after the C03.
                break;
            case BLOCK_WATCHDOG:
                // Moon's Alternative bypass: one null-stack C08, kept until the block drops.
                if (!serverBlocking) armNullBlock();
                break;
            case BLOCK_FAKE:
                ensureClientBlock();
                break;
            case BLOCK_SPOOF:
                tickSpoof(held);
                break;
            case BLOCK_INVALID:
                if (!serverBlocking) armInvalid();
                break;
            default:
                break;
        }
    }

    private void onEndTick() {
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null || player.isDead) {
            return;
        }
        String mode = blockingMode();
        // Post's C08 has to follow this tick's C03.
        if (BLOCK_POST.equals(mode) && !serverBlocking && autoBlockWanted()
                && armSwordBlock()) {
            serverBlocking = true;
        }
    }

    /** One C08 with the held sword; used by Pre and Post. */
    private boolean armSwordBlock() {
        ItemStack held = heldSword();
        return held != null && sendBlockPacket(held);
    }

    /** Moon's Watchdog and Invalid: a C08 with a null stack. */
    private void armNullBlock() {
        if (sendBlockPacket(null)) {
            serverBlocking = true;
            lastInvalidBlockTick = mc.thePlayer.ticksExisted;
        }
    }

    private void armInvalid() {
        armNullBlock();
    }

    /**
     * Moon's Spoof. A C08 with the sword puts the use state up; the next tick's held-item
     * change and change back clear it, then a fresh C08 goes out. The swap only changes the
     * packet slot, not the client's selected slot.
     */
    private void tickSpoof(ItemStack held) {
        if (spoofBlocking) cancelSpoof();
        if (sendBlockPacket(held)) {
            serverBlocking = true;
            spoofBlocking = true;
        }
    }

    /** Ends a Spoof block with the two slot changes Moon sends. */
    private void cancelSpoof() {
        if (!spoofBlocking) return;
        spoofBlocking = false;
        serverBlocking = false;
        sendSlotSwap();
    }

    /** Clears the server's use state through a held-item change and back. */
    private void cancelUseWithSlotSwap() {
        serverBlocking = false;
        spoofBlocking = false;
        sendSlotSwap();
    }

    private void sendSlotSwap() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null) return;
        int slot = player.inventory.currentItem;
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot % 8 + 1));
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
    }

    /**
     * Releases the block when nothing wants it. The release packet follows the mode: a slot
     * swap for Spoof and Invalid, a C07 for the modes that hold a real use packet.
     */
    private void stopBlocking(String mode) {
        if (BLOCK_SPOOF.equals(mode)) {
            cancelSpoof();
        } else if (BLOCK_INVALID.equals(mode)) {
            if (serverBlocking) cancelUseWithSlotSwap();
        } else if (serverBlocking) {
            unblock();
        }
        serverBlocking = false;
        spoofBlocking = false;
        blockSlot = -1;
        releaseClientBlock();
        releaseAnimationBlock();
        activeMode = null;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void onStartTickLate(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null || player.isDead) {
            return;
        }
        runPostAttackStage();
    }

    /**
     * The post-attack stage. Invalid re-arms with a null-stack C08 here, the way Moon does
     * after a hit; the other modes arm on the next pre-motion pass, and Post waits for the
     * end of the tick.
     */
    private void runPostAttackStage() {
        if (!autoBlockWanted()) return;
        String mode = blockingMode();
        if (BLOCK_INVALID.equals(mode) && !serverBlocking
                && lastInvalidBlockTick != mc.thePlayer.ticksExisted) {
            armInvalid();
        }
    }

    /**
     * Every Moon mode arms its block before the hit or after the movement packet, so no mode
     * has to hold an attack back.
     */
    public static boolean canAuraAttack() {
        return true;
    }

    public static void beforeAuraAttack() {
        AutoBlock block = instance;
        if (block != null && block.isEnabled()) block.prepareForAttack();
    }

    private void prepareForAttack() {
        if (!unblockOnAttackSetting.getValue()) return;
        String mode = blockingMode();
        if (BLOCK_FAKE.equals(mode)) return;
        if (BLOCK_SPOOF.equals(mode)) {
            cancelSpoof();
            return;
        }
        if (BLOCK_INVALID.equals(mode)) {
            cancelUseWithSlotSwap();
            return;
        }
        unblock();
    }

    public static void afterAuraTick() {
        AutoBlock block = instance;
        if (block == null || !block.isEnabled()) return;
        block.runPostAttackStage();
    }

    /**
     * Forge fires this from PlayerControllerMP.attackEntity after the C02 has been queued.
     * This records the hit so a C07 cannot join it in the same tick.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackEntity(AttackEntityEvent event) {
        if (!isEnabled() || event.entityPlayer != mc.thePlayer) return;
        lastAttackTick = event.entityPlayer.ticksExisted;
    }

    /** Arms the server block with a C08. A live block is already a use item. */
    private void block() {
        if (serverBlocking) return;
        if (armSwordBlock()) serverBlocking = true;
    }

    private ItemStack heldSword() {
        EntityPlayerSP player = mc.thePlayer;
        ItemStack held = player == null ? null : player.getHeldItem();
        return held != null && held.getItem() instanceof ItemSword ? held : null;
    }

    /** Releases the server block, if this module owns one. */
    private void unblock() {
        if (!serverBlocking) return;
        sendReleasePacket();
        serverBlocking = false;
    }

    private boolean sendBlockPacket(ItemStack stack) {
        if (mc.getNetHandler() == null || mc.thePlayer == null) return false;
        int tick = mc.thePlayer.ticksExisted;
        // One C08 per tick. Two in one tick is the post-block-place BadPackets streak.
        if (tick == lastC08Tick) return false;
        // A C07 in the same tick owns the use state. Pre, Watchdog, Spoof and Invalid re-arm
        // on their next pass; Post goes out at the end of the tick and may follow the release.
        if (!BLOCK_POST.equals(blockingMode()) && tick == lastBlockPacketTick) return false;
        lastC08Tick = tick;
        lastBlockPacketTick = tick;
        blockSlot = mc.thePlayer.inventory.currentItem;
        mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(stack));
        return true;
    }

    /**
     * Written directly so a release stays ahead of this tick's own movement packet; a queued
     * C07 could be overtaken by those writes.
     */
    private void sendReleasePacket() {
        blockSlot = -1;
        if (mc.thePlayer != null) {
            lastBlockPacketTick = mc.thePlayer.ticksExisted;
        }
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN));
    }

    private String blockingMode() {
        String mode = blockingModeSetting.getValue();
        return mode == null ? BLOCK_POST : mode;
    }

    /** Releases everything this module started and forgets the active stage. */
    private void resetBlockState() {
        String mode = activeMode == null ? blockingMode() : activeMode;
        if (BLOCK_SPOOF.equals(mode)) {
            cancelSpoof();
        } else if (BLOCK_INVALID.equals(mode)) {
            if (serverBlocking) cancelUseWithSlotSwap();
        } else if (serverBlocking && mc.thePlayer != null) {
            sendReleasePacket();
        }
        serverBlocking = false;
        spoofBlocking = false;
        blockSlot = -1;
        releaseClientBlock();
        releaseAnimationBlock();
        activeMode = null;
        lastInvalidBlockTick = -1;
        if (mc.thePlayer != null) {
            lastBlockPacketTick = mc.thePlayer.ticksExisted;
        }
    }

    private boolean autoBlockWanted() {
        return autoBlockWanted(blockThreat());
    }

    private boolean autoBlockWanted(EntityLivingBase threat) {
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        // On Mouse Down follows the interact key; without it the module keeps blocking on its
        // own whenever a threat is in Block Range.
        if (onMouseDownSetting.getValue() && !useKeyHeld()) return false;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return false;
        // Do not block over food, a potion or a bow the player is using.
        if (usingOtherItem()) return false;
        // A live sword use while a block is being dug or broken is a digging-while-using
        // order. Stop blocking for the dig, like the vanilla client does.
        if (isMiningBlock()) return false;
        return threat != null;
    }

    /**
     * The nearest entity inside Block Range. Aura's target is preferred when it is close
     * enough; otherwise a wider scan lets blocking start before the target enters attack
     * Range. With Only when Aura Target on, that target is the only thing the module will
     * block for.
     */
    private EntityLivingBase blockThreat() {
        if (mc.thePlayer == null || mc.theWorld == null) return null;
        Aura aura = Aura.instance();
        EntityLivingBase current = aura != null && aura.isEnabled() ? aura.getTarget() : null;
        double range = blockRangeSetting.getValue();
        if (auraOnlySetting.getValue()) {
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

    /** Starts or refreshes the client-only use that gives Fake its animation. */
    private void ensureClientBlock() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return;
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

    /**
     * Holds a client-only sword use for the modes that only send C08. It is kept apart from
     * {@link #clientBlockActive}, so isBlocking() and the anti-cheat snapshot do not change.
     */
    private void ensureAnimationBlock() {
        if (!animationSetting.getValue()) {
            releaseAnimationBlock();
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemSword)) return;
        // Minecraft stops an item use as soon as the use key is up. The pose-only use has no
        // real key press, so it has to spoof the held state the same way Fake does.
        if (player.isUsingItem()) {
            if (animationActive) holdUseKey();
            return;
        }
        player.setItemInUse(held, held.getMaxItemUseDuration());
        animationActive = true;
        holdUseKey();
    }

    /** Drops the pose-only use, but only when this module started one. */
    private void releaseAnimationBlock() {
        if (!animationActive) return;
        animationActive = false;
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            ItemStack using = player.getItemInUse();
            if (using != null && using.getItem() instanceof ItemSword) player.stopUsingItem();
        }
        releaseUseKey();
    }

    private void releaseClientBlock() {
        if (!clientBlockActive) {
            releaseUseKey();
            return;
        }
        clientBlockActive = false;
        clientBlockStack = null;
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            ItemStack using = player.getItemInUse();
            if (using != null && using.getItem() instanceof ItemSword) player.stopUsingItem();
        }
        releaseUseKey();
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

    /** True while any sword block this module started is up. */
    public static boolean isBlocking() {
        AutoBlock block = instance;
        return block != null && (block.serverBlocking || block.clientBlockActive);
    }

    /**
     * Keeps a visible auto-block alive when On Mouse Down is off. Vanilla releases an item as
     * soon as it is in use while the use key is up, sending a C07 that defeats the client-side
     * modes. Setting the key's held state, without adding a press to its pressTime, stops that
     * release without firing a normal right-click.
     */
    private void holdUseKey() {
        if (onMouseDownSetting.getValue() || mc.gameSettings.keyBindUseItem.isKeyDown()) {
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
     * Marks a manual left click so no C08 joins its C02, and releases the block before a click
     * that starts a dig. Forge's AttackEntityEvent fires after the C02 is queued, so this input
     * event is the last point before vanilla's own packet.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackMouse(MouseEvent event) {
        if (!isEnabled() || event.button != 0 || !event.buttonstate) return;
        if (mc.currentScreen != null || mc.thePlayer == null || !isBlocking()) return;
        // A block under the cursor means a dig starts with this click. Release before it, so
        // the dig packet never joins the server's use state.
        if (mc.objectMouseOver != null
                && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            if (mc.thePlayer.ticksExisted != lastAttackTick) {
                releaseClientBlock();
                unblock();
            }
            return;
        }
        // The C02 follows this input event. Do not add a C08 after it in this tick.
        lastAttackTick = mc.thePlayer.ticksExisted;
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

        // A second C08 from the player's own right-click must not race the mode's block.
        // Fake keeps the player's interaction because its block is the client use itself.
        if (!isEnabled() || !autoBlockWanted()) return;
        if (BLOCK_FAKE.equals(blockingMode())) return;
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

    /**
     * The use key, or the physical right button when Aura swallowed the press so the key
     * state was never set. On Mouse Down keeps working with either source.
     */
    private boolean useKeyHeld() {
        if (mc.gameSettings.keyBindUseItem.isKeyDown()) return true;
        int keyCode = mc.gameSettings.keyBindUseItem.getKeyCode();
        return keyCode != 0 && isUseKeyPhysicallyDown(keyCode);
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

    @Override
    public void onEnable() {
        lastAttackTick = -1;
        lastBlockPacketTick = -1;
        lastC08Tick = -1;
        lastInvalidBlockTick = -1;
        blockSlot = -1;
        spoofBlocking = false;
        animationActive = false;
        lastMode = blockingMode();
    }

    @Override
    public void onDisable() {
        String mode = blockingMode();
        if (BLOCK_SPOOF.equals(mode)) {
            cancelSpoof();
        } else if (BLOCK_INVALID.equals(mode)) {
            if (serverBlocking) cancelUseWithSlotSwap();
        } else if (serverBlocking) {
            sendReleasePacket();
        }
        serverBlocking = false;
        spoofBlocking = false;
        blockSlot = -1;
        releaseClientBlock();
        releaseAnimationBlock();
        activeMode = null;
        lastAttackTick = -1;
        lastC08Tick = -1;
        lastInvalidBlockTick = -1;
        lastPlayer = null;
        lastMode = null;
    }
}
