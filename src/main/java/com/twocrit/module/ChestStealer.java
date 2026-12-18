package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ClickArbiter;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.RotationManager;
import com.twocrit.util.RotationUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAppleGold;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemBucket;
import net.minecraft.item.ItemBucketMilk;
import net.minecraft.item.ItemEgg;
import net.minecraft.item.ItemEnderPearl;
import net.minecraft.item.ItemExpBottle;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSnowball;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LiquidBounce 0.43.0 ChestStealer for 1.8.9.
 *
 * <p>One inventory click is sent per tick. SelectionMode decides which chest item is taken first,
 * MoveMode picks shift-clicking, a drag-and-drop sequence, or Blatant, which shift-clicks
 * every non-blacklisted slot at once. QuickSwaps puts a useful item into an empty hotbar slot, OnFull
 * throws the least useful inventory item when nothing else fits, and ThrowAwayDuplicates leaves
 * a chest stack behind when the player already carries a copy of it. ThrowOutIfBetterItem makes
 * room for a better chest item by dropping a worse matching piece of gear from the inventory.
 * The Aura group ports LB's automatic nearby-chest interaction; InventoryCleaner constraints
 * and SilentScreen are not part of this port because they depend on 1.21 container APIs.</p>
 */
public class ChestStealer extends Module {

    public static final String SELECT_VALUE = "Value";
    public static final String SELECT_DISTANCE = "Distance";
    public static final String SELECT_INDEX = "Index";
    public static final String SELECT_RANDOM = "Random";

    public static final String MOVE_QUICK = "Quick Move";
    public static final String MOVE_DRAG = "Drag and Drop";
    public static final String MOVE_BLATANT = "Blatant";

    public static final String FULL_THROW = "Throw";
    public static final String FULL_NONE = "None";

    private final BooleanSetting autoCloseSetting =
            new BooleanSetting("Auto Close", "AutoClose", true);
    private final SelectSetting blacklistSetting = new SelectSetting("Blacklist", new String[]{
            "Armor", "Healing", "Potions", "Food", "Swords", "Pickaxes", "Shovels", "Axes",
            "Fishing Rods", "Buckets", "Bows", "Arrows", "Projectiles", "Blocks"
    });
    private final ModeSetting selectionModeSetting = new ModeSetting("Selection Mode", "SelectionMode",
            new String[]{SELECT_VALUE, SELECT_DISTANCE, SELECT_INDEX, SELECT_RANDOM}, 0);
    private final ModeSetting startItemSetting = new ModeSetting("Start Item", "Distance.StartItem",
            new String[]{"Default", "Random", "MaxSlot", "MinSlot"}, 0);
    private final RangeSetting randomFactorSetting = new RangeSetting("Random Factor", "Distance.RandomFactor",
            1.0D, 1.0D, 0.25D, 2.0D, 0.05D);
    private final ModeSetting orderSetting = new ModeSetting("Order", "Index.Order",
            new String[]{"Ascending", "Descending"}, 0);
    private final ModeSetting moveModeSetting = new ModeSetting("Move Mode", "MoveMode",
            new String[]{MOVE_QUICK, MOVE_DRAG, MOVE_BLATANT}, 0);
    private final BooleanSetting quickSwapsSetting =
            new BooleanSetting("Quick Swaps", "QuickSwaps", true);
    private final ModeSetting onFullSetting = new ModeSetting("On Full", "OnFull",
            new String[]{FULL_THROW, FULL_NONE}, 0);
    /** When the chest has a better matching item, drop a worse inventory item first. */
    private final BooleanSetting throwOutIfBetterItemSetting =
            new BooleanSetting("Throw Out If Better Item", "ThrowOutIfBetterItem", false);
    /** With this on, a chest stack is left in the chest if it would add a second copy. */
    private final BooleanSetting duplicatesSetting =
            new BooleanSetting("Throw Away Duplicates", "ThrowAwayDuplicates", false);
    private final BooleanSetting chestTitleSetting =
            new BooleanSetting("Chest Title", "ChestTitle", true);
    private final BooleanSetting chestContainerSetting =
            new BooleanSetting("Chest Container", "CheckScreenHandlerType", true);
    private final BooleanSetting auraEnabledSetting =
            new BooleanSetting("Enabled", "Aura.Enabled", true);
    private final SliderSetting auraRangeSetting =
            new SliderSetting("Range", "Aura.Range", 3.0D, 1.0D, 6.0D, 0.5D);
    private final SliderSetting auraDelaySetting =
            new SliderSetting("Delay (ticks)", "Aura.Delay", 5.0D, 1.0D, 80.0D, 1.0D);
    /** Aura targets chests it cannot see, instead of requiring a clear ray to the block. */
    private final BooleanSetting auraThroughWallsSetting =
            new BooleanSetting("Through Walls", "Aura.ThroughWalls", false);

