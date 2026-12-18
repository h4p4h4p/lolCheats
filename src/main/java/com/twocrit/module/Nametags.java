package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.Friends;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Custom nametags above other players, drawn in the overlay pass.
 *
 * <p>Vanilla name tags are cancelled for other players while this module is on, so only one
 * tag is visible. The custom tag is anchored above the head in world space, so it follows the
 * player instead of sticking to the screen. It uses the player's display name and team colour,
 * and it keeps one world size like a vanilla tag, so it shrinks with distance. Health is a bar
 * with an optional HP or hearts value.
 * Armor and the held item can sit above the tag, and the background opacity is configurable.
 * Friends are named in green.</p>
 */
public class Nametags extends Module {

    private static final String HEALTH_TEXT_NONE = "None";
    private static final String HEALTH_TEXT_HP = "HP";
    private static final String HEALTH_TEXT_HEARTS = "Hearts";

    private static final int BACKGROUND_RGB = 0x111318;
    private static final int DISTANCE_COLOR = 0xFFB0B0B0;
    private static final int HEALTH_BACKGROUND = 0x90000000;
    private static final int ABSORPTION_COLOR = 0xFFFFB300;
    private static final int FRIEND_COLOR = 0xFF55FF55;
    private static final float ITEM_SIZE = 16.0F;

