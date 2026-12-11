package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ClickState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Mouse;

public class LeftClicker extends Module {

    /** A client tick is 50 ms, so 20 CPS is exactly one click per tick. */
    private static final double CPS_PER_TICK = 20.0D;
    /** Typed CPS goes past the slider's 20, but a tick only carries so many clicks. */
    private static final int MAX_CLICKS_PER_TICK = 4;

    private final BooleanSetting triggerModeSetting = new BooleanSetting("Trigger Mode", false);
    private final BooleanSetting weaponOnlySetting = new BooleanSetting("Weapon Only", false);
    private final SliderSetting delaySetting = new SliderSetting("Delay (ms)", "Delay", 100, 0, 1000, 10);
    private final RangeSetting cpsSetting = new RangeSetting("CPS", 12, 12, 1, 20, 1);
    private final BooleanSetting breakBlocksSetting = new BooleanSetting("Break Blocks", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean wasDown;
    private long pressTime;
    private double clickBudget = 1.0;
    private int clickTick = -1;
    private int clicksThisTick;

    public LeftClicker() {
        super("LeftClicker", Category.COMBAT);
        // The slider stays capped at 20; typing a higher value is the only way past it.
        cpsSetting.setTypedBeyondRange(true);
        settings.add(triggerModeSetting);
        settings.add(weaponOnlySetting);
        settings.add(delaySetting);
        settings.add(cpsSetting);
        settings.add(breakBlocksSetting);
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

        if (weaponOnlySetting.getValue() && !holdingWeapon()) {
            reset();
            return;
        }

        boolean down = Mouse.isButtonDown(0);
        long now = System.currentTimeMillis();
        int tick = mc.thePlayer.ticksExisted;

        // Vanilla owns the dig; adding clicker hits here would only interfere with mining.
        if (breakBlocksSetting.getValue() && breakingBlock(down)) {
            reset();
            return;
        }

        if (down && !wasDown) {
            pressTime = now;
            clickBudget = 1.0;
        }
        wasDown = down;

        if (!down) {
            reset();
            return;
        }

        // Bank this tick's credit before any gate can hold the click, so a held click costs
        // one tick of delay instead of an extra full interval.
        bankClicks();

        if (mc.thePlayer.isUsingItem()) {
            return;
        }
        // Do not put a C02 in the same tick as AutoBlock's C08 or C07. Grim PacketOrderI
        // reports that use/release and attack order.
        if (!AutoBlock.canKillAuraAttack()) return;

        if (now - pressTime < (long) delaySetting.getValue()) return;

        if (clickTick != tick) {
            clickTick = tick;
            clicksThisTick = 0;
        }

        int allowed = maxClicksPerTick();
        if (clicksThisTick >= allowed) return;
        // The tick's first click has to be free, so an item use or another module's attack is
        // never doubled up on. A later click only exists because this module took that tick.
        if (clicksThisTick == 0 ? !ClickState.canAttack(tick) : !ClickState.canAttackExtra(tick)) {
            return;
        }

        while (clicksThisTick < allowed && clickDue()) {
            EntityLivingBase hit = entityUnderCursor();
            if (hit != null && HitSelect.suppressing(hit)) {
                HitSelect.fakeSwing();
                return;
            }
            if (hit != null) HitSelect.consumeSecondHit(hit);
            click();
            if (hit != null) HitSelect.noteHit(hit);
            clicksThisTick++;
        }
    }

    /** True while a left-click is aimed at a block, so vanilla is the one mining it. */
    private boolean breakingBlock(boolean leftDown) {
        return leftDown && mc.objectMouseOver != null
                && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;
    }

    /** The living entity the click would hit, if any. */
    private EntityLivingBase entityUnderCursor() {
        MovingObjectPosition over = mc.objectMouseOver;
        if (over == null
                || over.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY
                || !(over.entityHit instanceof EntityLivingBase)) {
            return null;
        }
        return (EntityLivingBase) over.entityHit;
    }

    /**
     * Built-in tick spreader. A fraction of a click is banked every tick from the CPS setting, so
     * attacks are paced across ticks instead of being rolled as a burst-prone chance. A tick
     * releases no more than its allowance, and leftover credit is capped one click above it so a
     * stall cannot turn into a longer burst when the game resumes.
     */
    private void bankClicks() {
        // The CPS range replaces the old Jitter percentage: every tick banks a fraction of a
        // click drawn from the range, so the pacing varies without a burst-prone chance roll.
        double cps = cpsSetting.random();
        if (cps <= 0.0) return;

        // One click of extra credit, like the aura's bank, so a gate that holds a click costs
        // one tick instead of a whole interval.
        clickBudget = Math.min(clickBudget + cps / CPS_PER_TICK, maxClicksPerTick() + 1.0D);
    }

    /** True while a whole click is banked; spends it. */
    private boolean clickDue() {
        if (clickBudget < 1.0) return false;
        clickBudget -= 1.0;
        return true;
    }

    /**
     * Clicks this tick may carry. The slider stops at 20 CPS, which is one click per tick; a
     * value typed past it buys whole extra clicks, up to what a tick can send at once.
     */
    private int maxClicksPerTick() {
        double high = cpsSetting.getHigh();
        if (high <= CPS_PER_TICK) return 1;
        return Math.min(MAX_CLICKS_PER_TICK, (int) Math.ceil(high / CPS_PER_TICK));
    }

    private boolean triggerMode() {
        return triggerModeSetting.getValue();
    }

    private boolean holdingWeapon() {
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null) return false;
        Item item = held.getItem();
        return item instanceof ItemSword || item instanceof ItemAxe;
    }

    private void click() {
        if (triggerMode()) {
            clickEntityOnly();
            return;
        }
        int tick = mc.thePlayer.ticksExisted;
        MovingObjectPosition over = mc.objectMouseOver;
        if (over != null && over.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY && over.entityHit != null) {
            if (over.entityHit instanceof EntityLivingBase) {
                AutoTool.prepareForAttack((EntityLivingBase) over.entityHit);
            }
            mc.thePlayer.swingItem();
            mc.playerController.attackEntity(mc.thePlayer, over.entityHit);
            ClickState.markAttack(tick);
        } else {
            mc.thePlayer.swingItem();
            if (over != null && over.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
                mc.playerController.onPlayerDamageBlock(over.getBlockPos(), over.sideHit);
                ClickState.markAttack(tick);
            }
        }
    }

    private void clickEntityOnly() {
        MovingObjectPosition over = mc.objectMouseOver;
        if (over == null) return;
        if (over.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY) return;
        Entity target = over.entityHit;
        if (target == null) return;
        if (target instanceof EntityLivingBase) {
            AutoTool.prepareForAttack((EntityLivingBase) target);
        }
        mc.thePlayer.swingItem();
        mc.playerController.attackEntity(mc.thePlayer, target);
        ClickState.markAttack(mc.thePlayer.ticksExisted);
    }

    private void reset() {
        wasDown = false;
        pressTime = 0;
        clickBudget = 1.0;
        clickTick = -1;
        clicksThisTick = 0;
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