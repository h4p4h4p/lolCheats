package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Preserves sprint motion after a hit.
 *
 * <p>1.8.9 clears sprint and multiplies the horizontal motion by 0.6 inside the attack call.
 * Forge fires {@link AttackEntityEvent} before that multiply, so the motion is pre-scaled by the
 * inverse here and vanilla's own multiply lands on the configured percentage. No sprint packets
 * are sent: when MoreKB is on it remains the module that owns the sprint reset packets.</p>
 */
public class KeepSprint extends Module {

    /** Vanilla's retained fraction after a sprint hit. */
    private static final double VANILLA_RETAIN = 0.6D;
    private static final float SPRINT_FORWARD_THRESHOLD = 0.8F;

    private final RangeSetting motionSetting =
            new RangeSetting("Motion", 100.0D, 100.0D, 0.0D, 100.0D, 1.0D);
    private final RangeSetting motionWhenHurtSetting =
            new RangeSetting("Motion When Hurt", "MotionWhenHurt", 100.0D, 100.0D, 0.0D, 100.0D, 1.0D);
    private final RangeSetting hurtTimeSetting =
            new RangeSetting("Hurt Time", "HurtTime", 1.0D, 10.0D, 1.0D, 10.0D, 1.0D);
    private final SliderSetting chanceSetting =
            new SliderSetting("Chance", 100.0D, 0.0D, 100.0D, 1.0D);
    private final BooleanSetting resprintSetting =
            new BooleanSetting("Resprint", "Re-sprint", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    private boolean resprintPending;

    public KeepSprint() {
        super("KeepSprint", Category.COMBAT);
        settings.add(motionSetting);
        settings.add(motionWhenHurtSetting);
        settings.add(hurtTimeSetting);
        settings.add(chanceSetting);
        settings.add(resprintSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        Entity target = event.target;
        if (player == null || event.entityPlayer != player || !(target instanceof EntityLivingBase)) {
            return;
        }
        if (!target.isEntityAlive() || !player.isSprinting()) return;
        if (ThreadLocalRandom.current().nextDouble(100.0D) >= chanceSetting.getValue()) return;

        boolean hurt = player.hurtTime >= hurtTimeSetting.getLow()
                && player.hurtTime <= hurtTimeSetting.getHigh();
        double percent = hurt ? motionWhenHurtSetting.random() : motionSetting.random();
        double factor = Math.max(0.0D, Math.min(1.0D, percent / 100.0D));
        if (factor <= 1.0E-4D) return;

        // AttackEntityEvent is before vanilla's sprint slowdown. Let vanilla multiply by 0.6
        // and leave exactly factor * the pre-hit motion.
        player.motionX = player.motionX * factor / VANILLA_RETAIN;
        player.motionZ = player.motionZ * factor / VANILLA_RETAIN;

        // MoreKB deliberately stops sprint for a few ticks. Do not put it back underneath it.
        if (resprintSetting.getValue() && !moreKbEnabled()) {
            resprintPending = true;
        }
    }

    /**
     * Runs at the next tick start: vanilla clears the sprint flag after the attack event, so
     * re-sprinting from the event itself would be overwritten.
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !resprintPending) return;
        EntityPlayerSP player = mc.thePlayer;
        resprintPending = false;
        if (!isEnabled() || player == null || moreKbEnabled() || !canSprint(player)) return;
        player.setSprinting(true);
    }

    private boolean moreKbEnabled() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return false;
        Module moreKb = TwoCrit.INSTANCE.moduleManager.getModule("MoreKB");
        return moreKb != null && moreKb.isEnabled();
    }

    private boolean canSprint(EntityPlayerSP player) {
        if (player.movementInput == null) return false;
        if (player.movementInput.moveForward < SPRINT_FORWARD_THRESHOLD) return false;
        if (player.isUsingItem() || player.isSneaking() || player.isRiding()) return false;
        if (player.isCollidedHorizontally || player.isPotionActive(Potion.blindness)) return false;
        return player.getFoodStats().getFoodLevel() > 6 || player.capabilities.allowFlying;
    }

    @Override
    public String getTag() {
        long low = Math.round(motionSetting.getLow());
        long high = Math.round(motionSetting.getHigh());
        return low == high ? low + "%" : low + "-" + high + "%";
    }

    @Override
    public void onEnable() {
        resprintPending = false;
    }

    @Override
    public void onDisable() {
        resprintPending = false;
    }
}
