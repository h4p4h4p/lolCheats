package com.twocrit.module.scaffold;

import com.twocrit.gui.Theme;
import com.twocrit.module.Scaffold;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coolware's block display: the cell the current solve is aimed at, and every cell that was
 * placed recently fading out on the same timer.
 */
public final class ScaffoldRender {

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Scaffold module;
    private final Map<BlockPos, Long> previous = new ConcurrentHashMap<>();

    private volatile BlockPos target;
    private volatile int targetColour = 0xFFE39BF8;

    public ScaffoldRender(Scaffold module) {
        this.module = module;
        MinecraftForge.EVENT_BUS.register(this);
    }

    public void setTarget(BlockPos placedCell, int colour) {
        this.target = placedCell;
        this.targetColour = colour;
    }

    public void markPlaced(BlockPos placedCell) {
        previous.put(placedCell, System.currentTimeMillis());
    }

    public void clear() {
        target = null;
        previous.clear();
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!module.isEnabled()) return;
        ScaffoldSettings options = module.getOptions();
        boolean showPrevious = options.showPreviousBlocks.getValue();
        boolean showTarget = options.showTargetBlock.getValue();
        if (!showPrevious && !showTarget) return;
        if (mc.theWorld == null || mc.getRenderManager() == null) return;

        double viewX = mc.getRenderManager().viewerPosX;
        double viewY = mc.getRenderManager().viewerPosY;
        double viewZ = mc.getRenderManager().viewerPosZ;

        RenderUtil.GlState state = RenderUtil.saveGlState();
        try {
            GlStateManager.disableTexture2D();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            GlStateManager.disableLighting();
            GlStateManager.disableAlpha();
            GlStateManager.disableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.disableCull();
            GL11.glEnable(GL11.GL_LINE_SMOOTH);

            Tessellator tessellator = Tessellator.getInstance();
            if (showPrevious) drawPrevious(tessellator, viewX, viewY, viewZ,
                    options.previousBlocksTime());
            BlockPos aimed = target;
            if (showTarget && aimed != null) drawCell(tessellator, aimed, viewX, viewY, viewZ,
                    targetColour, 0.32F);
        } finally {
            RenderUtil.restoreGlState(state);
        }
    }

    private void drawPrevious(Tessellator tessellator, double viewX, double viewY, double viewZ,
                              long fadeTime) {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<BlockPos, Long>> iterator = previous.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, Long> entry = iterator.next();
            long age = now - entry.getValue();
            if (age > fadeTime) {
                iterator.remove();
                continue;
            }
            float opacity = 0.5F * (1.0F - (float) age / (float) Math.max(1L, fadeTime));
            drawCell(tessellator, entry.getKey(), viewX, viewY, viewZ, Theme.ACCENT, opacity);
        }
    }

    private void drawCell(Tessellator tessellator, BlockPos pos,
                          double viewX, double viewY, double viewZ, int colour, float opacity) {
        double x = pos.getX() - viewX;
        double y = pos.getY() - viewY;
        double z = pos.getZ() - viewZ;
        int r = (colour >> 16) & 0xFF;
        int g = (colour >> 8) & 0xFF;
        int b = colour & 0xFF;
        int a = Math.max(0, Math.min(255, Math.round(opacity * 255.0F)));
        RenderUtil.drawFilledBox(tessellator, x, y, z, x + 1.0D, y + 1.0D, z + 1.0D, r, g, b, a);
        RenderUtil.drawOutlinedBox(tessellator,
                new AxisAlignedBB(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D), r, g, b,
                Math.min(255, a + 70));
    }
}
