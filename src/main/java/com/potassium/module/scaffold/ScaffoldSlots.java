package com.potassium.module.scaffold;

import com.potassium.module.Scaffold;
import com.potassium.util.InventoryStateTracker;
import com.potassium.util.SlotSpoofer;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.world.WorldSettings;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Scaffold's hotbar: the slot holding blocks the bridge may use, the silent switch that puts
 * the server on that slot without moving the visible hotbar, and the restore when the module
 * stops. Split out of {@link Scaffold} so the tick only decides when to place, while the slot
 * bookkeeping and its server-side counterpart live together in one place.
 */
public final class ScaffoldSlots {

    // Blocks that must never be clicked for a bridge: a container opens instead, and a
    // gravity block or a web would not stay where it was put.
    private static final Set<Block> BLACKLIST = new HashSet<>(Arrays.asList(
            Blocks.chest,
            Blocks.trapped_chest,
            Blocks.ender_chest,
            Blocks.crafting_table,
            Blocks.furnace,
            Blocks.lit_furnace,
            Blocks.anvil,
            Blocks.brewing_stand,
            Blocks.enchanting_table,
            Blocks.dispenser,
            Blocks.dropper,
            Blocks.hopper,
            Blocks.beacon,
            Blocks.tnt,
            Blocks.web,
            Blocks.sand,
            Blocks.gravel
    ));

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Scaffold module;

    /** The player's own slot before the bridge switched away, or -1 when it did not. */
    private int originalSlot = -1;
    private boolean slotChanged;

    public ScaffoldSlots(Scaffold module) {
        this.module = module;
    }

    /**
     * Makes sure a block is in the hand, switching slots when needed. {@code force} allows the
     * switch even when the module has not switched yet; the tick sets it while the feet are
     * still on solid ground, so the slot is ready by the time the bridge leaves it.
     */
    public boolean selectBlock(boolean force) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return false;
        // A hotbar key sends its own C09, which ends the silent switch from the server's side.
        SlotSpoofer.syncWithServer();
        boolean usable = isPlaceable(heldForPlacement(player));
        if (usable) return true;
        if (!module.getOptions().isChangeSlot()) return false;

        int slot = findBlockSlot(player);
        if (slot < 0) return false;
        if (!force && !slotChanged) return false;

        if (module.getOptions().isClientsideSwap()) {
            // The server is told about the block slot while the client keeps showing the
            // item the player picked; the swap happens per placement, in executePlacement.
            if (!SlotSpoofer.active() || SlotSpoofer.serverSlot() != slot) SlotSpoofer.enable(slot);
            slotChanged = true;
            return true;
        }

        if (originalSlot < 0) originalSlot = player.inventory.currentItem;
        player.inventory.currentItem = slot;
        sendSlot(slot);
        slotChanged = true;
        return true;
    }

    /**
     * The stack placement will use. With a silent switch the server holds the block slot while
     * the client still shows the player's own item, so the server's slot is what decides
     * whether there is anything to place.
     */
    public ItemStack heldForPlacement(EntityPlayerSP player) {
        return SlotSpoofer.active() ? InventoryStateTracker.heldStack() : player.getHeldItem();
    }

    public boolean isPlaceable(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0 || !(stack.getItem() instanceof ItemBlock)) {
            return false;
        }
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        if (BLACKLIST.contains(block)) return false;
        if (!block.getMaterial().isSolid()) return false;
        return block.getBlockBoundsMaxX() - block.getBlockBoundsMinX() == 1.0D
                && block.getBlockBoundsMaxY() - block.getBlockBoundsMinY() == 1.0D
                && block.getBlockBoundsMaxZ() - block.getBlockBoundsMinZ() == 1.0D;
    }

    /** Blocks the hotbar can still place, or the creative sentinel for unlimited. */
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
            if (isPlaceable(stack)) total += stack.stackSize;
        }
        return total;
    }

    private int findBlockSlot(EntityPlayerSP player) {
        int bestSlot = -1;
        int bestSize = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (!isPlaceable(stack) || stack.stackSize <= bestSize) continue;
            bestSlot = i;
            bestSize = stack.stackSize;
        }
        return bestSlot;
    }

    private void sendSlot(int slot) {
        InventoryStateTracker.noteSlot(slot);
        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
        }
    }

    /** Gives the player's own slot back, and ends a silent switch if one is active. */
    public void restoreSlot(EntityPlayerSP player) {
        if (SlotSpoofer.active()) {
            SlotSpoofer.disable();
            originalSlot = -1;
            slotChanged = false;
            return;
        }
        if (originalSlot < 0) return;
        int slot = originalSlot;
        originalSlot = -1;
        slotChanged = false;
        if (player != null) {
            player.inventory.currentItem = slot;
            sendSlot(slot);
        }
    }

    public void reset() {
        originalSlot = -1;
        slotChanged = false;
    }
}
