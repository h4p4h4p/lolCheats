package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.RangeSetting;
import com.potassium.settings.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LiquidBounce 0.43.0 ChestStealer for 1.8.9.
 *
 * <p>One inventory click is sent per tick. SelectionMode decides which chest item is taken first,
 * MoveMode picks shift-clicking or a drag-and-drop sequence, QuickSwaps puts a useful item into
 * an empty hotbar slot, and OnFull throws the least useful inventory item when nothing else fits.
 * LB's InventoryCleaner constraints, SilentScreen and ChestAura are not part of this port: they
 * depend on 1.21 container and item-component APIs that 1.8.9 does not expose.</p>
 */
public class ChestStealer extends Module {

    public static final String SELECT_VALUE = "Value";
    public static final String SELECT_DISTANCE = "Distance";
    public static final String SELECT_INDEX = "Index";
    public static final String SELECT_RANDOM = "Random";

    public static final String MOVE_QUICK = "QuickMove";
    public static final String MOVE_DRAG = "DragAndDrop";

    public static final String FULL_THROW = "Throw";
    public static final String FULL_NONE = "None";

    private final BooleanSetting autoCloseSetting =
            new BooleanSetting("AutoClose", "AutoClose", true);
    private final ModeSetting selectionModeSetting = new ModeSetting("SelectionMode", "SelectionMode",
            new String[]{SELECT_VALUE, SELECT_DISTANCE, SELECT_INDEX, SELECT_RANDOM}, 0);
    private final ModeSetting startItemSetting = new ModeSetting("StartItem", "Distance.StartItem",
            new String[]{"Default", "Random", "MaxSlot", "MinSlot"}, 0);
    private final RangeSetting randomFactorSetting = new RangeSetting("RandomFactor", "Distance.RandomFactor",
            1.0D, 1.0D, 0.25D, 2.0D, 0.05D);
    private final ModeSetting orderSetting = new ModeSetting("Order", "Index.Order",
            new String[]{"Ascending", "Descending"}, 0);
    private final ModeSetting moveModeSetting = new ModeSetting("MoveMode", "MoveMode",
            new String[]{MOVE_QUICK, MOVE_DRAG}, 0);
    private final BooleanSetting quickSwapsSetting =
            new BooleanSetting("QuickSwaps", "QuickSwaps", true);
    private final ModeSetting onFullSetting = new ModeSetting("OnFull", "OnFull",
            new String[]{FULL_THROW, FULL_NONE}, 0);
    private final BooleanSetting chestTitleSetting =
            new BooleanSetting("ChestTitle", "ChestTitle", true);
    private final BooleanSetting chestContainerSetting =
            new BooleanSetting("ChestContainer", "CheckScreenHandlerType", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    public ChestStealer() {
        super("ChestStealer", Category.PLAYER);
        settings.add(autoCloseSetting);
        settings.add(selectionModeSetting);
        settings.add(startItemSetting);
        settings.add(randomFactorSetting);
        settings.add(orderSetting);
        settings.add(moveModeSetting);
        settings.add(quickSwapsSetting);
        settings.add(onFullSetting);
        settings.add(chestTitleSetting);
        settings.add(chestContainerSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == startItemSetting || setting == randomFactorSetting) {
            return SELECT_DISTANCE.equals(selectionModeSetting.getValue());
        }
        if (setting == orderSetting) return SELECT_INDEX.equals(selectionModeSetting.getValue());
        return super.isSettingVisible(setting);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (!(mc.currentScreen instanceof GuiChest) || mc.thePlayer == null
                || mc.playerController == null) {
            return;
        }

        Container container = mc.thePlayer.openContainer;
        if (container == null) return;

        if (chestContainerSetting.getValue() && !(container instanceof ContainerChest)) return;
        if (chestTitleSetting.getValue()) {
            if (!(container instanceof ContainerChest)) return;
            String title = ((ContainerChest) container).getLowerChestInventory().getName();
            if (title == null || !title.toLowerCase().contains("chest")) return;
        }

        int chestSize = chestSlots(container);
        if (chestSize <= 0) return;

        List<Integer> items = new ArrayList<>();
        for (int i = 0; i < chestSize; i++) {
            if (container.getSlot(i).getHasStack()) items.add(i);
        }

        if (items.isEmpty()) {
            if (autoCloseSetting.getValue() && mc.thePlayer.inventory.getItemStack() == null) {
                mc.thePlayer.closeScreen();
            }
            return;
        }

        if (quickSwapsSetting.getValue()) {
            for (int slot : items) {
                ItemStack stack = container.getSlot(slot).getStack();
                if (!isQuickSwapItem(stack)) continue;
                int hotbar = emptyHotbarSlot(container, chestSize);
                if (hotbar < 0) continue;
                mc.playerController.windowClick(container.windowId, slot, hotbar, 2, mc.thePlayer);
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
            mc.playerController.windowClick(container.windowId, slot, 0, 1, mc.thePlayer);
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
        Container container = mc.thePlayer.openContainer;
        if (container == null) return null;
        int chestSize = chestSlots(container);
        int remaining = 0;
        for (int i = 0; i < chestSize; i++) {
            if (container.getSlot(i).getHasStack()) remaining++;
        }
        return remaining == 0 ? null : Integer.toString(remaining);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
