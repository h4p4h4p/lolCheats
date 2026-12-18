package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.GuiFont;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Boxes around dropped items, with the item's name and stack size above the box.
 *
 * <p>Brutality's ItemESP walks the world's item entities, draws a coloured box round each one
 * and prints the stack size. The same box and label are used here on the client's shared ESP
 * renderer, so the geometry and the projection match the other ESP modules. The label is
 * drawn in the overlay pass, which keeps it readable at any distance and at any window size.</p>
 */
public class ItemESP extends Module {

    private static final int MAX_LABELS = 128;
    private static final int FILL_ALPHA = 45;
    private static final double BOX_PADDING = 0.12D;

    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 48.0D, 8.0D, 128.0D, 1.0D);
    private final ColorSetting colorSetting = new ColorSetting("Color", 0xFF55FFFF);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", true);
    private final BooleanSetting fillSetting = new BooleanSetting("Fill", true);
    private final BooleanSetting nameSetting = new BooleanSetting("Name", true);
    private final BooleanSetting countSetting = new BooleanSetting("Count", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final float[] point = new float[2];
    /** Cached from the world pass because the overlay event carries no partial tick. */
    private float renderPartialTicks = 1.0F;

    public ItemESP() {
        super("ItemESP", Category.VISUALS);
        settings.add(rangeSetting);
        settings.add(colorSetting);
        settings.add(throughWallsSetting);
        settings.add(fillSetting);
        settings.add(nameSetting);
        settings.add(countSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;
        renderPartialTicks = event.partialTicks;
        EspRenderer.beginFrame(event);

        boolean throughWalls = throughWallsSetting.getValue();
        int color = colorSetting.getValue();
        int fillAlpha = fillSetting.getValue() ? FILL_ALPHA : 0;

        EspRenderer.beginWorldBatch(throughWalls);
        try {
            for (Entity entity : mc.theWorld.loadedEntityList) {
                if (!(entity instanceof EntityItem) || !inRange(entity)) continue;
                AxisAlignedBB box = itemBox((EntityItem) entity).expand(
                        BOX_PADDING, BOX_PADDING, BOX_PADDING);
                EspRenderer.renderWorldBox(box, EspRenderer.MODE_3D, color, throughWalls,
                        false, fillAlpha);
            }
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;
        if (!nameSetting.getValue() && !countSetting.getValue()) return;

        GuiFont.beginBatch();
        try {
            int labels = 0;
            for (Entity entity : mc.theWorld.loadedEntityList) {
                if (labels >= MAX_LABELS) break;
                if (!(entity instanceof EntityItem) || !inRange(entity)) continue;

                EntityItem item = (EntityItem) entity;
                String label = label(item);
                if (label.isEmpty()) continue;

                AxisAlignedBB box = itemBox(item);
                if (!EspRenderer.projectPoint(box.maxX - (box.maxX - box.minX) * 0.5D,
                        box.maxY + 0.2D, box.minZ + (box.maxZ - box.minZ) * 0.5D, point)) {
                    continue;
                }
                float x = point[0] - GuiFont.width(label, false) * 0.5F;
                float y = point[1] - GuiFont.height() - 2.0F;
                GuiFont.drawStringWithShadow(label, x, y, 0xFFFFFFFF, false, 1.0F);
                labels++;
            }
        } finally {
            GuiFont.endBatch();
        }
    }

    /** The item's own display name without colour codes, and its stack size when it is > 1. */
    private String label(EntityItem item) {
        ItemStack stack = item.getEntityItem();
        if (stack == null) return "";

        String label = "";
        if (nameSetting.getValue()) {
            String name = stack.getDisplayName();
            name = name == null ? "" : EnumChatFormatting.getTextWithoutFormattingCodes(name);
            label = name == null ? "" : name.trim();
        }
        if (countSetting.getValue() && stack.stackSize > 1) {
            label = label.isEmpty() ? "x" + stack.stackSize : label + " x" + stack.stackSize;
        }
        return label;
    }

    /** The item's box at the position it is drawn at this frame. */
    private AxisAlignedBB itemBox(EntityItem item) {
        AxisAlignedBB box = item.getEntityBoundingBox();
        double dx = item.lastTickPosX + (item.posX - item.lastTickPosX) * renderPartialTicks
                - item.posX;
        double dy = item.lastTickPosY + (item.posY - item.lastTickPosY) * renderPartialTicks
                - item.posY;
        double dz = item.lastTickPosZ + (item.posZ - item.lastTickPosZ) * renderPartialTicks
                - item.posZ;
        return box.offset(dx, dy, dz);
    }

    private boolean inRange(Entity entity) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return false;
        double range = Math.max(8.0D, Math.min(128.0D, rangeSetting.getValue()));
        return player.getDistanceSqToEntity(entity) <= range * range;
    }

    @Override
    public void onEnable() {
        renderPartialTicks = 1.0F;
    }

    @Override
    public void onDisable() {
        renderPartialTicks = 1.0F;
    }
}
