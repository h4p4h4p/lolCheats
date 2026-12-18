package com.twocrit.module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

/**
 * Draws player models at full brightness without changing the world around them.
 *
 * <p>Vanilla sets the lightmap coordinates for every entity just before it calls the entity
 * renderer. The old hook ran too early and its white coordinates were replaced, so the skin
 * stayed dark. This hook runs inside the living renderer, after those coordinates are set and
 * immediately before the model is drawn. It turns the lightmap unit off, points its coordinates
 * at the white daylight texel and turns OpenGL lighting off, the same end state as Brutality's
 * {@code RenderPlayer} patch. The model, armor and held item then use the plain texture; the
 * blocks, mobs and the rest of the world keep their normal lighting.</p>
 *
 * <p>The lightmap enabled flag and the lighting state are put back after the player. The
 * lightmap matrix and texture are the vanilla ones, because {@link
 * net.minecraft.client.renderer.EntityRenderer#enableLightmap()} restores them. If a render
 * ends without its Post hook, the next player render or disabling the module also restores the
 * saved state, so the world cannot stay dark.</p>
 */
public class BrightPlayers extends Module {

    private final Minecraft mc = Minecraft.getMinecraft();

    private boolean overriding;
    private boolean lightmapWasEnabled;
    private boolean lightingWasEnabled;

    public BrightPlayers() {
        super("BrightPlayers", Category.VISUALS);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onRenderLivingPre(RenderLivingEvent.Pre event) {
        if (!isEnabled() || !(event.entity instanceof EntityPlayer)) return;

        // Heal a previous render that never reached its Post hook before saving this one.
        restore();

        lightmapWasEnabled = isLightmapEnabled();
        lightingWasEnabled = GL11.glIsEnabled(GL11.GL_LIGHTING);
        overriding = true;

        // Brutality's RenderPlayer patch turns lighting off. The lightmap unit is also turned
        // off here so a later coordinate write cannot put the dark lightmap back on the skin.
        // The white coordinates remain as a fallback for a layer that re-enables the unit.
        mc.entityRenderer.disableLightmap();
        GlStateManager.disableLighting();
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
    }

    @SubscribeEvent
    public void onRenderLivingPost(RenderLivingEvent.Post event) {
        restore();
    }

    /** Puts the saved lightmap and lighting state back, once. */
    private void restore() {
        if (!overriding) return;
        overriding = false;

        if (lightingWasEnabled) {
            GlStateManager.enableLighting();
        } else {
            GlStateManager.disableLighting();
        }
        if (lightmapWasEnabled) {
            mc.entityRenderer.enableLightmap();
        } else {
            mc.entityRenderer.disableLightmap();
        }
    }

    /** Reads the lightmap unit without leaving it selected as the active texture. */
    private static boolean isLightmapEnabled() {
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        boolean enabled = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        return enabled;
    }

    @Override
    public void onEnable() {
        overriding = false;
    }

    @Override
    public void onDisable() {
        restore();
    }
}
