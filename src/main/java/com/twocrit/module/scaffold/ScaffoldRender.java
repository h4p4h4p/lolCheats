package com.twocrit.module.scaffold;

import com.twocrit.module.Scaffold;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Moon ScaffoldWalk's render hook for Scaffold.
 *
 * <p>The source overrides {@code RendererLivingEntity}'s yaw and pitch getters while Scaffold
 * is enabled, so the model looks where the server is being told the player looks while the
 * camera stays free. Forge exposes the same point as {@link RenderPlayerEvent.Pre}: the model
 * angles are saved, the scaffold aim is written, and {@code Post} puts them back before any
 * other renderer sees them.</p>
 *
 * <p>There are no block boxes in Moon's ScaffoldWalk. The only visual state it has is the
 * block counter, which stays in this client's movable {@code ScaffoldBlocksHudElement}.</p>
 */
public final class ScaffoldRender {

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Scaffold module;

    private float savedYawHead;
    private float savedPrevYawHead;
    private float savedRenderYawOffset;
    private float savedPrevRenderYawOffset;
    private float savedPitch;
    private float savedPrevPitch;
    private boolean overriding;

    public ScaffoldRender(Scaffold module) {
        this.module = module;
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        if (!module.isEnabled() || !Scaffold.isRenderingAim()) return;
        EntityPlayer player = event.entityPlayer;
        if (player != mc.thePlayer || !(player instanceof EntityPlayerSP)) return;

        savedYawHead = player.rotationYawHead;
        savedPrevYawHead = player.prevRotationYawHead;
        savedRenderYawOffset = player.renderYawOffset;
        savedPrevRenderYawOffset = player.prevRenderYawOffset;
        savedPitch = player.rotationPitch;
        savedPrevPitch = player.prevRotationPitch;

        float partialTicks = renderPartialTicks();
        float yaw = module.renderYaw(partialTicks);
        float pitch = module.renderPitch(partialTicks);
        player.rotationYawHead = yaw;
        player.prevRotationYawHead = yaw;
        player.renderYawOffset = yaw;
        player.prevRenderYawOffset = yaw;
        player.rotationPitch = pitch;
        player.prevRotationPitch = pitch;
        overriding = true;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (!overriding || event.entityPlayer != mc.thePlayer) return;
        overriding = false;
        EntityPlayer player = event.entityPlayer;
        player.rotationYawHead = savedYawHead;
        player.prevRotationYawHead = savedPrevYawHead;
        player.renderYawOffset = savedRenderYawOffset;
        player.prevRenderYawOffset = savedPrevRenderYawOffset;
        player.rotationPitch = savedPitch;
        player.prevRotationPitch = savedPrevPitch;
    }

    private static float renderPartialTicks() {
        return com.twocrit.util.TimerArbiter.renderPartialTicks();
    }
}
