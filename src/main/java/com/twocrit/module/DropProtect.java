package com.twocrit.module;

import com.twocrit.settings.SliderSetting;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Blocks an accidental drop of a sword or a piece of armor.
 *
 * <p>The first drop in a slot is cancelled and its time is remembered. A second drop of the
 * same slot inside the configured window is allowed, so the item can still be dropped on
 * purpose. The window is measured in milliseconds and is the module's only setting.</p>
 *
 * <p>The packet listener runs on the channel thread, so the held item and slot are snapshotted
 * on the client tick. The drop decision uses only those snapshots and atomic fields.</p>
 */
public class DropProtect extends Module {

    private static final String PACKET_SOURCE = "DropProtect";

    private final SliderSetting doubleTapSetting =
            new SliderSetting("Double Tap (ms)", "DoubleTapMs", 350, 50, 1000, 50);

    private final Minecraft mc = Minecraft.getMinecraft();

    private volatile boolean active;
    private volatile long doubleTapMs = 350L;
    private volatile int currentSlot = -1;
    /** Bit i is set when hotbar slot i holds a protected item. */
    private volatile int protectedMask;

    /** Event-loop state: the last blocked drop and the slot it came from. */
    private volatile long lastDropAt;
    private volatile int lastDropSlot = -1;

    public DropProtect() {
        super("DropProtect", Category.PLAYER);
        settings.add(doubleTapSetting);
        PacketBus.subscribe(PACKET_SOURCE, PacketBus.Direction.OUTBOUND, 0, this::onOutbound);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        if (!isEnabled()) {
            active = false;
            protectedMask = 0;
            currentSlot = -1;
            return;
        }

        active = true;
        doubleTapMs = Math.round(doubleTapSetting.getValue());

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            protectedMask = 0;
            currentSlot = -1;
            return;
        }
        currentSlot = player.inventory.currentItem;
        protectedMask = buildProtectedMask(player);
    }

    private void onOutbound(PacketBus.Event event) {
        if (!active) return;

        if (event.packet() instanceof C09PacketHeldItemChange) {
            int slot = ((C09PacketHeldItemChange) event.packet()).getSlotId();
            if (slot >= 0 && slot < 9) currentSlot = slot;
            return;
        }

        if (!(event.packet() instanceof C07PacketPlayerDigging)) return;

        C07PacketPlayerDigging packet = (C07PacketPlayerDigging) event.packet();
        C07PacketPlayerDigging.Action action = packet.getStatus();
        if (action != C07PacketPlayerDigging.Action.DROP_ITEM
                && action != C07PacketPlayerDigging.Action.DROP_ALL_ITEMS) {
            return;
        }

        int slot = currentSlot;
        boolean heldProtected = slot >= 0 && slot < 9
                && (protectedMask & (1 << slot)) != 0;
        if (!heldProtected) {
            // A different item was dropped, so the next protected drop starts a new window.
            lastDropAt = 0L;
            lastDropSlot = -1;
            return;
        }

        long now = System.currentTimeMillis();
        if (slot == lastDropSlot && now - lastDropAt <= doubleTapMs) {
            // The player asked twice inside the window; let the item go.
            lastDropAt = 0L;
            lastDropSlot = -1;
            return;
        }

        lastDropAt = now;
        lastDropSlot = slot;
        event.cancel();
    }

    /** Builds the hotbar protection mask from the current client inventory. */
    private int buildProtectedMask(EntityPlayerSP player) {
        int mask = 0;
        for (int slot = 0; slot < 9; slot++) {
            if (isProtected(player.inventory.getStackInSlot(slot))) {
                mask |= 1 << slot;
            }
        }
        return mask;
    }

    private static boolean isProtected(ItemStack stack) {
        return stack != null
                && (stack.getItem() instanceof ItemSword || stack.getItem() instanceof ItemArmor);
    }

    @Override
    public void onEnable() {
        active = false;
        protectedMask = 0;
        currentSlot = -1;
        lastDropAt = 0L;
        lastDropSlot = -1;
    }

    @Override
    public void onDisable() {
        active = false;
        protectedMask = 0;
        currentSlot = -1;
        lastDropAt = 0L;
        lastDropSlot = -1;
    }
}
