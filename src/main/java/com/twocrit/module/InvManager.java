package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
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
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.network.play.client.C16PacketClientStatus;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Inventory manager and cleaner, based on the Augustus {@code InventoryCleaner} that this
 * client used before. It sorts the best weapon, bow, rod, pickaxe, shovel, axe, block stack,
 * food and gapple into fixed hotbar slots and optionally drops inventory items that the
 * blacklist does not protect.
 *
 * <p>The blacklist is a protection list: a selected category is <b>kept</b>. Every category
 * is selected by default, including Utility, which covers everything that is not one of the
 * other categories. The default and a fully empty selection are both safe: empty is treated
 * as "protect everything" so clearing the list can never throw gear away. The user has to
 * leave at least one category selected and deselect a specific category before those items
 * become droppable.</p>
 *
 * <p>Only the player's own inventory container is touched. Armor and the crafting grid are
 * never evaluated, the hotbar is never dropped, and a sorted item is never moved out of a
 * hotbar slot that holds a blacklisted item. Every click is guarded by the current container,
 * slot range and cursor state, and only one click is sent per delay.</p>
 */
public class InvManager extends Module {

    public static final String MODE_OPEN = "Open Inventory";
    public static final String MODE_SPOOF = "Spoof Inventory";
    public static final String MODE_BASIC = "Basic";

    private static final int SWORD_SLOT = 0;
    private static final int BOW_SLOT = 1;
    private static final int ROD_SLOT = 2;
    private static final int PICKAXE_SLOT = 3;
    private static final int BLOCK_SLOT = 4;
    private static final int SHOVEL_SLOT = 5;
    private static final int AXE_SLOT = 6;
    private static final int FOOD_SLOT = 7;
    private static final int GAPPLE_SLOT = 8;