    private static final int AURA_SCREEN_TIMEOUT = 20;
    private static final int AURA_TARGET_TIMEOUT = 40;
    private static final int AURA_MAX_ATTEMPTS = 4;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Set<BlockPos> auraHandled = new HashSet<>();
    private AuraTarget auraTarget;
    private World auraWorld;
    private boolean auraAwaitingScreen;
    private int auraAttempts;
    private int auraClickTick;
    private int auraNextActionTick;
    private int auraTargetSinceTick;
    private int pendingUpgradeSlot = -1;
    private int pendingUpgradeWindowId = -1;
    /** Chest stacks the next pass can take, shown as the tag. */
    private int remainingItems;

    public ChestStealer() {
        super("ChestStealer", Category.PLAYER);
        settings.add(autoCloseSetting);
        settings.add(blacklistSetting);
        settings.add(selectionModeSetting);
        settings.add(startItemSetting);
        settings.add(randomFactorSetting);
        settings.add(orderSetting);
        settings.add(moveModeSetting);
        settings.add(quickSwapsSetting);
        settings.add(onFullSetting);
        settings.add(throwOutIfBetterItemSetting);
        settings.add(duplicatesSetting);
        settings.add(chestTitleSetting);
        settings.add(chestContainerSetting);
        auraEnabledSetting.setGroup("Aura");
        auraRangeSetting.setGroup("Aura");
        auraDelaySetting.setGroup("Aura");
        auraThroughWallsSetting.setGroup("Aura");
        settings.add(auraEnabledSetting);
        settings.add(auraRangeSetting);
        settings.add(auraDelaySetting);
        settings.add(auraThroughWallsSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == startItemSetting || setting == randomFactorSetting) {
            return SELECT_DISTANCE.equals(selectionModeSetting.getValue());
        }
        if (setting == orderSetting) return SELECT_INDEX.equals(selectionModeSetting.getValue());
        if (setting == auraRangeSetting || setting == auraDelaySetting
                || setting == auraThroughWallsSetting) {
            return auraEnabledSetting.getValue();
        }
        return super.isSettingVisible(setting);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null) {
            clearAuraTarget();
            return;
        }

        if (mc.theWorld != auraWorld) {
            auraWorld = mc.theWorld;
            auraHandled.clear();
            clearAuraTarget();
        }

        if (!(mc.currentScreen instanceof GuiChest)) {
            clearPendingUpgrade();
            if (mc.currentScreen == null) {
                tickAura(player);
            } else {
                clearAuraTarget();
            }
            return;
        }

        onAuraContainerOpened(player);
        remainingItems = 0;
        Container container = player.openContainer;
        if (container == null) return;

        if (chestContainerSetting.getValue() && !(container instanceof ContainerChest)) return;
        if (chestTitleSetting.getValue()) {
            if (!(container instanceof ContainerChest)) return;
            String title = ((ContainerChest) container).getLowerChestInventory().getName();
            if (title == null || !title.toLowerCase().contains("chest")) return;
        }

        int chestSize = chestSlots(container);
        if (chestSize <= 0) return;
        if (!throwOutIfBetterItemSetting.getValue()) clearPendingUpgrade();

        List<Integer> items = new ArrayList<>();
        // The upgrade scan looks at every wanted stack, including one the duplicate rule
        // would skip, so a better copy can still replace a worse carried piece.
        List<Integer> allItems = new ArrayList<>();
        boolean chestHasItems = false;
        boolean skipDuplicates = duplicatesSetting.getValue();
        Map<String, Integer> carried = skipDuplicates ? carriedRoom(container, chestSize) : null;
        for (int i = 0; i < chestSize; i++) {
            ItemStack stack = container.getSlot(i).getStack();
            if (stack == null) continue;
            chestHasItems = true;
            if (isBlacklisted(stack)) continue;
            allItems.add(i);
            // A carried stack with enough room merges the whole stack, so only a stack that
            // would add a second one counts as a duplicate.
            if (skipDuplicates && isDuplicate(carried, stack)) continue;
            items.add(i);
        }
        remainingItems = items.size();

        // A dropped worse item made room on the previous tick. Take the better chest item
        // before any other selection or quick swap can fill that slot again.
        if (throwOutIfBetterItemSetting.getValue()
                && takePendingUpgrade(container, chestSize)) {
            return;
        }
        // The toggle replaces gear even when there is spare space. One click per tick keeps
        // the existing pacing, and the pending target is taken on the next tick.
        if (throwOutIfBetterItemSetting.getValue()
                && throwWorseForBetter(container, chestSize, allItems)) {
            return;
        }

        if (items.isEmpty()) {
            clearPendingUpgrade();
            // Blacklisted stacks are deliberately left in the chest; only an actually empty
            // chest should trigger AutoClose.
            if (!chestHasItems && autoCloseSetting.getValue()
                    && player.inventory.getItemStack() == null) {
                player.closeScreen();
            }
            return;
        }

        // Blatant is the instant path: no ordering, no quick-swap detour and no one-per-tick
        // pacing, so the whole chest leaves before the server sees the next tick.
        if (MOVE_BLATANT.equals(moveModeSetting.getValue())) {
            blatantMove(container, chestSize, items);
            return;
        }

