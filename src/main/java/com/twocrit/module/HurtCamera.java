package com.twocrit.module;

import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.MathHelper;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Replaces vanilla's hurt-camera tilt with a configurable one.
 *
 * <p>Vanilla builds the tilt from {@code hurtTime} and {@code attackedAtYaw}. The module takes
 * the counter out for the frame so vanilla emits nothing, tracks the hit on the client tick,
 * and applies its own tilt at {@code CameraSetup}. Strength 1 suppresses the tilt entirely;
 * lower values leave a fraction of it, and Speed controls how quickly it recovers.</p>
 */
public class HurtCamera extends Module {

    private final SliderSetting strengthSetting =
            new SliderSetting("Strength", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting speedSetting =
            new SliderSetting("Speed", 1.0D, 0.5D, 2.0D, 0.05D);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Partial tick of the frame, captured at {@code RenderTickEvent.START}. */
    private float partialTicks;
    /** {@code hurtTime} taken out for the frame, or -1 while vanilla's effect is untouched. */
    private int savedHurtTime = -1;
    /** 0 at the hit, 1 once the shake has finished. */
    private float hurtProgress = 1.0F;
    /** {@code maxHurtTime} of the hit; the animation's base duration in ticks. */
    private int hurtDuration = 10;
    /** {@code attackedAtYaw} of the hit, the direction vanilla tilts around. */
    private float hurtYaw;
    /** Last hurt time seen on the client tick, so a new hit can be told from the countdown. */
    private int lastHurtTime;

    public HurtCamera() {
        super("HurtCamera", Category.RENDER);
        settings.add(strengthSetting);
        settings.add(speedSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        tickHurtCamera();
    }

    private void tickHurtCamera() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            hurtProgress = 1.0F;
            lastHurtTime = 0;
            return;
        }
        if (!isEnabled()) {
            lastHurtTime = player.hurtTime;
            return;
        }
        if (player.hurtTime > lastHurtTime) {
            // A hit resets hurtTime to maxHurtTime. When the module is switched on in the
            // middle of one, pick the animation up where vanilla's already is.
            hurtDuration = Math.max(1, player.maxHurtTime);
            hurtYaw = player.attackedAtYaw;
            hurtProgress = 1.0F - Math.min(1.0F, player.hurtTime / (float) hurtDuration);
        } else if (hurtProgress < 1.0F) {
            hurtProgress = Math.min(1.0F,
                    hurtProgress + (float) speedSetting.getValue() / hurtDuration);
        }
        lastHurtTime = player.hurtTime;
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            partialTicks = event.renderTickTime;
            if (isEnabled()) suppressHurtTime();
            return;
        }
        restoreHurtTime();
    }

    /** Takes vanilla's hurt camera out of this frame; the tick loop still counts the field down. */
    private void suppressHurtTime() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || player.hurtTime <= 0 || savedHurtTime >= 0) return;
        savedHurtTime = player.hurtTime;
        player.hurtTime = 0;
    }

    private void restoreHurtTime() {
        if (savedHurtTime < 0) return;
        EntityPlayerSP player = mc.thePlayer;
        // Leave a value alone if something else changed it while the frame was being drawn.
        if (player != null && player.hurtTime == 0) player.hurtTime = savedHurtTime;
        savedHurtTime = -1;
    }

    @SubscribeEvent
    public void onCameraSetupHurt(EntityViewRenderEvent.CameraSetup event) {
        if (!isEnabled() || mc.getRenderViewEntity() != mc.thePlayer) return;
        float remaining = 1.0F - (float) strengthSetting.getValue();
        if (remaining <= 0.0F || hurtProgress >= 1.0F) return;

        float speed = (float) speedSetting.getValue();
        float progress = Math.min(1.0F, hurtProgress + partialTicks * speed / hurtDuration);
        float phase = 1.0F - progress;
        float tilt = MathHelper.sin(phase * phase * phase * phase * (float) Math.PI)
                * 14.0F * remaining;
        if (tilt == 0.0F) return;

        GlStateManager.rotate(-hurtYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-tilt, 0.0F, 0.0F, 1.0F);
        GlStateManager.rotate(hurtYaw, 0.0F, 1.0F, 0.0F);
    }

    @Override
    public void onEnable() {
        // Let the next tick treat a hurt that is already in progress as a new one.
        lastHurtTime = 0;
        hurtProgress = 1.0F;
    }

    @Override
    public void onDisable() {
        restoreHurtTime();
        hurtProgress = 1.0F;
        lastHurtTime = 0;
    }
}
