package com.twocrit.module;

import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ClickArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Mouse;

public class RightClicker extends Module {

    private final SliderSetting delaySetting = new SliderSetting("Delay (ms)", "Delay", 100, 0, 1000, 10);
    private final RangeSetting cpsSetting = new RangeSetting("CPS", 12, 12, 1, 20, 1);
    private final SliderSetting randomSetting = new SliderSetting("Randomization", 0, 0, 100, 5);

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean wasDown;
    private long pressTime;
    private long lastClick;

    public RightClicker() {
        super("RightClicker", Category.COMBAT);
        settings.add(delaySetting);
        settings.add(cpsSetting);
        settings.add(randomSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null) {
            reset();
            return;
        }

        boolean down = Mouse.isButtonDown(1);
        long now = System.currentTimeMillis();
        int tick = mc.thePlayer.ticksExisted;

        if (down && !wasDown) {
            pressTime = now;
            lastClick = 0;
        }
        wasDown = down;

        if (!down) {
            reset();
            return;
        }

        // Vanilla's runTick stops calling rightClickMouse while an item is in use. Re-sending
        // the use restarts that item's timer instead of letting it finish, and keeps the server
        // in its slowed-by-using-item state, so it also holds still until the use is over.
        if (mc.thePlayer.isUsingItem()) return;

        long delay = (long) delaySetting.getValue();
        if (now - pressTime < delay) return;
        double interval = nextInterval();
        if (lastClick == 0 || now - lastClick >= interval) {
            if (!ClickArbiter.tryUse("RightClicker", ClickArbiter.PRIORITY_RIGHT_CLICKER, tick)) return;
            rightClick();
            lastClick = now;
        }
    }

    private double nextInterval() {
        double base = 1000.0 / cpsSetting.random();
        double jitter = (Math.random() * 2.0 - 1.0) * (randomSetting.getValue() / 100.0);
        double interval = base * (1.0 + jitter);
        // Never let negative randomization push the interval below the 20 CPS ceiling.
        double min = Math.max(50.0, base * 0.5);
        double max = Math.min(2000.0, base * 2.5);
        return Math.min(Math.max(interval, min), max);
    }

    /**
     * Vanilla's right click touches exactly one thing: the block under the crosshair, or the
     * item in hand, so only one path runs per click.
     *
     * <p>A placement is followed by the arm swing, because the blockplace checks read a
     * placement from a hand that never moved as a missing arm animation. An item use is not:
     * vanilla only swings on the block path, and the swinging arm of an air use is what Grim's
     * MultiActionsE ("Swinging while using an item") flags. The item renderer animates the use
     * itself, so dropping the packet loses no visible animation.</p>
     */
    private void rightClick() {
        MovingObjectPosition over = mc.objectMouseOver;
        ItemStack held = mc.thePlayer.getHeldItem();
        if (over != null && over.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            if (mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, held,
                    over.getBlockPos(), over.sideHit, over.hitVec)) {
                mc.thePlayer.swingItem();
            }
            return;
        }
        if (held != null) {
            mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, held);
        }
    }

    private void reset() {
        wasDown = false;
        pressTime = 0;
        lastClick = 0;
    }

    @Override
    public String getTag() {
        long low = Math.round(cpsSetting.getLow());
        long high = Math.round(cpsSetting.getHigh());
        return low == high ? low + " CPS" : low + "-" + high + " CPS";
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }
}