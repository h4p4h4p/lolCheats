package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.PacketHoldCoordinator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemBucketMilk;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * LiquidBounce 0.43.0 NoSlow, adapted to 1.8.9, plus Rise 6.9.95's Intave, Watchdog and
 * Watchdog Prediction modes.
 *
 * <p>The item-use slowdown is cancelled at the input stage: vanilla multiplies the sampled input
 * by 0.2 for a sword block, food, potion or bow, so the wrapper scales the input back up. Each
 * item tree carries LB's Forward/Sideways multipliers. The blocking and consume packet modes
 * release and restore the use item around the movement packet. Soul sand and slowness are motion
 * corrections because 1.8.9 applies those inside the movement code.</p>
 */
public class NoSlowdown extends Module implements PacketHoldCoordinator.Holder {

    public static final String BLOCK_NONE = "None";
    public static final String BLOCK_REUSE = "Reuse";
    public static final String BLOCK_SWITCH = "Switch";
    public static final String BLOCK_INTERACT = "Interact";
    public static final String BLOCK_BLINK = "Blink";
    // FDPClient's sword modes.
    public static final String BLOCK_WATCHDOG = "Watchdog";
    public static final String BLOCK_INVALID = "Invalid";
    public static final String BLOCK_GRIM = "Grim";
    // Rise 6.9.95 NoSlow's IntaveMode.
    public static final String BLOCK_INTAVE = "Intave";
    /** Rise 6.9.95's WatchdogMode, shared by the three item trees. */
    public static final String WATCHDOG = "Watchdog";
    /** Rise 6.9.95's WatchdogPredictionMode, shared by the three item trees. */
    public static final String WATCHDOG_PREDICTION = "Watchdog Prediction";

    public static final String CONSUME_NONE = "None";
    public static final String CONSUME_JUMP = "Jump";
    public static final String CONSUME_RELEASE = "Release";
    public static final String CONSUME_INTAVE = "Intave";
    public static final String BOW_INTAVE = "Intave";

    /** Rise's IntaveMode releases and re-places a blocking sword every fifth tick. */
    private static final int INTAVE_SWORD_INTERVAL = 5;

    private static final float VANILLA_ITEM_SLOWDOWN = 0.2F;
    private static final float VANILLA_SNEAK_SLOWDOWN = 0.3F;
    private static final float VANILLA_SOUL_SAND = 0.4F;