    private static final String[] BLACKLIST_OPTIONS = {
            "Swords", "Axes", "Pickaxes", "Shovels", "Bows", "Fishing Rods",
            "Blocks", "Food", "Potions", "Arrows", "Pearls", "Utility"
    };

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_OPEN, MODE_SPOOF, MODE_BASIC}, 0);
    private final SliderSetting delaySetting =
            new SliderSetting("Delay (ms)", "Delay", 100.0D, 0.0D, 1000.0D, 10.0D);
    private final SliderSetting startDelaySetting =
            new SliderSetting("Start Delay (ms)", "Start Delay", 100.0D, 0.0D, 1000.0D, 10.0D);
    private final BooleanSetting sortSetting = new BooleanSetting("Sort Items", "Sort", true);
    private final BooleanSetting noMoveSetting = new BooleanSetting("No Move", false);
    private final BooleanSetting dropSetting = new BooleanSetting("Drop Unwanted", false);


    /**
     * Selected = protected. All options start selected, so the default drops nothing. To make
     * a category droppable the user deselects it; clearing every option is treated as protect
     * everything rather than drop everything.
     */
    private final SelectSetting blacklistSetting =
            new SelectSetting("Blacklist", BLACKLIST_OPTIONS).selectAll();

    private final Minecraft mc = Minecraft.getMinecraft();

    private long lastAction;
    private long enabledAt;

    private boolean spoofOpen;
    private long spoofReadyAt;

    public InvManager() {
        super("InvManager", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(delaySetting);
        settings.add(startDelaySetting);
        settings.add(sortSetting);
        settings.add(noMoveSetting);
        settings.add(dropSetting);

        settings.add(blacklistSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        if (mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) {
            closeSpoof();
            return;
        }

        cleanInventory();
    }

    // ---- Cleaning and sorting ------------------------------------------------

    private void cleanInventory() {
        long now = System.currentTimeMillis();
        if (!canOperate()) {
            closeSpoof();
            enabledAt = now;
            return;
        }

        Container container = mc.thePlayer.inventoryContainer;
        if (container == null || mc.thePlayer.openContainer != container) {
            closeSpoof();
            return;
        }

        long startDelay = Math.max(0L, (long) startDelaySetting.getValue() + random(-35L, 35L));
        if (now - enabledAt < startDelay) return;

        long delay = Math.max(0L, (long) delaySetting.getValue() + random(0L, 60L));
        if (now - lastAction < delay) return;

        if (!spoofReady(now)) return;
        if (mc.thePlayer.inventory.getItemStack() != null) return;

        List<Integer> swords = new ArrayList<Integer>();
        List<Integer> axes = new ArrayList<Integer>();
        List<Integer> pickaxes = new ArrayList<Integer>();
        List<Integer> shovels = new ArrayList<Integer>();
        List<Integer> blocks = new ArrayList<Integer>();
        List<Integer> bows = new ArrayList<Integer>();
        List<Integer> rods = new ArrayList<Integer>();
        List<Integer> foods = new ArrayList<Integer>();
        List<Integer> gapples = new ArrayList<Integer>();

        for (int i = 0; i < container.inventorySlots.size(); i++) {
            Slot slot = container.getSlot(i);
            if (!isPlayerSlot(slot) || !slot.getHasStack()) continue;

            ItemStack stack = slot.getStack();
            Item item = stack.getItem();

            if (item instanceof ItemSword) {
                swords.add(slot.slotNumber);
            } else if (item instanceof ItemAxe) {
                axes.add(slot.slotNumber);
            } else if (item instanceof ItemPickaxe) {
                pickaxes.add(slot.slotNumber);
            } else if (item instanceof ItemSpade) {
                shovels.add(slot.slotNumber);
            } else if (item instanceof ItemBlock) {
                blocks.add(slot.slotNumber);
            } else if (item instanceof ItemBow) {
                bows.add(slot.slotNumber);
            } else if (item instanceof ItemFishingRod) {
                rods.add(slot.slotNumber);
            } else if (item instanceof ItemFood) {
                if (isGoldenApple(stack)) gapples.add(slot.slotNumber);
                else foods.add(slot.slotNumber);
            }
        }

        int bestWeapon = bestWeaponSlot(container, swords, axes);
        int bestSword = bestDamageSlot(container, swords);
        int bestAxe = bestDamageSlot(container, axes);
        int bestBow = bestDurabilitySlot(container, bows);
        int bestRod = bestDurabilitySlot(container, rods);
        int bestPickaxe = bestToolSlot(container, pickaxes, Blocks.stone);
        int bestShovel = bestToolSlot(container, shovels, Blocks.dirt);
        int bestBlock = bestLargestSlot(container, blocks);
        int bestFood = bestLargestSlot(container, foods);
        int bestGapple = bestLargestSlot(container, gapples);

        Set<Integer> keep = new HashSet<Integer>();
        addKeep(keep, bestWeapon);
        addKeep(keep, bestSword);
        addKeep(keep, bestAxe);
        addKeep(keep, bestBow);
        addKeep(keep, bestRod);
        addKeep(keep, bestPickaxe);
        addKeep(keep, bestShovel);
        addKeep(keep, bestBlock);
        addKeep(keep, bestFood);
        addKeep(keep, bestGapple);

        if (sortSetting.getValue()) {
            // A weapon slot holds the best sword or axe by damage. The other tool slots stay
            // separate, so a sword and an axe can both be ready without one hiding the other.
            if (tryMove(container, bestWeapon, SWORD_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestBow, BOW_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestRod, ROD_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestPickaxe, PICKAXE_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestShovel, SHOVEL_SLOT)) {
                finishAction(now);
                return;
            }
            // With a sword in slot 0 the axe gets its own slot. If the axe is the best weapon,
            // bestWeapon already placed it in slot 0 and this is only a second copy.
            if (bestWeapon != bestAxe && tryMove(container, bestAxe, AXE_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestFood, FOOD_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestGapple, GAPPLE_SLOT)) {
                finishAction(now);
                return;
            }
            if (tryMove(container, bestBlock, BLOCK_SLOT)) {
                finishAction(now);
                return;
            }
        }

        if (dropSetting.getValue()) {
            // Main inventory only: the hotbar and armor are never drop candidates.
            for (int i = 0; i < container.inventorySlots.size(); i++) {
                Slot slot = container.getSlot(i);
                if (!isMainInventorySlot(slot) || !slot.getHasStack()) continue;
                if (keep.contains(slot.slotNumber)) continue;
                if (isProtected(slot.getStack())) continue;

                dropSlot(container, slot);
                finishAction(now);
                return;
            }
        }
    }

    private void finishAction(long now) {
        lastAction = now;
    }

    private boolean canOperate() {
        if (mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) return false;
        if (mc.thePlayer.isDead || mc.thePlayer.isSpectator()) return false;

        boolean inventoryOpen = mc.currentScreen instanceof GuiInventory;
        if (mc.currentScreen != null && !inventoryOpen) return false;
        if (MODE_OPEN.equals(modeSetting.getValue()) && !inventoryOpen) return false;
        if (noMoveSetting.getValue() && isMoving()) return false;
        return true;
    }

    /** True when the spoofed inventory is open and has had a tick to reach the server. */
    private boolean spoofReady(long now) {
        if (!MODE_SPOOF.equals(modeSetting.getValue())) {
            closeSpoof();
            return true;
        }
        if (mc.currentScreen != null) {
            // A real inventory screen is already the player container; no spoof is needed.
            closeSpoof();
            return true;
        }
        if (!spoofOpen) {
            if (mc.getNetHandler() == null) return false;
            mc.getNetHandler().addToSendQueue(new C16PacketClientStatus(
                    C16PacketClientStatus.EnumState.OPEN_INVENTORY_ACHIEVEMENT));
            spoofOpen = true;
            spoofReadyAt = now + 50L;
            return false;
        }
        return now >= spoofReadyAt;
    }

    private void closeSpoof() {
        if (!spoofOpen) return;
        spoofOpen = false;
        spoofReadyAt = 0L;
        // Do not close the server window while a real GUI owns the container. The player
        // inventory can stay open server-side; closing it here would invalidate the GUI.
        if (mc.currentScreen != null) return;
        if (mc.thePlayer == null || mc.thePlayer.inventoryContainer == null
                || mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(
                new C0DPacketCloseWindow(mc.thePlayer.inventoryContainer.windowId));
    }

    // ---- Fixed-slot sorting -------------------------------------------------

    /**
     * Swaps one main-inventory stack into a hotbar slot with mode 2, which leaves nothing on
     * the cursor. It refuses to move anything into a hotbar slot occupied by a protected item.
     */
    private boolean tryMove(Container container, int sourceSlotNumber, int hotbarIndex) {
        if (sourceSlotNumber < 0 || hotbarIndex < 0 || hotbarIndex > 8) return false;
        if (!canClick(container)) return false;

        Slot source = findSlot(container, sourceSlotNumber);
        Slot target = findHotbarSlot(container, hotbarIndex);
        if (source == null || target == null || !source.getHasStack()) return false;
        if (!isMainInventorySlot(source)) return false;
        if (source.slotNumber == target.slotNumber) return false;

        ItemStack moving = source.getStack();
        if (target.getHasStack()) {
            ItemStack current = target.getStack();
            // Blacklisted hotbar items are never displaced by the sorter.
            if (isProtected(current)) return false;
            if (sameStack(moving, current)) return false;
        }

        mc.playerController.windowClick(container.windowId, source.slotNumber, hotbarIndex,
                2, mc.thePlayer);
        return true;
    }

    private void dropSlot(Container container, Slot slot) {
        if (!canClick(container) || slot == null || !slot.getHasStack()) return;
        if (!isMainInventorySlot(slot)) return;
        if (isProtected(slot.getStack())) return;
        mc.playerController.windowClick(container.windowId, slot.slotNumber, 1, 4, mc.thePlayer);
    }

    private boolean canClick(Container container) {
        return container != null
                && mc.thePlayer != null
                && mc.playerController != null
                && mc.thePlayer.openContainer == container
                && mc.thePlayer.inventory.getItemStack() == null;
    }

    private int bestWeaponSlot(Container container, List<Integer> swords, List<Integer> axes) {
        int best = -1;
        double bestDamage = -1.0D;
        for (int i = 0; i < swords.size() + axes.size(); i++) {
            int slot = i < swords.size() ? swords.get(i) : axes.get(i - swords.size());
            ItemStack stack = stackAt(container, slot);
            if (stack == null) continue;
            double damage = weaponDamage(stack);
            if (damage > bestDamage) {
                bestDamage = damage;
                best = slot;
            }
        }
        return best;
    }

    private int bestDamageSlot(Container container, List<Integer> slots) {
        int best = -1;
        double bestDamage = -1.0D;
        for (int i = 0; i < slots.size(); i++) {
            ItemStack stack = stackAt(container, slots.get(i));
            if (stack == null) continue;
            double damage = weaponDamage(stack);
            if (damage > bestDamage) {
                bestDamage = damage;
                best = slots.get(i);
            }
        }
        return best;
    }

    private int bestToolSlot(Container container, List<Integer> slots, Block block) {
        int best = -1;
        double bestScore = -1.0D;
        for (int i = 0; i < slots.size(); i++) {
            ItemStack stack = stackAt(container, slots.get(i));
            if (stack == null) continue;
            double score = stack.getStrVsBlock(block)
                    + EnchantmentHelper.getEnchantmentLevel(Enchantment.efficiency.effectId, stack);
            if (score > bestScore) {
                bestScore = score;
                best = slots.get(i);
            }
        }
        return best;
    }

    private int bestDurabilitySlot(Container container, List<Integer> slots) {
        int best = -1;
        int bestDamage = Integer.MAX_VALUE;
        for (int i = 0; i < slots.size(); i++) {
            ItemStack stack = stackAt(container, slots.get(i));
            if (stack == null) continue;
            int damage = stack.getItemDamage();
            if (damage < bestDamage) {
                bestDamage = damage;
                best = slots.get(i);
            }
        }
        return best;
    }

    private int bestLargestSlot(Container container, List<Integer> slots) {
        int best = -1;
        int bestSize = -1;
        for (int i = 0; i < slots.size(); i++) {
            ItemStack stack = stackAt(container, slots.get(i));
            if (stack == null) continue;
            if (stack.stackSize > bestSize) {
                bestSize = stack.stackSize;
                best = slots.get(i);
            }
        }
        return best;
    }

    private static void addKeep(Set<Integer> keep, int slot) {
        if (slot >= 0) keep.add(slot);
    }

    /** Same item, count, damage and NBT. Used only to avoid a useless swap click. */
    private static boolean sameStack(ItemStack first, ItemStack second) {
        return first != null && second != null
                && first.getItem() == second.getItem()
                && first.stackSize == second.stackSize
                && first.getItemDamage() == second.getItemDamage()
                && ItemStack.areItemStackTagsEqual(first, second);
    }

    private static ItemStack stackAt(Container container, int slotNumber) {
        Slot slot = findSlot(container, slotNumber);
        return slot == null ? null : slot.getStack();
    }

    private static Slot findSlot(Container container, int slotNumber) {
        if (container == null || slotNumber < 0) return null;
        for (Slot slot : container.inventorySlots) {
            if (slot.slotNumber == slotNumber) return slot;
        }
        return null;
    }

    private static Slot findHotbarSlot(Container container, int hotbarIndex) {
        for (Slot slot : container.inventorySlots) {
            if (slot.inventory == Minecraft.getMinecraft().thePlayer.inventory
                    && slot.getSlotIndex() == hotbarIndex) {
                return slot;
            }
        }
        return null;
    }

    private static boolean isPlayerSlot(Slot slot) {
        if (slot == null || slot.inventory != Minecraft.getMinecraft().thePlayer.inventory) {
            return false;
        }
        int index = slot.getSlotIndex();
        return index >= 0 && index <= 35;
    }

    private static boolean isMainInventorySlot(Slot slot) {
        if (!isPlayerSlot(slot)) return false;
        int index = slot.getSlotIndex();
        return index >= 9 && index <= 35;
    }

    // ---- Item scoring -------------------------------------------------------

    private double weaponDamage(ItemStack stack) {
        double damage = 1.0D;
        for (Map.Entry<String, AttributeModifier> entry
                : stack.getAttributeModifiers().entries()) {
            if (SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName()
                    .equals(entry.getKey())) {
                damage += entry.getValue().getAmount();
            }
        }
        if (stack.getItem() instanceof ItemSword) {
            damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, stack) * 1.25D;
            damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.smite.effectId, stack) * 0.5D;
            damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.baneOfArthropods.effectId,
                    stack) * 0.5D;
        } else if (stack.getItem() instanceof ItemAxe) {
            damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, stack) * 1.25D;
        }
        return damage + durabilityFraction(stack) * 0.01D;
    }

    private static double durabilityFraction(ItemStack stack) {
        int max = stack.getMaxDamage();
        if (max <= 0) return 1.0D;
        return Math.max(0, max - stack.getItemDamage()) / (double) max;
    }

    // ---- Blacklist ----------------------------------------------------------

    /**
     * Selected categories are protected. Armor is always protected even though the blacklist
     * does not list it, because inventory cleaning must never remove equipped or spare armor.
     * Anything not otherwise classified falls under Utility; with Utility selected by default,
     * unknown items are never dropped by accident.
     */
    private boolean isProtected(ItemStack stack) {
        if (stack == null) return false;
        // An empty blacklist means the user cleared every option. Treating that as "protect
        // everything" makes the safe default impossible to erase with a reset or a bad config.
        if (blacklistSetting.getSelectedCount() == 0) return true;

        Item item = stack.getItem();

        if (item instanceof ItemArmor) return true;

        if (item instanceof ItemSword) return blacklistSetting.isSelected("Swords");
        if (item instanceof ItemAxe) return blacklistSetting.isSelected("Axes");
        if (item instanceof ItemPickaxe) return blacklistSetting.isSelected("Pickaxes");
        if (item instanceof ItemSpade) return blacklistSetting.isSelected("Shovels");
        if (item instanceof ItemBow) return blacklistSetting.isSelected("Bows");
        if (item instanceof ItemFishingRod) return blacklistSetting.isSelected("Fishing Rods");
        if (item instanceof ItemBlock) return blacklistSetting.isSelected("Blocks");
        if (item instanceof ItemFood) return blacklistSetting.isSelected("Food");
        if (item instanceof ItemPotion) return blacklistSetting.isSelected("Potions");
        if (item == Items.arrow) return blacklistSetting.isSelected("Arrows");
        if (item == Items.ender_pearl) return blacklistSetting.isSelected("Pearls");

        // Everything else is Utility. This deliberately includes unknown/modded items so the
        // default blacklist is a safe allow-list rather than a list of known valuables.
        return blacklistSetting.isSelected("Utility");
    }

    private static boolean isGoldenApple(ItemStack stack) {
        return stack != null && stack.getItem() == Items.golden_apple;
    }

    // ---- Movement / config --------------------------------------------------

    private boolean isMoving() {
        if (mc.gameSettings == null) return false;
        return mc.gameSettings.keyBindForward.isKeyDown()
                || mc.gameSettings.keyBindBack.isKeyDown()
                || mc.gameSettings.keyBindLeft.isKeyDown()
                || mc.gameSettings.keyBindRight.isKeyDown()
                || Math.abs(mc.thePlayer.motionX) > 0.01D
                || Math.abs(mc.thePlayer.motionZ) > 0.01D;
    }

    private static long random(long min, long max) {
        return min == max ? min : ThreadLocalRandom.current().nextLong(min, max + 1L);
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
        spoofReadyAt = 0L;
    }

    @Override
    public void onDisable() {
        closeSpoof();
        lastAction = 0L;
        enabledAt = 0L;
        spoofReadyAt = 0L;
    }
}
