package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.InventoryStateTracker;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemAppleGold;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Locale;

/**
 * Eats a golden apple or a golden head when health drops below the configured percentage.
 *
 * <p>Only the hotbar is searched, because that is the only place the client can use an item
 * from without opening an inventory. The module remembers the slot it switched away from and
 * restores it once the eat finishes, unless the player changed slots in the meantime.</p>
 */
public class AutoGapple extends Module {

    private final SliderSetting healthSetting =
            new SliderSetting("Health", 50.0D, 1.0D, 100.0D, 1.0D);
    private final SliderSetting delaySetting =
            new SliderSetting("Delay (ms)", "Delay", 500.0D, 0.0D, 2000.0D, 50.0D);
    private final BooleanSetting applesSetting =
            new BooleanSetting("Golden Apples", true);
    private final BooleanSetting headsSetting =
            new BooleanSetting("Golden Heads", true);

    /** A use that never reports finishing is abandoned after this many ticks. */
    private static final int USE_TIMEOUT_TICKS = 100;

    private final Minecraft mc = Minecraft.getMinecraft();

    private long lastUse;
    private int restoreSlot = -1;
    private int usedSlot = -1;
    private int useStartedTick;

    public AutoGapple() {
        super("AutoGapple", Category.PLAYER);
        settings.add(healthSetting);
        settings.add(delaySetting);
        settings.add(applesSetting);
        settings.add(headsSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null) {
            restoreSlot = -1;
            usedSlot = -1;
            return;
        }

        restoreFinishedSlot(player);

        if (player.isDead || player.isSpectator() || player.isRiding()) return;
        if (mc.currentScreen != null) return;
        if (player.isUsingItem()) return;
        if (!belowHealthThreshold(player)) return;

        long now = System.currentTimeMillis();
        if (now - lastUse < (long) delaySetting.getValue()) return;

        int slot = findItemSlot(player);
        if (slot < 0) return;

        int previousSlot = player.inventory.currentItem;
        if (previousSlot != slot) {
            switchSlot(player, slot);
            restoreSlot = previousSlot;
            usedSlot = slot;
            useStartedTick = player.ticksExisted;
        } else {
            restoreSlot = -1;
            usedSlot = -1;
        }

        ItemStack held = player.getHeldItem();
        if (held == null || !isWanted(held)) {
            restorePendingSlot(player);
            return;
        }

        if (mc.playerController.sendUseItem(player, mc.theWorld, held)) {
            lastUse = now;
        } else {
            restorePendingSlot(player);
        }
    }

    private boolean belowHealthThreshold(EntityPlayerSP player) {
        float max = player.getMaxHealth();
        if (max <= 0.0F) max = 20.0F;
        return player.getHealth() / max * 100.0F < healthSetting.getValue();
    }

    /** First matching item in the hotbar, left to right. */
    private int findItemSlot(EntityPlayerSP player) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.getStackInSlot(i);
            if (isWanted(stack)) return i;
        }
        return -1;
    }

    private boolean isWanted(ItemStack stack) {
        return isGoldenApple(stack) || isGoldenHead(stack);
    }

    private boolean isGoldenApple(ItemStack stack) {
        return applesSetting.getValue() && stack != null
                && stack.getItem() instanceof ItemAppleGold;
    }

    /**
     * 1.8.9 golden heads are player heads whose display name is "Golden Head". The metadata
     * check rejects ordinary player heads before the name is read.
     */
    private boolean isGoldenHead(ItemStack stack) {
        if (!headsSetting.getValue() || stack == null || stack.getItem() != Items.skull) {
            return false;
        }
        if (stack.getMetadata() != 3) return false;

        String display = stack.getDisplayName();
        if (display == null) return false;
        String plain = EnumChatFormatting.getTextWithoutFormattingCodes(display);
        if (plain == null) return false;
        String name = plain.trim().toLowerCase(Locale.ROOT);
        return name.contains("golden head") || name.contains("goldenhead") || name.equals("ghead");
    }

    /**
     * Restores the slot once the eat is over. If the player switched away manually, the module
     * leaves the new slot alone. The timeout covers a rejected use that never clears the use
     * state on the client.
     */
    private void restoreFinishedSlot(EntityPlayerSP player) {
        if (restoreSlot < 0) return;
        if (player.isUsingItem()
                && player.ticksExisted - useStartedTick <= USE_TIMEOUT_TICKS) {
            return;
        }
        restorePendingSlot(player);
    }

    private void restorePendingSlot(EntityPlayerSP player) {
        int previous = restoreSlot;
        int used = usedSlot;
        restoreSlot = -1;
        usedSlot = -1;
        if (previous < 0 || previous > 8) return;
        if (used >= 0 && player.inventory.currentItem != used) return;
        switchSlot(player, previous);
    }

    /** Moves both the client's selected slot and the server's view of it. */
    private void switchSlot(EntityPlayerSP player, int slot) {
        player.inventory.currentItem = slot;
        InventoryStateTracker.noteSlot(slot);
        PacketBus.send(new C09PacketHeldItemChange(slot));
    }

    @Override
    public void onEnable() {
        lastUse = 0L;
        restoreSlot = -1;
        usedSlot = -1;
        useStartedTick = 0;
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && restoreSlot >= 0 && usedSlot >= 0
                && player.inventory.currentItem == usedSlot) {
            switchSlot(player, restoreSlot);
        }
        lastUse = 0L;
        restoreSlot = -1;
        usedSlot = -1;
        useStartedTick = 0;
    }
}