    private final SliderSetting scaleSetting = new SliderSetting("Scale", 1.0, 0.5, 2.0, 0.05);
    private final BooleanSetting autoScaleSetting =
            new BooleanSetting("Distance Scale", "Auto Scale", true);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 64, 16, 256, 1);
    private final BooleanSetting healthSetting = new BooleanSetting("Health", true);
    private final ModeSetting healthTextSetting = new ModeSetting("Health Text",
            new String[]{HEALTH_TEXT_NONE, HEALTH_TEXT_HP, HEALTH_TEXT_HEARTS}, 0);
    private final BooleanSetting distanceSetting = new BooleanSetting("Distance", true);
    private final BooleanSetting backgroundSetting = new BooleanSetting("Background", true);
    private final SliderSetting backgroundOpacitySetting =
            new SliderSetting("Background Opacity", 75, 0, 100, 1);
    private final BooleanSetting teamColorSetting = new BooleanSetting("Team Color", true);
    private final BooleanSetting armorSetting = new BooleanSetting("Armor", true);
    private final ColorSetting colorSetting = new ColorSetting("Color", 0xFFFFFFFF);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final float[] point = new float[2];
    /** Reused by each tag so the armor row does not allocate a list per player per frame. */
    private final List<ItemStack> equipment = new ArrayList<>(5);
    /** Cached from the world pass because the overlay event carries no partial tick. */
    private float renderPartialTicks = 1.0F;

    public Nametags() {
        super("Nametags", Category.VISUALS);
        // The opacity row only exists while the background is on, so the ClickGUI has to
        // rebuild its rows when the toggle changes.
        backgroundSetting.setLayoutAffecting(true);
        settings.add(scaleSetting);
        settings.add(autoScaleSetting);
        settings.add(rangeSetting);
        settings.add(healthSetting);
        settings.add(healthTextSetting);
        settings.add(distanceSetting);
        settings.add(backgroundSetting);
        settings.add(backgroundOpacitySetting);
        settings.add(teamColorSetting);
        settings.add(armorSetting);
        settings.add(colorSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == backgroundOpacitySetting) return backgroundSetting.getValue();
        return true;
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
     * that are actually inside the custom tag's range. Bots keep their vanilla tag because
     * AntiBot blacklists them from the custom tag.
     */
    @SubscribeEvent
    public void onRenderLivingSpecial(RenderLivingEvent.Specials.Pre event) {
        if (!isEnabled() || mc.thePlayer == null) return;
        if (!(event.entity instanceof EntityPlayer)) return;
        EntityPlayer player = (EntityPlayer) event.entity;
        if (player == mc.thePlayer) return;
        if (AntiBot.isBot(player)) return;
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
        String formattedName = player.getDisplayName() == null ? player.getName()
                : player.getDisplayName().getFormattedText();
        String name = EnumChatFormatting.getTextWithoutFormattingCodes(formattedName);
        if (name == null || name.trim().isEmpty()) name = player.getName();
        else name = name.trim();

        double distanceValue = mc.thePlayer.getDistanceToEntity(player);
        String distance = distanceSetting.getValue()
                ? String.format(Locale.ROOT, "%.1fm", distanceValue)
                : null;

        float health = Math.max(0.0F, player.getHealth());
        float maxHealth = Math.max(1.0F, player.getMaxHealth());
        float fraction = Math.max(0.0F, Math.min(1.0F, health / maxHealth));
        float absorption = Math.max(0.0F, player.getAbsorptionAmount());
        String healthMode = healthTextSetting.getValue();
        boolean hearts = HEALTH_TEXT_HEARTS.equals(healthMode);
        boolean showHealthText = HEALTH_TEXT_HP.equals(healthMode) || hearts;
        String healthValue = showHealthText
                ? oneDecimal(hearts ? health / 2.0F : health) : null;
        String absorptionValue = showHealthText && absorption > 0.0F
                ? "+" + oneDecimal(hearts ? absorption / 2.0F : absorption) : null;

        // A vanilla nametag has one world size, so it shrinks on screen as the player walks
        // away. Scale is the size at eight blocks; Distance Scale off keeps that size at every
        // distance. The clamps stop a tag next to the camera filling the screen and a far tag
        // becoming a single unreadable pixel.
        float distanceScale = autoScaleSetting.getValue()
                ? (float) Math.max(0.15D, Math.min(2.5D, 8.0D / Math.max(1.0D, distanceValue)))
                : 1.0F;
        float scale = (float) scaleSetting.getValue() * distanceScale;

        float nameWidth = GuiFont.width(name, false);
        float contentWidth = nameWidth;
        if (distance != null) contentWidth += 4.0F + GuiFont.width(distance, false);
        if (healthValue != null) {
            contentWidth += 4.0F + GuiFont.width(healthValue, false);
            if (absorptionValue != null) {
                contentWidth += 2.0F + GuiFont.width(absorptionValue, false);
            }
        }
        contentWidth = Math.max(20.0F, contentWidth);

        float padX = 4.0F;
        float padY = 2.0F;
        boolean showBar = healthSetting.getValue();
        float barHeight = showBar ? 2.0F : 0.0F;
        float barGap = showBar ? 2.0F : 0.0F;
        float panelWidth = contentWidth + padX * 2.0F;
        float panelHeight = GuiFont.height() + padY * 2.0F + barHeight + barGap;

        if (armorSetting.getValue()) collectEquipment(player);
        else equipment.clear();
        float itemRowHeight = equipment.isEmpty() ? 0.0F : ITEM_SIZE;
        float totalHeight = panelHeight + itemRowHeight;
        float topY = point[1] - totalHeight * scale - 2.0F;
        float panelX = point[0] - panelWidth * scale * 0.5F;
        float panelY = topY + itemRowHeight * scale;

        if (!equipment.isEmpty()) {
            drawItems(equipment, point[0] - equipment.size() * ITEM_SIZE * scale * 0.5F,
                    topY, scale);
        }

        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(panelX, panelY, 0.0F);
            GlStateManager.scale(scale, scale, 1.0F);

            int background = 0;
            if (backgroundSetting.getValue()) {
                int alpha = (int) Math.round(backgroundOpacitySetting.getValue() * 2.55D);
                if (alpha > 0) background = (alpha << 24) | BACKGROUND_RGB;
            }
            if (background != 0) {
                RenderUtil.drawRect(0.0F, 0.0F, panelWidth, panelHeight, background);
            }

            int nameColor = friend ? FRIEND_COLOR
                    : teamColorSetting.getValue()
                    ? teamColor(formattedName, colorSetting.getValue())
                    : colorSetting.getValue();
            drawText(name, padX, padY, nameColor);

            float textX = padX + nameWidth;
            if (distance != null) {
                textX += 4.0F;
                drawText(distance, textX, padY + 1.0F, DISTANCE_COLOR);
                textX += GuiFont.width(distance, false);
            }
            if (healthValue != null) {
                textX += 4.0F;
                drawText(healthValue, textX, padY + 1.0F,
                        RenderUtil.healthColor(fraction));
                textX += GuiFont.width(healthValue, false);
                if (absorptionValue != null) {
                    textX += 2.0F;
                    drawText(absorptionValue, textX, padY + 1.0F,
                            ABSORPTION_COLOR);
                }
            }

            if (showBar) {
                float barY = GuiFont.height() + padY + barGap;
                RenderUtil.drawRect(padX, barY, contentWidth, barHeight, HEALTH_BACKGROUND);
                float healthWidth = contentWidth * fraction;
                RenderUtil.drawRect(padX, barY, healthWidth, barHeight,
                        RenderUtil.healthColor(fraction));
                if (absorption > 0.0F) {
                    float absorptionFraction = Math.min(1.0F - fraction,
                            absorption / maxHealth);
                    if (absorptionFraction > 0.0F) {
                        RenderUtil.drawRect(padX + healthWidth, barY,
                                contentWidth * absorptionFraction, barHeight, ABSORPTION_COLOR);
                    }
                }
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }

    /** The held item first, then helmet, chestplate, leggings and boots. */
    private void collectEquipment(EntityPlayer player) {
        equipment.clear();
        ItemStack held = player.getHeldItem();
        if (held != null) equipment.add(held);
        ItemStack[] armor = player.inventory.armorInventory;
        if (armor == null) return;
        for (int i = 3; i >= 0; i--) {
            if (armor[i] != null) equipment.add(armor[i]);
        }
    }

    /** Draws the item row above the tag, with vanilla count and durability overlays. */
    private void drawItems(List<ItemStack> items, float x, float y, float scale) {
        RenderUtil.GlState state = RenderUtil.saveGlState();
        try {
            GlStateManager.enableDepth();
            RenderHelper.enableGUIStandardItemLighting();
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(x, y, 0.0F);
                GlStateManager.scale(scale, scale, 1.0F);
                for (int i = 0; i < items.size(); i++) {
                    ItemStack stack = items.get(i);
                    int px = i * (int) ITEM_SIZE;
                    mc.getRenderItem().renderItemAndEffectIntoGUI(stack, px, 0);
                    mc.getRenderItem().renderItemOverlayIntoGUI(
                            mc.fontRendererObj, stack, px, 0, null);
                }
            } finally {
                GlStateManager.popMatrix();
            }
        } finally {
            RenderHelper.disableStandardItemLighting();
            RenderUtil.restoreGlState(state);
        }
    }

    /** Draws one flat text run; no shadow or bold pass means no second copy. */
    private static void drawText(String text, float x, float y, int color) {
        GuiFont.drawString(text, x, y, color, false, 1.0F);
    }

    /** The first real colour code in the display name, or the configured fallback. */
    private static int teamColor(String formattedName, int fallback) {
        if (formattedName == null) return fallback;
        for (int i = 0; i + 1 < formattedName.length(); i++) {
            if (formattedName.charAt(i) != '\u00a7') continue;
            int color = colorForCode(Character.toLowerCase(formattedName.charAt(i + 1)));
            if (color != 0) return color;
        }
        return fallback;
    }

    private static int colorForCode(char code) {
        switch (code) {
            case '0': return 0xFF000000;
            case '1': return 0xFF0000AA;
            case '2': return 0xFF00AA00;
            case '3': return 0xFF00AAAA;
            case '4': return 0xFFAA0000;
            case '5': return 0xFFAA00AA;
            case '6': return 0xFFFFAA00;
            case '7': return 0xFFAAAAAA;
            case '8': return 0xFF555555;
            case '9': return 0xFF5555FF;
            case 'a': return 0xFF55FF55;
            case 'b': return 0xFF55FFFF;
            case 'c': return 0xFFFF5555;
            case 'd': return 0xFFFF55FF;
            case 'e': return 0xFFFFFF55;
            case 'f': return 0xFFFFFFFF;
            default: return 0;
        }
    }

    /** Whole numbers stay short; fractions keep one decimal place. */
    private static String oneDecimal(float value) {
        int whole = (int) value;
        if (value == whole) return Integer.toString(whole);
        return String.format(Locale.ROOT, "%.1f", value);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
