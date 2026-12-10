package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.util.ClickArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Mouse;

/**
 * Places against the block under the crosshair while right-click is held. Delay 1 places every
 * client tick, the fastest possible; 5 waits five ticks between placements. The delay pair draws
 * a random wait from its two ends for each placement, the way the other delay ranges do.
 */
public class FastPlace extends Module {

    private final RangeSetting delaySetting = new RangeSetting("Delay", 1, 1, 1, 5, 1);
    private final BooleanSetting blocksOnlySetting = new BooleanSetting("Blocks Only", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private int placeDelay = 1;

    public FastPlace() {
        super("FastPlace", Category.PLAYER);
        settings.add(delaySetting);
        settings.add(blocksOnlySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null) {
            placeDelay = 1;
            return;
        }
        if (mc.playerController == null || !Mouse.isButtonDown(1)) {
            placeDelay = 1;
            return;
        }

        // One tick between placements is the fastest the client can go. A higher delay waits
        // that many ticks before the next click, and a two-ended delay varies the wait.
        if (placeDelay > 1) {
            placeDelay--;
            return;
        }

        // Vanilla's runTick stops right-clicking while an item is in use. Re-sending the use
        // restarts the item's timer instead of letting it finish, and keeps the server in its
        // slowed-by-using-item state, where any swing packet is read as a multi-action.
        if (mc.thePlayer.isUsingItem()) return;

        ItemStack held = mc.thePlayer.getHeldItem();
        boolean blockItem = held != null && held.getItem() instanceof ItemBlock;
        if (blocksOnlySetting.getValue() && !blockItem) return;

        int tick = mc.thePlayer.ticksExisted;
        MovingObjectPosition over = mc.objectMouseOver;
        if (over != null && over.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            // Claim only the tick that actually clicks, so a tick with nothing under the
            // crosshair does not lock RightClicker or Scaffold out of theirs.
            if (!ClickArbiter.tryUse("FastPlace", ClickArbiter.PRIORITY_FAST_PLACE, tick)) return;
            // Swing after the use, like vanilla: a placement with no arm animation is held
            // against the player by the blockplace checks.
            if (mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, held,
                    over.getBlockPos(), over.sideHit, over.hitVec)) {
                mc.thePlayer.swingItem();
            }
            placeDelay = nextDelay();
            return;
        }

        // With Blocks Only off, non-block items still right-click normally each tick. The use
        // is not followed by a swing: vanilla only swings on the placement path, and a swing
        // sent right after the C08 arrives while the server has the player using the item,
        // which Grim's MultiActionsE ("Swinging while using an item") flags.
        if (!blockItem && held != null
                && ClickArbiter.tryUse("FastPlace", ClickArbiter.PRIORITY_FAST_PLACE, tick)) {
            mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, held);
            placeDelay = nextDelay();
        }
    }

    /** Ticks until the next placement, drawn from the delay pair; 1 means every tick. */
    private int nextDelay() {
        int low = (int) Math.round(delaySetting.getLow());
        int high = (int) Math.round(delaySetting.getHigh());
        if (high <= low) return Math.max(1, low);
        return Math.max(1, low + (int) (Math.random() * (high - low + 1)));
    }

    @Override
    public void onEnable() {
        placeDelay = 1;
    }

    @Override
    public void onDisable() {
        placeDelay = 1;
    }
}