    // Blocking
    private final BooleanSetting blockingSetting = new BooleanSetting("Blocking", "Blocking.Enabled", true);
    private final SliderSetting blockingForwardSetting =
            new SliderSetting("Blocking Forward", "Blocking.Forward", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting blockingSidewaysSetting =
            new SliderSetting("Blocking Sideways", "Blocking.Sideways", 1.0D, 0.0D, 1.0D, 0.05D);
    private final BooleanSetting onlySlowOnServerSideSetting =
            new BooleanSetting("Only Slow on Server Side", "Blocking.OnlySlowOnServerSide", false);
    private final ModeSetting blockingModeSetting = new ModeSetting("Blocking Mode", "Blocking.Mode",
            new String[]{BLOCK_NONE, BLOCK_REUSE, BLOCK_SWITCH, BLOCK_INTERACT, BLOCK_BLINK,
                    BLOCK_WATCHDOG, BLOCK_INVALID, BLOCK_GRIM, BLOCK_INTAVE,
                    WATCHDOG_PREDICTION}, 0);

    // Consume
    private final BooleanSetting consumeSetting = new BooleanSetting("Consume", "Consume.Enabled", true);
    private final SliderSetting consumeForwardSetting =
            new SliderSetting("Consume Forward", "Consume.Forward", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting consumeSidewaysSetting =
            new SliderSetting("Consume Sideways", "Consume.Sideways", 1.0D, 0.0D, 1.0D, 0.05D);
    private final ModeSetting consumeModeSetting = new ModeSetting("Consume Mode", "Consume.Mode",
            new String[]{CONSUME_NONE, CONSUME_JUMP, CONSUME_RELEASE, CONSUME_INTAVE,
                    WATCHDOG, WATCHDOG_PREDICTION}, 0);

    // Bow
    private final BooleanSetting bowSetting = new BooleanSetting("Bow", "Bow.Enabled", true);
    private final SliderSetting bowForwardSetting =
            new SliderSetting("Bow Forward", "Bow.Forward", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting bowSidewaysSetting =
            new SliderSetting("Bow Sideways", "Bow.Sideways", 1.0D, 0.0D, 1.0D, 0.05D);
    private final ModeSetting bowModeSetting = new ModeSetting("Bow Mode", "Bow.Mode",
            new String[]{"None", BOW_INTAVE, WATCHDOG, WATCHDOG_PREDICTION}, 0);

    private final BooleanSetting watchdogSlabSetting =
            new BooleanSetting("Slow down on Slabs", "Watchdog.SlowDownOnSlabs", true);
    private final SliderSetting watchdogPingSpoofSetting =
            new SliderSetting("Max Ping Spoof", "WatchdogPrediction.MaxPingSpoof",
                    8.0D, 0.0D, 30.0D, 1.0D);
    private final SliderSetting watchdogFinishEatingSetting =
            new SliderSetting("When to Finish Eating", "WatchdogPrediction.FinishEating",
                    30.0D, 20.0D, 36.0D, 1.0D);
    private final BooleanSetting watchdogSprintSetting =
            new BooleanSetting("Non-Blink Speed Bypass", "WatchdogPrediction.NonBlinkSpeedBypass",
                    true);

    // Movement corrections
    private final BooleanSetting sneakingSetting =
            new BooleanSetting("Sneaking", "Sneaking.Enabled", true);
    private final SliderSetting sneakMultiplierSetting =
            new SliderSetting("Min Multiplier", "Sneaking.MinMultiplier", 1.0D, 0.3D, 1.0D, 0.05D);
    private final BooleanSetting soulsandSetting =
            new BooleanSetting("Soul Sand", "Soulsand.Enabled", true);
    private final SliderSetting soulsandMultiplierSetting =
            new SliderSetting("Soul Sand Multiplier", "Soulsand.Multiplier", 1.0D, 0.4D, 2.0D, 0.05D);
    private final BooleanSetting slownessSetting =
            new BooleanSetting("Slowness", "Slowness.Enabled", true);
    private final SliderSetting slownessMultiplierSetting =
            new SliderSetting("Per Level Multiplier", "Slowness.PerLevelMultiplier", 0.0D, 0.0D, 0.15D, 0.005D);

    private final Minecraft mc = Minecraft.getMinecraft();

    private boolean releasedUseItem;
    private boolean switchedSlot;
    private boolean pendingInteract;
    private int originalSlot;

    /** Read by the packet-hold handler on the channel thread, written by the client tick. */
    private volatile boolean intaveHolding;
    /** Rise's dispatch(): the movement packet sent after the release cycle passes unheld. */
    private volatile boolean intaveDispatch;
    private final Object intaveLock = new Object();
    private final Deque<Packet> intaveQueue = new ArrayDeque<>();

    /** Rise Watchdog's slab/partial-block state and the forwarded Y nudge. */
    private boolean watchdogDisable;
    private int watchdogOffGroundTicks;
    private volatile boolean watchdogNudge;

    /** Watchdog Prediction counts item-use ticks and holds movement after Max Ping Spoof. */
    private int watchdogPredictionTicks;
    private boolean watchdogPredictionWasUsing;
    private volatile boolean watchdogPredictionHolding;
    private final Object watchdogPredictionLock = new Object();
    private final Deque<Packet> watchdogPredictionQueue = new ArrayDeque<>();
    private final PacketHoldCoordinator.Holder watchdogPredictionHolder =
            new WatchdogPredictionHolder();

    public NoSlowdown() {
        super("NoSlowdown", Category.MOVEMENT);
        settings.add(blockingSetting);
        settings.add(blockingForwardSetting);
        settings.add(blockingSidewaysSetting);
        settings.add(onlySlowOnServerSideSetting);
        settings.add(blockingModeSetting);
        settings.add(consumeSetting);
        settings.add(consumeForwardSetting);
        settings.add(consumeSidewaysSetting);
        settings.add(consumeModeSetting);
        settings.add(bowSetting);
        settings.add(bowForwardSetting);
        settings.add(bowSidewaysSetting);
        settings.add(bowModeSetting);
        settings.add(watchdogSlabSetting);
        settings.add(watchdogPingSpoofSetting);
        settings.add(watchdogFinishEatingSetting);
        settings.add(watchdogSprintSetting);
        settings.add(sneakingSetting);
        settings.add(sneakMultiplierSetting);
        settings.add(soulsandSetting);
        settings.add(soulsandMultiplierSetting);
        settings.add(slownessSetting);
        settings.add(slownessMultiplierSetting);
        // Mode-specific options get their own dropdown, as Step's NCP settings do. Left flat,
        // Watchdog's rows landed directly under the Bow toggle, where they read as Bow's
        // options and hid the fact that they belong to the selected mode.
        watchdogSlabSetting.setGroup(WATCHDOG);
        watchdogPingSpoofSetting.setGroup(WATCHDOG_PREDICTION);
        watchdogFinishEatingSetting.setGroup(WATCHDOG_PREDICTION);
        watchdogSprintSetting.setGroup(WATCHDOG_PREDICTION);
        PacketHoldCoordinator.register("NoSlowdown.intave",
                PacketHoldCoordinator.Direction.OUTBOUND, 90, this);
        PacketHoldCoordinator.register("NoSlowdown.watchdogPrediction",
                PacketHoldCoordinator.Direction.OUTBOUND, 89, watchdogPredictionHolder);
        PacketBus.subscribe("NoSlowdown.watchdog", PacketBus.Direction.OUTBOUND, 30,
                this::onWatchdogOutbound);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == blockingSetting) return true;
        if (setting == blockingForwardSetting || setting == blockingSidewaysSetting
                || setting == onlySlowOnServerSideSetting || setting == blockingModeSetting) {
            return blockingSetting.getValue();
        }
        if (setting == consumeSetting) return true;
        if (setting == consumeForwardSetting || setting == consumeSidewaysSetting
                || setting == consumeModeSetting) {
            return consumeSetting.getValue();
        }
        if (setting == bowSetting) return true;
        if (setting == bowForwardSetting || setting == bowSidewaysSetting || setting == bowModeSetting) {
            return bowSetting.getValue();
        }
        if (setting == watchdogSlabSetting) {
            return watchdogSelected();
        }
        if (setting == watchdogPingSpoofSetting || setting == watchdogFinishEatingSetting
                || setting == watchdogSprintSetting) {
            return watchdogPredictionSelected();
        }
        if (setting == sneakingSetting) return true;
        if (setting == sneakMultiplierSetting) return sneakingSetting.getValue();
        if (setting == soulsandSetting) return true;
        if (setting == soulsandMultiplierSetting) return soulsandSetting.getValue();
        if (setting == slownessSetting) return true;
        if (setting == slownessMultiplierSetting) return slownessSetting.getValue();
        return super.isSettingVisible(setting);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        EntityPlayer player = event.player;
        if (player == null || player != mc.thePlayer) return;

        if (event.phase == TickEvent.Phase.START) {
            releasedUseItem = false;
            switchedSlot = false;
            pendingInteract = false;
            if (!isEnabled() || !(player instanceof EntityPlayerSP)) {
                releaseIntaveHold();
                stopWatchdogPredictionHold();
                watchdogNudge = false;
                watchdogDisable = false;
                watchdogOffGroundTicks = 0;
                return;
            }

            EntityPlayerSP sp = (EntityPlayerSP) player;
            if (needsInputWrapper()) {
                MovementInputStack.install("NoSlowdown", MovementInputStack.PRIORITY_NO_SLOW,
                        inner -> new NoSlowdownInput(inner, this));
            }

            updateWatchdog(sp);
            updateWatchdogPrediction(sp);
            if (shouldToggleBlock(sp)) {
                preBlockAction(sp);
            }
            if (CONSUME_RELEASE.equals(consumeModeSetting.getValue())
                    && consumeSetting.getValue() && isConsuming(sp) && isMoving(sp)) {
                sendReleaseUseItem();
            }
            updateIntaveHold(sp);
            return;
        }

        MovementInputStack.uninstall("NoSlowdown");
        if (!isEnabled()) return;

        applySoulSand((EntityPlayerSP) player);
        applySlowness((EntityPlayerSP) player);
    }

    /**
     * PlayerTickEvent ends before EntityPlayerSP sends its C03, so the block has to be restored
     * after the client tick has sent the movement packet.
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            releasedUseItem = false;
            switchedSlot = false;
            pendingInteract = false;
            stopWatchdogPredictionHold();
            watchdogPredictionTicks = 0;
            watchdogPredictionWasUsing = false;
            watchdogNudge = false;
            watchdogDisable = false;
            watchdogOffGroundTicks = 0;
            return;
        }

        if (switchedSlot) {
            switchedSlot = false;
            sendSlot(originalSlot);
            if (isUsingSword(player)) sendBlockPlacement(player);
            return;
        }
        if (pendingInteract) {
            pendingInteract = false;
            sendSlot(player.inventory.currentItem);
            if (isUsingSword(player)) sendBlockPlacement(player);
            return;
        }
        if (!releasedUseItem) return;
        releasedUseItem = false;
        if (isUsingSword(player)) sendBlockPlacement(player);
    }

    private void preBlockAction(EntityPlayerSP player) {
        String mode = blockingModeSetting.getValue();
        if (mode == null) mode = BLOCK_NONE;

        if (BLOCK_REUSE.equals(mode) || BLOCK_BLINK.equals(mode)) {
            sendReleaseUseItem();
            releasedUseItem = true;
        } else if (BLOCK_SWITCH.equals(mode)) {
            originalSlot = player.inventory.currentItem;
            sendSlot((originalSlot + 1) % 9);
            switchedSlot = true;
        } else if (BLOCK_INTERACT.equals(mode)) {
            originalSlot = player.inventory.currentItem;
            pendingInteract = true;
        } else if (BLOCK_WATCHDOG.equals(mode)) {
            // Rise's WatchdogMode: switching away and back drops the server's use-item state
            // without the invalid placement the old FDP port sent.
            sendWatchdogSlotSpoof(player);
        } else if (WATCHDOG_PREDICTION.equals(mode)) {
            // Rise's WatchdogPredictionMode sword branch: release, then resend the slot.
            sendReleaseUseItem();
            sendSlot(player.inventory.currentItem);
        } else if (BLOCK_INVALID.equals(mode)) {
            // FDPClient InvalidC08: a placement at an invalid position every third tick.
            if (player.ticksExisted % 3 == 0) sendInvalidPlacement(1, null);
        } else if (BLOCK_GRIM.equals(mode)) {
            // FDPClient Grim2371: re-send the held item as a placement every tick.
            sendInvalidPlacement(255, player.getCurrentEquippedItem());
        }
    }

    /** Rise's WatchdogMode sword cycle: a random slot, then the real slot. */
    private void sendWatchdogSlotSpoof(EntityPlayerSP player) {
        int original = player.inventory.currentItem;
        int fake = original % 7 + (int) (Math.random() * 2.0D) + 1;
        sendSlot(fake);
        sendSlot(original);
    }

    /** C08 at a position no server can resolve, the shape the FDP sword modes rely on. */
    private void sendInvalidPlacement(int direction, ItemStack stack) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(
                new BlockPos(-1, -1, -1), direction, stack, 0.0F, 0.0F, 0.0F));
    }