        if (quickSwapsSetting.getValue()) {
            for (int slot : items) {
                ItemStack stack = container.getSlot(slot).getStack();
                if (!isQuickSwapItem(stack)) continue;
                int hotbar = emptyHotbarSlot(container, chestSize);
                if (hotbar < 0) continue;
                mc.playerController.windowClick(container.windowId, slot, hotbar, 2, player);
                return;
            }
        }

        select(items, container, chestSize);
        int slot = items.get(0);
        ItemStack stack = container.getSlot(slot).getStack();
        if (stack == null) return;

        if (!hasSpaceFor(container, chestSize, stack)) {
            if (FULL_THROW.equals(onFullSetting.getValue()) && throwJunk(container, chestSize)) {
                return;
            }
            return;
        }

        if (MOVE_DRAG.equals(moveModeSetting.getValue())) {
            dragAndDrop(container, slot, chestSize, stack);
        } else {
            mc.playerController.windowClick(container.windowId, slot, 0, 1, player);
        }
    }

    /**
     * LB's Aura: find a nearby chest, request a silent aim, and open it once the server already
     * holds that aim. The existing inventory loop then takes over as soon as GuiChest opens.
     */
    private void tickAura(EntityPlayerSP player) {
        if (!auraEnabledSetting.getValue()) {
            clearAuraTarget();
            return;
        }
        if (player.isDead || player.isSpectator() || player.isUsingItem() || player.isRiding()) {
            return;
        }

        int tick = player.ticksExisted;
        if (auraAwaitingScreen) {
            if (tick - auraClickTick <= AURA_SCREEN_TIMEOUT) return;
            auraAwaitingScreen = false;
            if (auraAttempts >= AURA_MAX_ATTEMPTS) {
                if (auraTarget != null) markAuraHandled(auraTarget.pos);
                clearAuraTarget();
                auraNextActionTick = tick + auraDelayTicks();
                return;
            }
            auraTargetSinceTick = tick;
        }

        if (auraTarget == null) {
            if (tick < auraNextActionTick) return;
            auraTarget = findAuraTarget(player);
            if (auraTarget == null) {
                auraNextActionTick = tick + auraDelayTicks();
                return;
            }
            auraAttempts = 0;
            auraTargetSinceTick = tick;
        }

        if (!isAuraTargetValid(player, auraTarget)) {
            clearAuraTarget();
            return;
        }

        requestAuraAim(player, auraTarget);
        // The click must follow the movement packet that carried the aim. The manager's server
        // rotation is the last one the server has, so one tick of settling is intentional.
        AuraTarget serverTarget = serverAimTarget(player, auraTarget);
        if (serverTarget == null) {
            if (!auraAwaitingScreen && tick - auraTargetSinceTick > AURA_TARGET_TIMEOUT) {
                clearAuraTarget();
                auraNextActionTick = tick + auraDelayTicks();
            }
            return;
        }
        if (tick < auraNextActionTick) return;
        if (!ClickArbiter.tryUse("ChestAura", ClickArbiter.PRIORITY_ITEM_USE, tick)) return;

        clickAuraTarget(player, serverTarget, tick);
    }

    private void onAuraContainerOpened(EntityPlayerSP player) {
        if (!auraAwaitingScreen || auraTarget == null) return;
        markAuraHandled(auraTarget.pos);
        clearAuraTarget();
        auraNextActionTick = player.ticksExisted + auraDelayTicks();
    }

    private AuraTarget findAuraTarget(EntityPlayerSP player) {
        double range = auraRangeSetting.getValue();
        int radius = Math.max(1, (int) Math.ceil(range));
        int baseX = MathHelper.floor_double(player.posX);
        int baseY = MathHelper.floor_double(player.posY + player.getEyeHeight());
        int baseZ = MathHelper.floor_double(player.posZ);
        Vec3 eyes = player.getPositionEyes(1.0F);
        AuraTarget best = null;
        double bestDistance = range * range;

        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    BlockPos pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
                    if (auraHandled.contains(pos)) continue;
                    Block block = mc.theWorld.getBlockState(pos).getBlock();
                    if (!isChestBlock(block)) continue;

                    Vec3 centre = new Vec3(pos.getX() + 0.5D, pos.getY() + 0.5D,
                            pos.getZ() + 0.5D);
                    double distance = eyes.distanceTo(centre);
                    if (distance > range || distance >= bestDistance) continue;

                    if (auraThroughWallsSetting.getValue()) {
                        // No line of sight required: the face nearest the player is aimed at and
                        // the click decides whether the server accepts it.
                        bestDistance = distance;
                        best = unoccludedTarget(pos, centre, eyes);
                        continue;
                    }

                    MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(
                            eyes, centre, false, true, false);
                    if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                            || hit.getBlockPos() == null || !pos.equals(hit.getBlockPos())
                            || hit.sideHit == null) {
                        continue;
                    }

                    bestDistance = distance;
                    best = new AuraTarget(pos, hit.sideHit, hit.hitVec);
                }
            }
        }
        return best;
    }

    /** The face of the block closest to the eyes, for a chest that is not ray-visible. */
    private static AuraTarget unoccludedTarget(BlockPos pos, Vec3 centre, Vec3 eyes) {
        double dx = eyes.xCoord - centre.xCoord;
        double dy = eyes.yCoord - centre.yCoord;
        double dz = eyes.zCoord - centre.zCoord;
        EnumFacing side;
        Vec3 hit;
        if (Math.abs(dx) >= Math.abs(dy) && Math.abs(dx) >= Math.abs(dz)) {
            side = dx >= 0.0D ? EnumFacing.EAST : EnumFacing.WEST;
            hit = new Vec3(dx >= 0.0D ? pos.getX() + 1.0D : pos.getX(),
                    centre.yCoord, centre.zCoord);
        } else if (Math.abs(dy) >= Math.abs(dz)) {
            side = dy >= 0.0D ? EnumFacing.UP : EnumFacing.DOWN;
            hit = new Vec3(centre.xCoord,
                    dy >= 0.0D ? pos.getY() + 1.0D : pos.getY(), centre.zCoord);
        } else {
            side = dz >= 0.0D ? EnumFacing.SOUTH : EnumFacing.NORTH;
            hit = new Vec3(centre.xCoord, centre.yCoord,
                    dz >= 0.0D ? pos.getZ() + 1.0D : pos.getZ());
        }
        return new AuraTarget(pos, side, hit);
    }

    private void requestAuraAim(EntityPlayerSP player, AuraTarget target) {
        float[] rotations = RotationUtil.getRotations(target.hitVec, player.getPositionEyes(1.0F));
        RotationManager.request("ChestAura", CombatArbiter.PRIORITY_MOVEMENT,
                rotations[0], rotations[1], false);
    }

    /**
     * Ray-casts from the rotation the server already holds. The returned target uses the face
     * the server ray actually hit, which may differ from the camera's face by a few pixels.
     */
    private AuraTarget serverAimTarget(EntityPlayerSP player, AuraTarget target) {
        if (auraThroughWallsSetting.getValue()) {
            // The aim is deliberately sent through geometry, so there is no server ray to match.
            return target;
        }
        float yaw = RotationManager.hasServerRotation()
                ? RotationManager.serverYaw() : player.rotationYaw;
        float pitch = RotationManager.hasServerRotation()
                ? RotationManager.serverPitch() : player.rotationPitch;
        Vec3 eyes = player.getPositionEyes(1.0F);
        Vec3 look = lookVector(yaw, pitch);
        double reach = Math.min(auraRangeSetting.getValue(),
                mc.playerController.getBlockReachDistance());
        Vec3 end = eyes.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes, end, false, true, false);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                || hit.getBlockPos() == null || !target.pos.equals(hit.getBlockPos())
                || hit.sideHit == null || hit.hitVec == null) {
            return null;
        }
        return new AuraTarget(target.pos, hit.sideHit, hit.hitVec);
    }

    private void clickAuraTarget(EntityPlayerSP player, AuraTarget target, int tick) {
        mc.objectMouseOver = new MovingObjectPosition(target.hitVec, target.sideHit, target.pos);
        boolean clicked = mc.playerController.onPlayerRightClick(player, mc.theWorld,
                player.getHeldItem(), target.pos, target.sideHit, target.hitVec);
        if (clicked) player.swingItem();

        auraAttempts++;
        auraClickTick = tick;
        auraTargetSinceTick = tick;
        auraAwaitingScreen = clicked;
        auraNextActionTick = tick + auraDelayTicks();
        if (!clicked && auraAttempts >= AURA_MAX_ATTEMPTS) {
            markAuraHandled(target.pos);
            clearAuraTarget();
        }
    }

    private boolean isAuraTargetValid(EntityPlayerSP player, AuraTarget target) {
        if (auraHandled.contains(target.pos)) return false;
        if (!isChestBlock(mc.theWorld.getBlockState(target.pos).getBlock())) return false;
        Vec3 centre = new Vec3(target.pos.getX() + 0.5D, target.pos.getY() + 0.5D,
                target.pos.getZ() + 0.5D);
        return player.getPositionEyes(1.0F).distanceTo(centre) <= auraRangeSetting.getValue();
    }

    private static boolean isChestBlock(Block block) {
        return block == Blocks.chest || block == Blocks.trapped_chest
                || block == Blocks.ender_chest;
    }

    /** Once a chest has been opened, do not immediately open either half again. */
    private void markAuraHandled(BlockPos pos) {
        auraHandled.add(pos);
        Block block = mc.theWorld.getBlockState(pos).getBlock();
        if (!(block instanceof BlockChest)) return;
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            BlockPos neighbour = pos.offset(facing);
            if (mc.theWorld.getBlockState(neighbour).getBlock() == block) {
                auraHandled.add(neighbour);
            }
        }
    }

    private int auraDelayTicks() {
        return Math.max(1, Math.min(80, (int) Math.round(auraDelaySetting.getValue())));
    }

    private void clearAuraTarget() {
        auraTarget = null;
        auraAwaitingScreen = false;
        auraAttempts = 0;
    }

    private static Vec3 lookVector(float yaw, float pitch) {
        float f = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI);
        float f1 = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float f2 = -MathHelper.cos(-pitch * 0.017453292F);
        float f3 = MathHelper.sin(-pitch * 0.017453292F);
        return new Vec3(f1 * f2, f3, f * f2);
    }

    private static final class AuraTarget {

        final BlockPos pos;
        final EnumFacing sideHit;
        final Vec3 hitVec;

        AuraTarget(BlockPos pos, EnumFacing sideHit, Vec3 hitVec) {
            this.pos = pos;
            this.sideHit = sideHit;
            this.hitVec = hitVec;
        }
    }

    private int chestSlots(Container container) {
        // ContainerChest always appends the player's 27 main slots and 9 hotbar slots.
        return Math.max(0, container.inventorySlots.size() - 36);
    }

    private void select(List<Integer> items, Container container, int chestSize) {
        String mode = selectionModeSetting.getValue();
        if (SELECT_VALUE.equals(mode)) {
            items.sort((a, b) -> Integer.compare(
                    valueOf(container.getSlot(b).getStack()),
                    valueOf(container.getSlot(a).getStack())));
        } else if (SELECT_INDEX.equals(mode)) {
            boolean descending = "Descending".equals(orderSetting.getValue());
            items.sort(descending ? Collections.reverseOrder() : Integer::compareTo);
        } else if (SELECT_RANDOM.equals(mode)) {
            Collections.shuffle(items);
        } else if (SELECT_DISTANCE.equals(mode)) {
            // LB's Distance mode is a nearest-neighbour chain, not a sort around one point.
            int start = startIndex(items);
            if (start != 0) Collections.swap(items, 0, start);
            for (int i = 0; i < items.size() - 1; i++) {
                int current = items.get(i);
                int best = i + 1;
                double bestDistance = Double.POSITIVE_INFINITY;
                for (int j = i + 1; j < items.size(); j++) {
                    double distance = slotDistance(current, items.get(j)) * factor();
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = j;
                    }
                }
                Collections.swap(items, i + 1, best);
            }
        }
    }

    private int startIndex(List<Integer> items) {
        String start = startItemSetting.getValue();
        if ("Random".equals(start)) return ThreadLocalRandom.current().nextInt(items.size());
        if ("MaxSlot".equals(start) || "MinSlot".equals(start)) {
            int bestIndex = 0;
            for (int i = 1; i < items.size(); i++) {
                boolean better = "MaxSlot".equals(start)
                        ? items.get(i) > items.get(bestIndex)
                        : items.get(i) < items.get(bestIndex);
                if (better) bestIndex = i;
            }
            return bestIndex;
        }
        return 0;
    }

    private double factor() {
        double low = randomFactorSetting.getLow();
        double high = randomFactorSetting.getHigh();
        return low >= high ? low : ThreadLocalRandom.current().nextDouble(low, high);
    }

    /** Slot numbers are laid out nine per row. */
    private static double slotDistance(int from, int to) {
        int dx = from % 9 - to % 9;
        int dy = from / 9 - to / 9;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private int emptyHotbarSlot(Container container, int chestSize) {
        for (int hotbar = 0; hotbar < 9; hotbar++) {
            int slot = chestSize + 27 + hotbar;
            if (!container.getSlot(slot).getHasStack()) return hotbar;
        }
        return -1;
    }

    private boolean hasSpaceFor(Container container, int chestSize, ItemStack stack) {
        for (int i = chestSize; i < container.inventorySlots.size(); i++) {
            ItemStack existing = container.getSlot(i).getStack();
            if (existing == null) return true;
            if (canMerge(stack, existing)) return true;
        }
        return false;
    }

    /**
     * Free room for each carried item, keyed by {@link #duplicateKey}. Equipped armor is not
     * part of the chest container, so it is added by hand.
     */
    private Map<String, Integer> carriedRoom(Container container, int chestSize) {
        Map<String, Integer> room = new HashMap<>();
        for (int i = chestSize; i < container.inventorySlots.size(); i++) {
            addRoom(room, container.getSlot(i).getStack());
        }
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            for (ItemStack stack : player.inventory.armorInventory) addRoom(room, stack);
        }
        return room;
    }

    private static void addRoom(Map<String, Integer> room, ItemStack stack) {
        if (stack == null) return;
        String key = duplicateKey(stack);
        int free = Math.max(0, stack.getMaxStackSize() - stack.stackSize);
        Integer existing = room.get(key);
        room.put(key, (existing == null ? 0 : existing) + free);
    }

    /**
     * Throw Away Duplicates: true when taking this stack would add a second stack of an item
     * the player carries. Carried stacks with enough free room merge the whole stack, so that
     * is not a duplicate.
     */
    private static boolean isDuplicate(Map<String, Integer> carried, ItemStack stack) {
        Integer room = carried.get(duplicateKey(stack));
        return room != null && stack.stackSize > room;
    }

    /**
     * Item identity for the duplicate check. Durability stays out of the key, so a fresh sword
     * still counts as a copy of a used one; NBT still separates different enchantments.
     */
    private static String duplicateKey(ItemStack stack) {
        String variant = stack.isItemStackDamageable()
                ? "" : Integer.toString(stack.getMetadata());
        return Item.getIdFromItem(stack.getItem()) + ":" + variant + ":"
                + (stack.getTagCompound() == null ? "" : stack.getTagCompound().toString());
    }

    /**
     * Drops a worse matching piece of gear when the chest holds a better copy. The chest slot
     * is remembered so the next tick spends its one click on the upgrade before another item
     * can change the comparison.
     *
     * @return true when an item was dropped and the caller should wait for the next tick
     */
    private boolean throwWorseForBetter(Container container, int chestSize, List<Integer> items) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || player.inventory.getItemStack() != null) return false;

        int bestChestSlot = -1;
        int bestInventorySlot = -1;
        double bestGain = 0.0D;
        for (int chestSlot : items) {
            ItemStack candidate = container.getSlot(chestSlot).getStack();
            int group = gearGroup(candidate);
            if (group < 0) continue;

            double candidateScore = gearScore(candidate);
            for (int i = chestSize; i < container.inventorySlots.size(); i++) {
                ItemStack current = container.getSlot(i).getStack();
                if (gearGroup(current) != group) continue;

                double gain = candidateScore - gearScore(current);
                if (gain > bestGain) {
                    bestGain = gain;
                    bestChestSlot = chestSlot;
                    bestInventorySlot = i;
                }
            }
        }

        if (bestChestSlot < 0) return false;
        mc.playerController.windowClick(container.windowId, bestInventorySlot, 1, 4, player);
        pendingUpgradeSlot = bestChestSlot;
        pendingUpgradeWindowId = container.windowId;
        return true;
    }

    /** Takes the upgrade that a previous tick made room for. */
    private boolean takePendingUpgrade(Container container, int chestSize) {
        if (pendingUpgradeSlot < 0) return false;
        if (pendingUpgradeWindowId != container.windowId || pendingUpgradeSlot >= chestSize) {
            clearPendingUpgrade();
            return false;
        }

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            clearPendingUpgrade();
            return false;
        }
        // Keep the target queued until the cursor is empty; a window click with a held stack
        // would act on that stack instead of moving the chest item.
        if (player.inventory.getItemStack() != null) return true;

        ItemStack stack = container.getSlot(pendingUpgradeSlot).getStack();
        if (stack == null || isBlacklisted(stack)
                || !hasSpaceFor(container, chestSize, stack)
                || hasEqualOrBetterGear(container, chestSize, stack)) {
            clearPendingUpgrade();
            return false;
        }

        int slot = pendingUpgradeSlot;
        clearPendingUpgrade();
        if (MOVE_DRAG.equals(moveModeSetting.getValue())) {
            dragAndDrop(container, slot, chestSize, stack);
        } else {
            mc.playerController.windowClick(container.windowId, slot, 0, 1, mc.thePlayer);
        }
        return true;
    }

    private void clearPendingUpgrade() {
        pendingUpgradeSlot = -1;
        pendingUpgradeWindowId = -1;
    }

    /**
     * A matching gear group. Armor only compares against the same armor slot; weapons and
     * tools only compare against the same kind, so the toggle never replaces a shovel with a
     * sword or a helmet with boots.
     */
    private static int gearGroup(ItemStack stack) {
        if (stack == null) return -1;
        Item item = stack.getItem();
        if (item instanceof ItemArmor) return ((ItemArmor) item).armorType;
        if (item instanceof ItemSword) return 10;
        if (item instanceof ItemAxe) return 11;
        if (item instanceof ItemPickaxe) return 12;
        if (item instanceof ItemSpade) return 13;
        return item instanceof ItemBow ? 14 : -1;
    }

    /**
     * Compares gear inside one group: material first, then the enchantments that matter for
     * that group, with remaining durability only as a tiebreaker.
     */
    private static double gearScore(ItemStack stack) {
        Item item = stack.getItem();
        double score = 0.0D;

        if (item instanceof ItemArmor) {
            score += ((ItemArmor) item).damageReduceAmount * 10.0D;
            score += enchantLevel(Enchantment.protection, stack) * 3.0D;
            score += enchantLevel(Enchantment.blastProtection, stack) * 0.75D;
            score += enchantLevel(Enchantment.fireProtection, stack) * 0.75D;
            score += enchantLevel(Enchantment.projectileProtection, stack) * 0.75D;
            score += enchantLevel(Enchantment.thorns, stack) * 0.2D;
            score += enchantLevel(Enchantment.featherFalling, stack) * 0.2D;
        } else if (item instanceof ItemSword || item instanceof ItemAxe) {
            score += weaponDamage(stack);
            score += enchantLevel(Enchantment.fireAspect, stack) * 0.4D;
            score += enchantLevel(Enchantment.knockback, stack) * 0.2D;
        } else if (item instanceof ItemPickaxe) {
            score += stack.getStrVsBlock(Blocks.stone)
                    + enchantLevel(Enchantment.efficiency, stack)
                    + stack.getMaxDamage() / 100.0D;
        } else if (item instanceof ItemSpade) {
            score += stack.getStrVsBlock(Blocks.dirt)
                    + enchantLevel(Enchantment.efficiency, stack)
                    + stack.getMaxDamage() / 100.0D;
        } else if (item instanceof ItemBow) {
            score += enchantLevel(Enchantment.power, stack) * 2.0D;
            score += enchantLevel(Enchantment.punch, stack);
            score += enchantLevel(Enchantment.flame, stack);
            score += enchantLevel(Enchantment.infinity, stack);
        }

        score += enchantLevel(Enchantment.unbreaking, stack) * 0.05D;
        score += durabilityFraction(stack) * 0.01D;
        return score;
    }

    /** Attack damage including the sword family enchantments, without durability. */
    private static double weaponDamage(ItemStack stack) {
        double damage = 1.0D;
        for (Map.Entry<String, AttributeModifier> entry
                : stack.getAttributeModifiers().entries()) {
            if (SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName()
                    .equals(entry.getKey())) {
                damage += entry.getValue().getAmount();
            }
        }

        Item item = stack.getItem();
        if (item instanceof ItemSword || item instanceof ItemAxe) {
            damage += enchantLevel(Enchantment.sharpness, stack) * 1.25D;
        }
        if (item instanceof ItemSword) {
            damage += enchantLevel(Enchantment.smite, stack) * 0.5D;
            damage += enchantLevel(Enchantment.baneOfArthropods, stack) * 0.5D;
        }
        return damage;
    }

    private static int enchantLevel(Enchantment enchantment, ItemStack stack) {
        return EnchantmentHelper.getEnchantmentLevel(enchantment.effectId, stack);
    }

    /** True when the inventory already has a matching piece that is at least as good. */
    private static boolean hasEqualOrBetterGear(Container container, int chestSize,
            ItemStack candidate) {
        int group = gearGroup(candidate);
        if (group < 0) return false;
        double candidateScore = gearScore(candidate);
        for (int i = chestSize; i < container.inventorySlots.size(); i++) {
            ItemStack current = container.getSlot(i).getStack();
            if (gearGroup(current) == group && gearScore(current) >= candidateScore) return true;
        }
        return false;
    }

    /** Remaining durability from 0 to 1, used only to break an otherwise equal score. */
    private static double durabilityFraction(ItemStack stack) {
        int max = stack.getMaxDamage();
        if (max <= 0) return 1.0D;
        return Math.max(0, max - stack.getItemDamage()) / (double) max;
    }

    private boolean throwJunk(Container container, int chestSize) {
        int worstSlot = -1;
        int worstValue = Integer.MAX_VALUE;
        for (int i = chestSize; i < container.inventorySlots.size(); i++) {
            ItemStack stack = container.getSlot(i).getStack();
            if (stack == null) continue;
            int value = valueOf(stack);
            if (value < worstValue) {
                worstValue = value;
                worstSlot = i;
            }
        }
        if (worstSlot < 0) return false;
        mc.playerController.windowClick(container.windowId, worstSlot, 1, 4, mc.thePlayer);
        return true;
    }

    /**
     * Blatant: shift-click every non-blacklisted stack in the same tick. It deliberately skips
     * Quick Swaps and the selection order, since both exist to pace a human-looking single
     * click per tick and that pacing is the only reason the other modes are not instant.
     */
    private void blatantMove(Container container, int chestSize, List<Integer> items) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        boolean moved = false;
        boolean skipDuplicates = duplicatesSetting.getValue();
        Map<String, Integer> carried = skipDuplicates ? carriedRoom(container, chestSize) : null;
        for (int slot : items) {
            ItemStack stack = container.getSlot(slot).getStack();
            if (stack == null || isBlacklisted(stack)) continue;
            // The list was built before this tick's clicks, so check the carried stacks
            // again before each one: the first copy may already sit in the inventory.
            if (skipDuplicates && isDuplicate(carried, stack)) continue;
            if (!hasSpaceFor(container, chestSize, stack)) continue;
            mc.playerController.windowClick(container.windowId, slot, 0, 1, player);
            moved = true;
            if (skipDuplicates) carried = carriedRoom(container, chestSize);
        }
        if (!moved && FULL_THROW.equals(onFullSetting.getValue())) {
            throwJunk(container, chestSize);
        }
    }

    private void dragAndDrop(Container container, int chestSlot, int chestSize, ItemStack stack) {
        mc.playerController.windowClick(container.windowId, chestSlot, 0, 0, mc.thePlayer);

        int target = -1;
        for (int i = chestSize; i < container.inventorySlots.size(); i++) {
            Slot slot = container.getSlot(i);
            if (!slot.getHasStack()) {
                target = i;
                break;
            }
            if (canMerge(stack, slot.getStack())) {
                target = i;
                break;
            }
        }

        if (target >= 0) {
            mc.playerController.windowClick(container.windowId, target, 0, 0, mc.thePlayer);
        }
        if (mc.thePlayer.inventory.getItemStack() != null) {
            mc.playerController.windowClick(container.windowId, chestSlot, 0, 0, mc.thePlayer);
        }
    }

    private static boolean canMerge(ItemStack from, ItemStack into) {
        return into != null && into.isItemEqual(from)
                && ItemStack.areItemStackTagsEqual(from, into)
                && into.stackSize < into.getMaxStackSize();
    }

    private static boolean isQuickSwapItem(ItemStack stack) {
        if (stack == null) return false;
        Item item = stack.getItem();
        return item instanceof ItemSword || item instanceof ItemPickaxe
                || item instanceof ItemAxe || item instanceof ItemSpade
                || item instanceof ItemArmor || item instanceof ItemPotion;
    }

    /** Categories the user wants to leave in the chest. */
    private boolean isBlacklisted(ItemStack stack) {
        if (stack == null) return false;
        Item item = stack.getItem();

        // Healing items are governed only by their own option. Otherwise Food would also
        // catch golden apples and Potions every healing potion, so unchecking Healing would
        // still leave them in the chest.
        if (isHealing(stack)) return blacklistSetting.isSelected("Healing");

        if (blacklistSetting.isSelected("Armor") && item instanceof ItemArmor) return true;
        if (blacklistSetting.isSelected("Potions") && item instanceof ItemPotion) return true;
        if (blacklistSetting.isSelected("Food") && item instanceof ItemFood) return true;
        if (blacklistSetting.isSelected("Swords") && item instanceof ItemSword) return true;
        if (blacklistSetting.isSelected("Pickaxes") && item instanceof ItemPickaxe) return true;
        if (blacklistSetting.isSelected("Shovels") && item instanceof ItemSpade) return true;
        if (blacklistSetting.isSelected("Axes") && item instanceof ItemAxe) return true;
        if (blacklistSetting.isSelected("Fishing Rods") && item instanceof ItemFishingRod) return true;
        if (blacklistSetting.isSelected("Buckets") && isBucket(item)) return true;
        if (blacklistSetting.isSelected("Bows") && item instanceof ItemBow) return true;
        if (blacklistSetting.isSelected("Arrows") && isArrow(item)) return true;
        if (blacklistSetting.isSelected("Projectiles") && isProjectile(item)) return true;
        return blacklistSetting.isSelected("Blocks") && item instanceof ItemBlock;
    }

    /** Empty, water, lava and milk buckets. */
    private static boolean isBucket(Item item) {
        return item instanceof ItemBucket || item instanceof ItemBucketMilk;
    }

    /** 1.8.9 has no ItemArrow class; the arrow item is registered directly. */
    private static boolean isArrow(Item item) {
        return item == Items.arrow;
    }

    /** Anything thrown or fired: arrows, snowballs, eggs, ender pearls and XP bottles. */
    private static boolean isProjectile(Item item) {
        return isArrow(item) || item instanceof ItemSnowball || item instanceof ItemEgg
                || item instanceof ItemEnderPearl || item instanceof ItemExpBottle;
    }

    /** Golden apples and potions that restore health or apply Regeneration. */
    private static boolean isHealing(ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof ItemAppleGold) return true;
        if (!(item instanceof ItemPotion)) return false;

        List<PotionEffect> effects = ((ItemPotion) item).getEffects(stack);
        if (effects == null) return false;
        for (PotionEffect effect : effects) {
            int id = effect.getPotionID();
            if (id == Potion.heal.id || id == Potion.regeneration.id) return true;
        }
        return false;
    }

    /** A compact version of LB's category priority used to order chest items by value. */
    private static int valueOf(ItemStack stack) {
        if (stack == null) return 0;
        Item item = stack.getItem();
        if (item instanceof ItemSword) return 100;
        if (item instanceof ItemArmor) return 90;
        if (item instanceof ItemPickaxe) return 80;
        if (item instanceof ItemAxe) return 70;
        if (item instanceof ItemPotion) return 60;
        if (item instanceof ItemFood) return 50;
        if (item instanceof ItemBow) return 40;
        if (item instanceof ItemBlock) return 30;
        return 10;
    }

    @Override
    public String getTag() {
        if (!isEnabled() || !(mc.currentScreen instanceof GuiChest) || mc.thePlayer == null) {
            return null;
        }
        return remainingItems <= 0 ? null : Integer.toString(remainingItems);
    }

    @Override
    public void onEnable() {
        auraWorld = mc.theWorld;
        auraHandled.clear();
        auraNextActionTick = 0;
        remainingItems = 0;
        clearAuraTarget();
        clearPendingUpgrade();
    }

    @Override
    public void onDisable() {
        auraHandled.clear();
        remainingItems = 0;
        clearAuraTarget();
        clearPendingUpgrade();
    }
}
