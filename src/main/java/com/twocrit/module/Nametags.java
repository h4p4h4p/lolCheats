package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.Friends;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.List;
import java.util.Locale;

/**
 * Custom nametags above other players, drawn in the overlay pass.
 *
 * <p>Vanilla name tags are cancelled for other players while this module is on, so only one
 * tag is visible. The custom tag is anchored above the head in world space, so it follows the
 * player instead of sticking to the screen; the font shrinks a little with distance and
 * friends are named in green. Health is a thin bar under the name, and Distance appends the
 * current distance to the name row.</p>
 */
public class Nametags extends Module {

    private static final int BACKGROUND = 0xC0111318;
    private static final int DISTANCE_COLOR = 0xFFB0B0B0;
    private static final int HEALTH_BACKGROUND = 0x90000000;
    private static final int FRIEND_COLOR = 0xFF55FF55;

    private final SliderSetting scaleSetting = new SliderSetting("Scale", 1.0, 0.5, 2.0, 0.05);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 64, 16, 256, 1);
    private final BooleanSetting healthSetting = new BooleanSetting("Health", true);
    private final BooleanSetting distanceSetting = new BooleanSetting("Distance", true);
    private final BooleanSetting backgroundSetting = new BooleanSetting("Background", true);
    private final ColorSetting colorSetting = new ColorSetting("Color", 0xFFFFFFFF);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final float[] point = new float[2];
    /** Cached from the world pass because the overlay event carries no partial tick. */
    private float renderPartialTicks = 1.0F;

    public Nametags() {
        super("Nametags", Category.RENDER);
        settings.add(scaleSetting);
        settings.add(rangeSetting);
        settings.add(healthSetting);
        settings.add(distanceSetting);
        settings.add(backgroundSetting);
        settings.add(colorSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null) return;
        renderPartialTicks = event.partialTicks;
        EspRenderer.beginFrame(event);
    }

    /**
     * Vanilla name tags would be drawn under the custom ones, so drop them for other players
     * that are actually inside the custom tag's range. Beyond it the vanilla tag stays.
     */
    @SubscribeEvent
    public void onRenderLivingSpecial(RenderLivingEvent.Specials.Pre event) {
        if (!isEnabled() || mc.thePlayer == null) return;
        if (!(event.entity instanceof EntityPlayer)) return;
        EntityPlayer player = (EntityPlayer) event.entity;
        if (player == mc.thePlayer || AntiBot.isBot(player)) return;
        if (mc.thePlayer.getDistanceSqToEntity(player) > rangeSquared()) return;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;
        drawTags();
    }

    /** The squared render range, shared by the tag pass and the vanilla-tag hider. */
    private double rangeSquared() {
        double range = Math.max(16.0D, Math.min(256.0D, rangeSetting.getValue()));
        return range * range;
    }

    private void drawTags() {
        double rangeSq = rangeSquared();
        List<EntityPlayer> players = mc.theWorld.playerEntities;

        GuiFont.beginBatch();
        try {
            for (int i = 0; i < players.size(); i++) {
                EntityPlayer player = players.get(i);
                if (player == mc.thePlayer) continue;
                if (AntiBot.isBot(player)) continue;
                if (mc.thePlayer.getDistanceSqToEntity(player) > rangeSq) continue;

                double x = player.lastTickPosX
                        + (player.posX - player.lastTickPosX) * renderPartialTicks;
                double y = player.lastTickPosY
                        + (player.posY - player.lastTickPosY) * renderPartialTicks
                        + player.height + 0.45D;
                double z = player.lastTickPosZ
                        + (player.posZ - player.lastTickPosZ) * renderPartialTicks;
                if (!EspRenderer.projectPoint(x, y, z, point)) continue;

                drawTag(player);
            }
        } finally {
            GuiFont.endBatch();
        }
    }

    private void drawTag(EntityPlayer player) {
        boolean friend = Friends.isFriend(player);
        String name = player.getName();
        double distanceValue = mc.thePlayer.getDistanceToEntity(player);
        String distance = distanceSetting.getValue()
                ? String.format(Locale.ROOT, "%.1fm", distanceValue)
                : null;
        // Tags keep a readable size up close and shrink slightly instead of covering the screen.
        float distanceScale = (float) Math.max(0.7D,
                Math.min(1.2D, 1.35D - distanceValue / 96.0D));
        float scale = (float) scaleSetting.getValue() * distanceScale;

        float nameWidth = GuiFont.width(name, true);
        float distanceWidth = distance == null ? 0.0F : GuiFont.width(distance, false) + 4.0F;
        float contentWidth = Math.max(20.0F, nameWidth + distanceWidth);
        float padX = 4.0F;
        float padY = 2.0F;
        float barHeight = healthSetting.getValue() ? 2.0F : 0.0F;
        float barGap = healthSetting.getValue() ? 2.0F : 0.0F;
        float panelWidth = contentWidth + padX * 2.0F;
        float panelHeight = GuiFont.height() + padY * 2.0F + barHeight + barGap;

        float x = point[0] - panelWidth * scale * 0.5F;
        float y = point[1] - panelHeight * scale - 2.0F;

        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y, 0.0F);
            GlStateManager.scale(scale, scale, 1.0F);

            if (backgroundSetting.getValue()) {
                RenderUtil.drawRect(0.0F, 0.0F, panelWidth, panelHeight, BACKGROUND);
            }

            GuiFont.drawStringWithShadow(name, padX, padY,
                    friend ? FRIEND_COLOR : colorSetting.getValue(), true, 1.0F);
            if (distance != null) {
                GuiFont.drawStringWithShadow(distance, padX + nameWidth + 4.0F, padY + 1.0F,
                        DISTANCE_COLOR, false, 1.0F);
            }

            if (healthSetting.getValue()) {
                float health = Math.max(0.0F, player.getHealth());
                float maxHealth = Math.max(1.0F, player.getMaxHealth());
                float fraction = Math.max(0.0F, Math.min(1.0F, health / maxHealth));
                float barY = GuiFont.height() + padY + barGap;
                RenderUtil.drawRect(padX, barY, contentWidth, barHeight, HEALTH_BACKGROUND);
                RenderUtil.drawRect(padX, barY, contentWidth * fraction, barHeight,
                        RenderUtil.healthColor(fraction));
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
