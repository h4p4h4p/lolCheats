package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.SliderSetting;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.network.play.client.C16PacketClientStatus;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Augustus's {@code InventoryCleaner}, ported onto this client as InvManager.
 *
 * <p>The shape is Augustus's: three open modes (the real inventory, a server-side spoofed
 * inventory, or clicking the player container while no screen is open), a randomized delay
 * between window clicks, one action per delay, a sort pass that puts the best sword, bow, rod,
 * block, food and gapple in fixed hotbar slots, and a drop pass that throws away everything the
 * keep lists did not claim. Best-in-class selection follows the original too: swords and axes by
 * damage, pickaxes and shovels by block-breaking speed, bows and rods by remaining durability,
 * blocks and food by stack size.</p>
 *
 * <p>Two deliberate differences: armor and the crafting grid are skipped instead of being
 * evaluated as droppable, and Augustus's inverted item-id whitelist (its "itemsToDrop" returns
 * true for the items it keeps, and the sand/gravel toggles return inverted results) is replaced
 * with a plain keep set, so the defaults cannot throw away building blocks. Auto Tool, which
 * Augustus keeps as its own module, stays here as a toggle.</p>
 */
public class InvManager extends Module {

    public static final String MODE_OPEN = "Open Inv";
    public static final String MODE_SPOOF = "Spoof Inv";
    public static final String MODE_BASIC = "Basic";