    private boolean needsInputWrapper() {
        return blockingSetting.getValue() || consumeSetting.getValue()
                || bowSetting.getValue() || sneakingSetting.getValue();
    }

    private boolean shouldToggleBlock(EntityPlayerSP player) {
        return isUsingSword(player) && player.movementInput != null && isMoving(player);
    }

    private boolean isUsingSword(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        return held != null && held.getItem() instanceof ItemSword;
    }

    private boolean isConsuming(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null) return false;
        Item item = held.getItem();
        return item instanceof ItemFood || item instanceof ItemPotion || item instanceof ItemBucketMilk;
    }

    private boolean isDrawingBow(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        return held != null && held.getItem() instanceof ItemBow;
    }

    private static boolean isMoving(EntityPlayerSP player) {
        return player.moveForward != 0.0F || player.moveStrafing != 0.0F;
    }

    private boolean watchdogSelected() {
        return WATCHDOG.equals(blockingModeSetting.getValue())
                || WATCHDOG.equals(consumeModeSetting.getValue())
                || WATCHDOG.equals(bowModeSetting.getValue());
    }

    /** True when the stack belongs to a tree whose mode is Rise's Watchdog. */
    private boolean watchdogItemSelected(ItemStack stack) {
        if (stack == null) return false;
        Item item = stack.getItem();
        if (item instanceof ItemSword) {
            return blockingSetting.getValue()
                    && WATCHDOG.equals(blockingModeSetting.getValue());
        }
        if (item instanceof ItemFood || item instanceof ItemPotion || item instanceof ItemBucketMilk) {
            return consumeSetting.getValue()
                    && WATCHDOG.equals(consumeModeSetting.getValue());
        }
        if (item instanceof ItemBow) {
            return bowSetting.getValue()
                    && WATCHDOG.equals(bowModeSetting.getValue());
        }
        return false;
    }

    private boolean watchdogUsing(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        return watchdogItemSelected(player.getCurrentEquippedItem());
    }

    private boolean watchdogSlowdownAllowed(EntityPlayerSP player) {
        return !watchdogDisable || player.onGround;
    }

    /**
     * Rise's WatchdogMode PreMotion branch. A partial block (slab, stair, farmland) sets the
     * disable flag while on the ground; the flag is cleared again once the player stands on a
     * full block and is not using an item. A non-sword use on the ground gets a 0.001 Y nudge,
     * and while disabled in the air the horizontal motion is reduced to a tenth.
     */
    private void updateWatchdog(EntityPlayerSP player) {
        if (!watchdogSelected()) {
            watchdogDisable = false;
            watchdogOffGroundTicks = 0;
            watchdogNudge = false;
            return;
        }

        if (!watchdogSlabSetting.getValue()) {
            watchdogDisable = false;
        } else {
            boolean partialBlock = Math.abs(player.posY - Math.round(player.posY)) > 0.03D;
            if (partialBlock && player.onGround) {
                watchdogDisable = true;
            } else if (player.onGround && !player.isUsingItem()) {
                watchdogDisable = false;
            }
        }

        if (!watchdogUsing(player) || isUsingSword(player)) {
            watchdogNudge = false;
            return;
        }

        watchdogOffGroundTicks = player.onGround ? 0 : watchdogOffGroundTicks + 1;
        watchdogNudge = player.onGround && !watchdogDisable;
        if (watchdogDisable && !player.onGround) {
            player.motionX *= 0.1D;
            player.motionZ *= 0.1D;
        }
    }

    private boolean isWatchdogUseItem(ItemStack stack) {
        if (stack == null) return false;
        Item item = stack.getItem();
        if (item instanceof ItemFood || item instanceof ItemBow || item instanceof ItemBucketMilk) {
            return true;
        }
        return item instanceof ItemPotion && !ItemPotion.isSplash(stack.getMetadata());
    }

    /**
     * Rise's right-click gate: a food, potion or bow use has to start in the air. On the ground
     * the click is turned into a jump and the use is cancelled.
     */
    @SubscribeEvent
    public void onWatchdogRightClick(PlayerInteractEvent event) {
        if (!isEnabled() || event.entityPlayer != mc.thePlayer
                || !(event.entityPlayer instanceof EntityPlayerSP)) {
            return;
        }
        EntityPlayerSP player = (EntityPlayerSP) event.entityPlayer;
        ItemStack held = player.getCurrentEquippedItem();
        if (!watchdogItemSelected(held) || !isWatchdogUseItem(held)) return;

        if (watchdogOffGroundTicks < 2 && watchdogOffGroundTicks != 0 && !watchdogDisable) {
            event.setCanceled(true);
        } else if (player.onGround) {
            player.jump();
            event.setCanceled(true);
        }
    }

    /** Adds Rise's 0.001 Y nudge to the movement packet, leaving the client's position alone. */
    private void onWatchdogOutbound(PacketBus.Event event) {
        if (!watchdogNudge || !isEnabled()) return;
        Packet packet = event.packet();
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            C03PacketPlayer.C06PacketPlayerPosLook movement =
                    (C03PacketPlayer.C06PacketPlayerPosLook) packet;
            event.replace(new C03PacketPlayer.C06PacketPlayerPosLook(
                    movement.getPositionX(), movement.getPositionY() + 0.001D,
                    movement.getPositionZ(), movement.getYaw(), movement.getPitch(),
                    movement.isOnGround()));
        } else if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            C03PacketPlayer.C04PacketPlayerPosition movement =
                    (C03PacketPlayer.C04PacketPlayerPosition) packet;
            event.replace(new C03PacketPlayer.C04PacketPlayerPosition(
                    movement.getPositionX(), movement.getPositionY() + 0.001D,
                    movement.getPositionZ(), movement.isOnGround()));
        }
    }

    private boolean watchdogPredictionSelected() {
        return WATCHDOG_PREDICTION.equals(blockingModeSetting.getValue())
                || WATCHDOG_PREDICTION.equals(consumeModeSetting.getValue())
                || WATCHDOG_PREDICTION.equals(bowModeSetting.getValue());
    }

    /** True while the item in use belongs to a tree whose mode is Watchdog Prediction. */
    private boolean watchdogPredictionUsing(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null) return false;
        Item item = held.getItem();
        if (item instanceof ItemSword) {
            return blockingSetting.getValue()
                    && WATCHDOG_PREDICTION.equals(blockingModeSetting.getValue());
        }
        if (item instanceof ItemFood || item instanceof ItemPotion || item instanceof ItemBucketMilk) {
            return consumeSetting.getValue()
                    && WATCHDOG_PREDICTION.equals(consumeModeSetting.getValue());
        }
        if (item instanceof ItemBow) {
            return bowSetting.getValue()
                    && WATCHDOG_PREDICTION.equals(bowModeSetting.getValue());
        }
        return false;
    }

    /** The delayed-use half of Rise's mode: food, potions and bows, but not a sword. */
    private boolean watchdogPredictionDelaysUse(EntityPlayerSP player) {
        return !isUsingSword(player);
    }

    private int watchdogPingSpoof() {
        return (int) Math.round(watchdogPingSpoofSetting.getValue());
    }

    private boolean shouldWatchdogSprint(EntityPlayerSP player) {
        return !Scaffold.isSprintSuppressed()
                && watchdogSprintSetting.getValue()
                && watchdogPredictionUsing(player)
                && watchdogPredictionTicks <= watchdogPingSpoof();
    }

    /**
     * Rise's WatchdogPredictionMode: after Max Ping Spoof ticks the outgoing movement is held,
     * and after When to Finish Eating the use is stopped. The counter resets and the hold is
     * released as soon as the item is no longer in use.
     */
    private void updateWatchdogPrediction(EntityPlayerSP player) {
        boolean using = watchdogPredictionUsing(player);
        if (!using) {
            if (watchdogPredictionWasUsing) {
                watchdogPredictionWasUsing = false;
                watchdogPredictionTicks = 0;
                stopWatchdogPredictionHold();
            }
            return;
        }

        watchdogPredictionWasUsing = true;
        if (shouldWatchdogSprint(player) && player.moveForward > 0.0F) {
            player.setSprinting(true);
        }
        if (!watchdogPredictionDelaysUse(player)) return;

        if (watchdogPredictionTicks < 10000) watchdogPredictionTicks++;
        if (watchdogPredictionTicks > watchdogPingSpoof()) {
            watchdogPredictionHolding = true;
        }
        if (watchdogPredictionTicks > Math.round(watchdogFinishEatingSetting.getValue())) {
            // Rise stops the use here rather than letting the item finish on the server.
            int useKey = mc.gameSettings.keyBindUseItem.getKeyCode();
            if (useKey != 0) KeyBinding.setKeyBindState(useKey, false);
            sendReleaseUseItem();
            player.stopUsingItem();
        }
    }

    private void applySoulSand(EntityPlayerSP player) {
        if (!soulsandSetting.getValue() || !player.onGround) return;
        if (!isOnSoulSand(player)) return;
        double factor = soulsandMultiplierSetting.getValue() / VANILLA_SOUL_SAND;
        player.motionX *= factor;
        player.motionZ *= factor;
    }

    private void applySlowness(EntityPlayerSP player) {
        if (!slownessSetting.getValue()) return;
        double perLevel = slownessMultiplierSetting.getValue();
        if (perLevel <= 0.0D) return;

        PotionEffect effect = player.getActivePotionEffect(Potion.moveSlowdown);
        if (effect == null) return;
        double reduction = perLevel * (effect.getAmplifier() + 1);
        if (reduction >= 0.95D) reduction = 0.95D;
        double factor = 1.0D / (1.0D - reduction);
        player.motionX *= factor;
        player.motionZ *= factor;
    }

    private boolean isOnSoulSand(EntityPlayer player) {
        double y = player.getEntityBoundingBox().minY - 0.1D;
        BlockPos below = new BlockPos(player.posX, y, player.posZ);
        Block block = mc.theWorld.getBlockState(below).getBlock();
        return block == Blocks.soul_sand;
    }

    private void sendReleaseUseItem() {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN));
    }

    private void sendBlockPlacement(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        ItemStack held = player.getCurrentEquippedItem();
        if (held != null) mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(held));
    }

    private void sendSlot(int slot) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
    }

    @Override
    public String getTag() {
        return blockingModeSetting.getValue();
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        MovementInputStack.uninstall("NoSlowdown");
        releasedUseItem = false;
        switchedSlot = false;
        pendingInteract = false;
        releaseIntaveHold();
        stopWatchdogPredictionHold();
        watchdogPredictionTicks = 0;
        watchdogPredictionWasUsing = false;
        watchdogNudge = false;
        watchdogDisable = false;
        watchdogOffGroundTicks = 0;
    }

    // ------------------------------------------------------------------
    // Intave (Rise 6.9.95 NoSlow's IntaveMode)
    // ------------------------------------------------------------------

    /**
     * Rise's PreMotion branch: while a released/held item is in use, outgoing movement is held
     * back so the server can be shown the use ending before it sees the movement. A blocking
     * sword is released and re-placed every five ticks; a sword placement is a no-op use, so
     * this clears the server's use-item state without starting a new use. Food and a drawn bow
     * hold the movement until the use ends. Potions and milk only lose the slowdown, exactly as
     * in Rise. Only C03 packets are held, so unrelated traffic is never delayed.
     */
    private void updateIntaveHold(EntityPlayerSP player) {
        boolean hold = false;
        if (player.isUsingItem() && !player.isRiding()) {
            ItemStack held = player.getCurrentEquippedItem();
            if (held != null) {
                Item item = held.getItem();
                if (item instanceof ItemSword) {
                    hold = blockingSetting.getValue()
                            && BLOCK_INTAVE.equals(blockingModeSetting.getValue());
                    if (hold && player.ticksExisted % INTAVE_SWORD_INTERVAL == 0) {
                        sendReleaseUseItem();
                        sendBlockPlacement(player);
                        flush();
                        intaveDispatch = true;
                    }
                } else if (item instanceof ItemFood) {
                    hold = consumeSetting.getValue()
                            && CONSUME_INTAVE.equals(consumeModeSetting.getValue());
                } else if (item instanceof ItemBow) {
                    hold = bowSetting.getValue()
                            && BOW_INTAVE.equals(bowModeSetting.getValue());
                }
            }
        }

        if (hold == intaveHolding) return;
        intaveHolding = hold;
        if (!hold) {
            intaveDispatch = false;
            flush();
        }
    }

    /** Ends the hold and sends what was queued, so a disable never leaves the body behind. */
    private void releaseIntaveHold() {
        if (!intaveHolding) return;
        intaveHolding = false;
        intaveDispatch = false;
        flush();
    }

    @Override
    public boolean holds(PacketHoldCoordinator.Direction direction) {
        return direction == PacketHoldCoordinator.Direction.OUTBOUND && intaveHolding;
    }

    @Override
    public boolean hold(PacketHoldCoordinator.Direction direction, Packet packet) {
        if (direction != PacketHoldCoordinator.Direction.OUTBOUND || !intaveHolding) return false;
        if (!(packet instanceof C03PacketPlayer)) return false;
        synchronized (intaveLock) {
            // The hold may have ended while this packet was on its way to the queue.
            if (!intaveHolding) return false;
            // Rise's dispatch(): exactly one movement packet after the release cycle passes.
            if (intaveDispatch) {
                intaveDispatch = false;
                return false;
            }
            intaveQueue.addLast(packet);
        }
        return true;
    }

    @Override
    public void flush() {
        List<Packet> packets;
        synchronized (intaveLock) {
            if (intaveQueue.isEmpty()) return;
            packets = new ArrayList<>(intaveQueue);
            intaveQueue.clear();
        }
        for (Packet packet : packets) {
            PacketHoldCoordinator.release(PacketHoldCoordinator.Direction.OUTBOUND, packet);
        }
    }

    @Override
    public void discard() {
        synchronized (intaveLock) {
            intaveQueue.clear();
        }
    }

    @Override
    public void reset() {
        intaveHolding = false;
        intaveDispatch = false;
        discard();
    }

    /** Holds C03 movement while Rise's Watchdog Prediction is faking its ping spike. */
    private final class WatchdogPredictionHolder implements PacketHoldCoordinator.Holder {

        @Override
        public boolean holds(PacketHoldCoordinator.Direction direction) {
            return direction == PacketHoldCoordinator.Direction.OUTBOUND
                    && watchdogPredictionHolding;
        }

        @Override
        public boolean hold(PacketHoldCoordinator.Direction direction, Packet packet) {
            if (direction != PacketHoldCoordinator.Direction.OUTBOUND
                    || !watchdogPredictionHolding
                    || !(packet instanceof C03PacketPlayer)) {
                return false;
            }
            synchronized (watchdogPredictionLock) {
                if (!watchdogPredictionHolding) return false;
                watchdogPredictionQueue.addLast(packet);
            }
            return true;
        }

        @Override
        public void flush() {
            flushWatchdogPrediction();
        }

        @Override
        public void discard() {
            clearWatchdogPrediction();
        }

        @Override
        public void reset() {
            watchdogPredictionHolding = false;
            clearWatchdogPrediction();
        }
    }

    private void stopWatchdogPredictionHold() {
        watchdogPredictionHolding = false;
        flushWatchdogPrediction();
    }

    private void flushWatchdogPrediction() {
        List<Packet> packets;
        synchronized (watchdogPredictionLock) {
            if (watchdogPredictionQueue.isEmpty()) return;
            packets = new ArrayList<>(watchdogPredictionQueue);
            watchdogPredictionQueue.clear();
        }
        for (Packet packet : packets) {
            PacketHoldCoordinator.release(PacketHoldCoordinator.Direction.OUTBOUND, packet);
        }
    }

    private void clearWatchdogPrediction() {
        synchronized (watchdogPredictionLock) {
            watchdogPredictionQueue.clear();
        }
    }

    /**
     * Cancels the vanilla 0.2 item-use multiplier by pre-scaling the sampled input, and raises
     * sneak input to the configured minimum multiplier. All values are applied only while the
     * matching 0.43.0 tree is enabled.
     */
    private static final class NoSlowdownInput extends MovementInput {

        private final MovementInput delegate;
        private final NoSlowdown module;

        private NoSlowdownInput(MovementInput delegate, NoSlowdown module) {
            this.delegate = delegate;
            this.module = module;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;

            EntityPlayerSP player = Minecraft.getMinecraft().thePlayer;
            if (player == null || !module.isEnabled()) return;

            float forward = 1.0F;
            float strafe = 1.0F;
            boolean boostItem = false;

            if (module.isUsingSword(player) && module.blockingSetting.getValue()) {
                // Only Slow On Server Side leaves vanilla's client-side slowdown in place.
                if (!module.onlySlowOnServerSideSetting.getValue()) {
                    forward = (float) module.blockingForwardSetting.getValue();
                    strafe = (float) module.blockingSidewaysSetting.getValue();
                    boostItem = true;
                }
            } else if (module.isConsuming(player) && module.consumeSetting.getValue()) {
                boolean watchdog = WATCHDOG.equals(module.consumeModeSetting.getValue());
                boolean prediction = WATCHDOG_PREDICTION.equals(module.consumeModeSetting.getValue());
                if ((!watchdog || module.watchdogSlowdownAllowed(player))
                        && (!prediction || module.watchdogPredictionTicks > module.watchdogPingSpoof())) {
                    forward = (float) module.consumeForwardSetting.getValue();
                    strafe = (float) module.consumeSidewaysSetting.getValue();
                    boostItem = true;
                }
                if (CONSUME_JUMP.equals(module.consumeModeSetting.getValue()) && module.isMoving(player)) {
                    jump = true;
                }
            } else if (module.isDrawingBow(player) && module.bowSetting.getValue()) {
                boolean watchdog = WATCHDOG.equals(module.bowModeSetting.getValue());
                boolean prediction = WATCHDOG_PREDICTION.equals(module.bowModeSetting.getValue());
                if ((!watchdog || module.watchdogSlowdownAllowed(player))
                        && (!prediction || module.watchdogPredictionTicks > module.watchdogPingSpoof())) {
                    forward = (float) module.bowForwardSetting.getValue();
                    strafe = (float) module.bowSidewaysSetting.getValue();
                    boostItem = true;
                }
            }

            // The item-use multiplier is applied after this method by EntityPlayerSP. Do not
            // touch the input when no tree handles the item, or the 5x pre-scale would turn
            // every normal walk into a sprint.
            if (boostItem) {
                moveForward *= forward / VANILLA_ITEM_SLOWDOWN;
                moveStrafe *= strafe / VANILLA_ITEM_SLOWDOWN;
            }

            // Rise's Non-Blink Speed Bypass keeps sprinting until the ping spoof begins.
            if (module.shouldWatchdogSprint(player) && moveForward > 0.0F) {
                player.setSprinting(true);
            }

            if (module.sneakingSetting.getValue() && delegate.sneak) {
                float sneakBoost = (float) module.sneakMultiplierSetting.getValue() / VANILLA_SNEAK_SLOWDOWN;
                moveForward *= sneakBoost;
                moveStrafe *= sneakBoost;
            }
        }
    }
}
