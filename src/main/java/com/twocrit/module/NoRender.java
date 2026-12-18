package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.Potion;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.client.event.RenderBlockOverlayEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Switches off screen effects that obscure the game.
 *
 * <p>Portal and helmet overlays are HUD elements Forge already wraps in cancellable events.
 * Fire, water and suffocation overlays come through {@link RenderBlockOverlayEvent}. Blindness
 * is not a texture at all: it is a dense black fog, so it is removed by cancelling the fog
 * density hook while the effect is active. Nausea is a shader rather than a camera or fog
 * effect in 1.8, so it is deliberately not listed here.</p>
 */
public class NoRender extends Module {

    private static final String OVERLAYS_GROUP = "Overlays";

    private final BooleanSetting portalSetting = new BooleanSetting("Portal", true);
    private final BooleanSetting helmetSetting = new BooleanSetting("Pumpkin", true);
    private final BooleanSetting fireSetting = new BooleanSetting("Fire", true);
    private final BooleanSetting waterSetting = new BooleanSetting("Water", true);
    private final BooleanSetting blockSetting = new BooleanSetting("Suffocation", true);
    private final BooleanSetting blindnessSetting = new BooleanSetting("Blindness", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    public NoRender() {
        super("NoRender", Category.VISUALS);
        portalSetting.setGroup(OVERLAYS_GROUP);
        helmetSetting.setGroup(OVERLAYS_GROUP);
        fireSetting.setGroup(OVERLAYS_GROUP);
        waterSetting.setGroup(OVERLAYS_GROUP);
        blockSetting.setGroup(OVERLAYS_GROUP);
        blindnessSetting.setGroup(OVERLAYS_GROUP);
        settings.add(portalSetting);
        settings.add(helmetSetting);
        settings.add(fireSetting);
        settings.add(waterSetting);
        settings.add(blockSetting);
        settings.add(blindnessSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onOverlayPre(RenderGameOverlayEvent.Pre event) {
        if (!isEnabled()) return;
        if (event.type == RenderGameOverlayEvent.ElementType.PORTAL) {
            if (portalSetting.getValue()) event.setCanceled(true);
        } else if (event.type == RenderGameOverlayEvent.ElementType.HELMET) {
            if (helmetSetting.getValue()) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBlockOverlay(RenderBlockOverlayEvent event) {
        if (!isEnabled()) return;
        switch (event.overlayType) {
            case FIRE:
                if (fireSetting.getValue()) event.setCanceled(true);
                break;
            case WATER:
                if (waterSetting.getValue()) event.setCanceled(true);
                break;
            case BLOCK:
                if (blockSetting.getValue()) event.setCanceled(true);
                break;
            default:
                break;
        }
    }

    /** Blindness draws a fog wall; a zero density lets the scene through unchanged. */
    @SubscribeEvent
    public void onFogDensity(EntityViewRenderEvent.FogDensity event) {
        if (!isEnabled() || !blindnessSetting.getValue()) return;
        EntityPlayer player = mc.thePlayer;
        if (player == null || !player.isPotionActive(Potion.blindness)) return;
        event.density = 0.0F;
        event.setCanceled(true);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