    private static final int SWORD_SLOT = 0;
    private static final int BOW_SLOT = 1;
    private static final int ROD_SLOT = 2;
    private static final int BLOCK_SLOT = 4;
    private static final int FOOD_SLOT = 7;
    private static final int GAPPLE_SLOT = 8;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_OPEN, MODE_SPOOF, MODE_BASIC}, 0);
    private final SliderSetting delaySetting = new SliderSetting("Delay", 100, 0, 1000, 10);
    private final SliderSetting startDelaySetting =
            new SliderSetting("Start Delay", 100, 0, 1000, 10);
    private final BooleanSetting sortSetting = new BooleanSetting("Sort", true);
    private final BooleanSetting noMoveSetting = new BooleanSetting("No Move", false);
    private final BooleanSetting dropSetting = new BooleanSetting("Drop Unwanted", true);
    private final BooleanSetting autoToolSetting = new BooleanSetting("Auto Tool", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    private long lastAction;
    private long enabledAt;
    private boolean spoofOpen;

    private int restoreSlot = -1;
    private int lastMineTick;

    public InvManager() {
        super("InvManager", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(delaySetting);
        settings.add(startDelaySetting);
        settings.add(sortSetting);
        settings.add(noMoveSetting);
        settings.add(dropSetting);
        settings.add(autoToolSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) {
            restoreTool();
            return;
        }

        int tick = mc.thePlayer.ticksExisted;
        if (autoToolSetting.getValue()) tickAutoTool(tick);
        else restoreTool();

        cleanInventory();
    }

    // ---- Augustus's InventoryCleaner ---------------------------------------

    private void cleanInventory() {
        long now = System.currentTimeMillis();
        long delay = (long) delaySetting.getValue() + random(0L, 60L);
        long startDelay = (long) startDelaySetting.getValue() + random(-35L, 35L);
        boolean open = mc.currentScreen instanceof GuiInventory;
        boolean allowedScreen = open || (!MODE_OPEN.equals(modeSetting.getValue())
                && (mc.currentScreen == null || open));
        boolean invCleaner = allowedScreen
                && (!noMoveSetting.getValue() || !isMoving());

        if (!invCleaner) {
            closeSpoof();
            enabledAt = now;
            return;
        }
        if (now - enabledAt < startDelay) return;
        if (now - lastAction < delay) {
            closeSpoof();
            return;
        }

        List<ItemStack> swords = new ArrayList<>();
        List<ItemStack> axes = new ArrayList<>();
        List<ItemStack> pickAxes = new ArrayList<>();
        List<ItemStack> shovels = new ArrayList<>();
        List<ItemStack> swordsInUse = new ArrayList<>();
        List<ItemStack> blocks = new ArrayList<>();
        List<ItemStack> bows = new ArrayList<>();
        List<ItemStack> rods = new ArrayList<>();
        List<ItemStack> foods = new ArrayList<>();
        List<ItemStack> gapples = new ArrayList<>();
        Set<Integer> keep = new HashSet<>();

        Container container = mc.thePlayer.inventoryContainer;
        for (int i = 9; i < container.inventorySlots.size(); i++) {
            Slot slot = container.getSlot(i);
            if (!slot.getHasStack()) continue;
            ItemStack stack = slot.getStack();
            Item item = stack.getItem();
            int hotbar = i - 36;
            boolean inHotbar = hotbar >= 0 && hotbar < 9;

            if (item instanceof ItemSword) {
                swords.add(stack);
                if (i == SWORD_SLOT + 36) swordsInUse.add(stack);
                keep.add(i);
            } else if (item instanceof ItemAxe) {
                axes.add(stack);
                if (i == SWORD_SLOT + 36) swordsInUse.add(stack);
                keep.add(i);
            } else if (item instanceof ItemPickaxe) {
                pickAxes.add(stack);
                keep.add(i);
            } else if (item instanceof ItemSpade) {
                shovels.add(stack);
                keep.add(i);
            } else if (item instanceof ItemBlock) {
                blocks.add(stack);
                keep.add(i);
            } else if (item instanceof ItemBow) {
                bows.add(stack);
                keep.add(i);
            } else if (item instanceof ItemFishingRod) {
                rods.add(stack);
                keep.add(i);
            } else if (item instanceof ItemPotion) {
                if (positivePotion(stack)) keep.add(i);
            } else if (item instanceof ItemFood) {
                if (isGoldenApple(stack)) {
                    gapples.add(stack);
                } else {
                    foods.add(stack);
                }
                keep.add(i);
            } else if (item instanceof ItemTool) {
                keep.add(i);
            } else if (item instanceof ItemArmor) {
                // Equipped armor and spare pieces are AutoArmor's business, never the bin's.
                keep.add(i);
            } else if (keepItem(stack)) {
                keep.add(i);
            }
        }

        // The hotbar copy of each category is always kept, so an item being used right now is
        // never swapped away or dropped by the sort.
        for (int hotbar = 0; hotbar < 9; hotbar++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(hotbar);
            if (stack != null) keep.add(hotbar + 36);
        }

        ItemStack newSword = bestSword(swords);
        ItemStack newAxe = bestAxe(axes);
        ItemStack newPickAxe = bestTool(pickAxes, Blocks.stone);
        ItemStack newShovel = bestTool(shovels, Blocks.dirt);
        ItemStack newBlock = largest(blocks);
        ItemStack newBow = mostDurable(bows);
        ItemStack newRod = mostDurable(rods);
        ItemStack newFood = largest(foods);
        ItemStack newGapple = largest(gapples);

        if (newSword != null) keep.add(slotId(container, newSword));
        if (newAxe != null) keep.add(slotId(container, newAxe));
        if (newPickAxe != null) keep.add(slotId(container, newPickAxe));
        if (newShovel != null) keep.add(slotId(container, newShovel));
        if (newBlock != null) keep.add(slotId(container, newBlock));
        if (newBow != null) keep.add(slotId(container, newBow));
        if (newRod != null) keep.add(slotId(container, newRod));
        if (newFood != null) keep.add(slotId(container, newFood));
        if (newGapple != null) keep.add(slotId(container, newGapple));

        if (sortSetting.getValue()) {
            // A category that is already in its slot must not click again every delay; only a
            // click that actually moves something uses this tick's action.
            if (newSword != null && switchItems(container, newSword, SWORD_SLOT)) {
                finishAction(now);
                return;
            }
            if (swords.isEmpty() && axes.isEmpty() && newAxe != null
                    && switchItems(container, newAxe, SWORD_SLOT)) {
                finishAction(now);
                return;
            }
            if (newBow != null && switchItems(container, newBow, BOW_SLOT)) {
                finishAction(now);
                return;
            }
            if (newRod != null && switchItems(container, newRod, ROD_SLOT)) {
                finishAction(now);
                return;
            }
            if (newFood != null && switchItems(container, newFood, FOOD_SLOT)) {
                finishAction(now);
                return;
            }
            if (newGapple != null && switchItems(container, newGapple, GAPPLE_SLOT)) {
                finishAction(now);
                return;
            }
            if (newBlock != null && switchItems(container, newBlock, BLOCK_SLOT)) {
                finishAction(now);
                return;
            }
        }

        if (dropSetting.getValue()) {
            for (int i = 9; i < container.inventorySlots.size(); i++) {
                Slot slot = container.getSlot(i);
                if (!slot.getHasStack() || keep.contains(i)) continue;
                dropItems(container, i);
                finishAction(now);
                return;
            }
        }
        closeSpoof();
    }

    private void finishAction(long now) {
        lastAction = now;
        closeSpoof();
    }

    private ItemStack bestSword(List<ItemStack> swords) {
        ItemStack best = null;
        for (ItemStack stack : swords) {
            if (best == null || swordDamage(stack) > swordDamage(best)
                    || (swordDamage(stack) == swordDamage(best)
                    && stack.getItemDamage() < best.getItemDamage())) {
                best = stack;
            }
        }
        return best;
    }

    private ItemStack bestAxe(List<ItemStack> axes) {
        ItemStack best = null;
        for (ItemStack stack : axes) {
            if (best == null || toolScore(stack) > toolScore(best)
                    || (toolScore(stack) == toolScore(best)
                    && stack.getItemDamage() < best.getItemDamage())) {
                best = stack;
            }
        }
        return best;
    }

    private ItemStack bestTool(List<ItemStack> tools, Block block) {
        ItemStack best = null;
        double bestSpeed = 0.0D;
        for (ItemStack stack : tools) {
            double speed = stack.getStrVsBlock(block)
                    + EnchantmentHelper.getEnchantmentLevel(Enchantment.efficiency.effectId, stack);
            if (best == null || speed > bestSpeed
                    || (speed == bestSpeed && stack.getItemDamage() < best.getItemDamage())) {
                best = stack;
                bestSpeed = speed;
            }
        }
        return best;
    }

    private ItemStack largest(List<ItemStack> stacks) {
        ItemStack best = null;
        for (ItemStack stack : stacks) {
            if (best == null || stack.stackSize > best.stackSize) best = stack;
        }
        return best;
    }

    private ItemStack mostDurable(List<ItemStack> stacks) {
        ItemStack best = null;
        for (ItemStack stack : stacks) {
            if (best == null || stack.getItemDamage() < best.getItemDamage()) best = stack;
        }
        return best;
    }

    private double swordDamage(ItemStack stack) {
        double damage = ((ItemSword) stack.getItem()).getDamageVsEntity();
        damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, stack);
        damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.smite.effectId, stack) * 0.5D;
        damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.baneOfArthropods.effectId,
                stack) * 0.5D;
        damage += durabilityFraction(stack) * 0.1D;
        return damage;
    }

    private double toolScore(ItemStack stack) {
        double score = 0.0D;
        if (stack.getItem() instanceof ItemAxe) {
            score += stack.getStrVsBlock(Blocks.planks);
        }
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.efficiency.effectId, stack);
        score += durabilityFraction(stack) * 0.1D;
        return score;
    }

    private double durabilityFraction(ItemStack stack) {
        int max = stack.getMaxDamage();
        if (max <= 0) return 1.0D;
        return Math.max(0, max - stack.getItemDamage()) / (double) max;
    }

    private boolean positivePotion(ItemStack stack) {
        if (!(stack.getItem() instanceof ItemPotion)) return false;
        ItemPotion potion = (ItemPotion) stack.getItem();
        List<PotionEffect> effects = potion.getEffects(stack);
        if (effects == null || effects.isEmpty()) return false;
        for (PotionEffect effect : effects) {
            Potion type = Potion.potionTypes[effect.getPotionID()];
            if (type != null && type.isBadEffect()) return false;
        }
        return true;
    }

    private boolean isGoldenApple(ItemStack stack) {
        return stack.getItem() == Items.golden_apple;
    }

    /** Arrows, pearls and the handful of utility items worth keeping by name. */
    private boolean keepItem(ItemStack stack) {
        Item item = stack.getItem();
        return item == Items.arrow
                || item == Items.ender_pearl
                || item == Items.experience_bottle
                || item == Items.feather
                || item == Items.gunpowder
                || item == Items.ghast_tear
                || item == Items.blaze_powder
                || item == Items.snowball
                || item == Items.egg;
    }

    private int slotId(Container container, ItemStack stack) {
        for (Slot slot : container.inventorySlots) {
            if (slot.getHasStack() && slot.getStack() == stack) return slot.slotNumber;
        }
        return -1;
    }

    /**
     * Mode 2 swaps the clicked slot with the hotbar button, leaving nothing on the cursor.
     * Returns false when the stack is already where it belongs, so no packet is sent.
     */
    private boolean switchItems(Container container, ItemStack stack, int hotbarSlot) {
        int slot = slotId(container, stack);
        if (slot < 0 || slot == hotbarSlot + 36) return false;
        openSpoof();
        mc.playerController.windowClick(container.windowId, slot, hotbarSlot, 2, mc.thePlayer);
        return true;
    }

    /** Mode 4 with button 1 throws the whole stack away. */
    private void dropItems(Container container, int slot) {
        openSpoof();
        mc.playerController.windowClick(container.windowId, slot, 1, 4, mc.thePlayer);
    }

    // ---- Spoofed inventory --------------------------------------------------

    private void openSpoof() {
        if (!MODE_SPOOF.equals(modeSetting.getValue())) return;
        if (mc.currentScreen != null || spoofOpen || mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C16PacketClientStatus(
                C16PacketClientStatus.EnumState.OPEN_INVENTORY_ACHIEVEMENT));
        spoofOpen = true;
    }

    private void closeSpoof() {
        if (!spoofOpen) return;
        spoofOpen = false;
        if (mc.getNetHandler() == null || mc.thePlayer == null) return;
        mc.getNetHandler().addToSendQueue(
                new C0DPacketCloseWindow(mc.thePlayer.inventoryContainer.windowId));
    }

    private boolean isMoving() {
        return mc.gameSettings.keyBindForward.isKeyDown()
                || mc.gameSettings.keyBindBack.isKeyDown()
                || mc.gameSettings.keyBindLeft.isKeyDown()
                || mc.gameSettings.keyBindRight.isKeyDown()
                || Math.abs(mc.thePlayer.motionX) > 0.01D
                || Math.abs(mc.thePlayer.motionZ) > 0.01D;
    }

    private static long random(long min, long max) {
        return min == max ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
    }

    // ---- Auto Tool ----------------------------------------------------------

    private void tickAutoTool(int tick) {
        MovingObjectPosition over = mc.objectMouseOver;
        boolean mining = mc.currentScreen == null
                && mc.gameSettings.keyBindAttack.isKeyDown()
                && over != null
                && over.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;

        if (!mining) {
            if (restoreSlot >= 0 && tick - lastMineTick > 5) restoreTool();
            return;
        }

        Block block = mc.theWorld.getBlockState(over.getBlockPos()).getBlock();
        int best = bestToolSlot(block);
        if (best < 0) {
            lastMineTick = tick;
            return;
        }

        ItemStack held = mc.thePlayer.getHeldItem();
        float heldStrength = held == null ? 1.0F : held.getStrVsBlock(block);
        ItemStack bestStack = mc.thePlayer.inventory.getStackInSlot(best);
        if (bestStack == null) return;

        if (bestStack.getStrVsBlock(block) > heldStrength) {
            if (restoreSlot < 0) restoreSlot = mc.thePlayer.inventory.currentItem;
            mc.thePlayer.inventory.currentItem = best;
        }
        lastMineTick = tick;
    }

    private int bestToolSlot(Block block) {
        int best = -1;
        float bestStrength = 1.0F;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(i);
            if (stack == null) continue;
            float strength = stack.getStrVsBlock(block);
            if (strength > bestStrength) {
                bestStrength = strength;
                best = i;
            }
        }
        return best;
    }

    private void restoreTool() {
        if (restoreSlot < 0) return;
        if (mc.thePlayer != null) mc.thePlayer.inventory.currentItem = restoreSlot;
        restoreSlot = -1;
    }

    @Override
    public String getTag() {
        return modeSetting.getValue();
    }

    @Override
    public void onEnable() {
        long now = System.currentTimeMillis();
        lastAction = now;
        enabledAt = now;
        spoofOpen = false;
        restoreSlot = -1;
        lastMineTick = 0;
    }

    @Override
    public void onDisable() {
        closeSpoof();
        restoreTool();
        lastAction = 0L;
        enabledAt = 0L;
    }
}
