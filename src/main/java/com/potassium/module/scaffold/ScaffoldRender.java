package com.potassium.module.scaffold;

import com.potassium.module.Scaffold;
import com.potassium.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

/**
 * OpenAdjust's block placement render: the cell the last block went into, and the block that
 * was clicked to place it, each drawn as a filled unit cube with an outline. Split out of
 * {@link Scaffold} so the module only records the two anchors and the drawing lives here.
 */
public final class ScaffoldRender {

    private static final int PLACED_COLOR = 0x3CC87820;
    private static final int CLICKED_COLOR = 0x3C0ADC20;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Scaffold module;

    /** The cell the last block was placed into. */
    private BlockPos placedBlock;
    /** The block that was clicked to place it. */
    private BlockPos clickedBlock;

    public ScaffoldRender(Scaffold module) {
        this.module = module;
        MinecraftForge.EVENT_BUS.register(this);
    }

    /** Records the placement the render should show, called on the tick that placed it. */
    public void setAnchors(BlockPos placed, BlockPos clicked) {
        placedBlock = placed;
        clickedBlock = clicked;
    }

    public void clear() {
        placedBlock = null;
        clickedBlock = null;
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!module.isEnabled() || !module.getOptions().isBlockPlacements()) return;
        if (placedBlock == null || clickedBlock == null) return;
        if (mc.theWorld == null || mc.getRenderManager() == null) return;

        double viewX = mc.getRenderManager().viewerPosX;
        double viewY = mc.getRenderManager().viewerPosY;
        double viewZ = mc.getRenderManager().viewerPosZ;

        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableDepth();
        GlStateManager.disableCull();
        GL11.glEnable(GL11.GL_LINE_SMOOTH);

        Tessellator tessellator = Tessellator.getInstance();
        drawCell(tessellator, placedBlock, viewX, viewY, viewZ, PLACED_COLOR);
        drawCell(tessellator, clickedBlock, viewX, viewY, viewZ, CLICKED_COLOR);

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GlStateManager.enableCull();
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
    }

    private void drawCell(Tessellator tessellator, BlockPos pos,
                          double viewX, double viewY, double viewZ, int color) {
        double x = pos.getX() - viewX;
        double y = pos.getY() - viewY;
        double z = pos.getZ() - viewZ;
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int a = (color >>> 24) & 0xFF;
        RenderUtil.drawFilledBox(tessellator, x, y, z, x + 1.0D, y + 1.0D, z + 1.0D, r, g, b, a);
        RenderUtil.drawOutlinedBox(tessellator,
                new AxisAlignedBB(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D), r, g, b, a);
    }
}
