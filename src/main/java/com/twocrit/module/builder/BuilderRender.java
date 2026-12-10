package com.twocrit.module.builder;

import com.twocrit.module.Builder;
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

/**
 * Draws the cells a Builder feature is still working on.
 *
 * <p>Completed cells fade out of the plan as they are placed, so the overlay only ever shows
 * work that is left. Bed Defense uses the material's colour, which makes a mixed
 * obsidian/glass/wood layout readable at a glance.</p>
 */
public final class BuilderRender {

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Builder module;

    public BuilderRender(Builder module) {
        this.module = module;
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!module.isEnabled() || !module.renderVisuals()) return;
        BuildTarget target = module.placer().target();
        if (target == null || !target.render) return;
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
        for (BuilderBlockFilter filter : target.positions) {
            if (filter.completed) continue;
            BlockPos pos = filter.position;
            int[] color = color(filter);
            double x = pos.getX() - viewX;
            double y = pos.getY() - viewY;
            double z = pos.getZ() - viewZ;
            RenderUtil.drawFilledBox(tessellator, x, y, z, x + 1.0D, y + 1.0D, z + 1.0D,
                    color[0], color[1], color[2], 55);
            RenderUtil.drawOutlinedBox(tessellator,
                    new AxisAlignedBB(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D),
                    color[0], color[1], color[2], 155);
        }

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GlStateManager.enableCull();
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
    }

    private int[] color(BuilderBlockFilter filter) {
        if (filter.type == null) return new int[]{0x58, 0xB8, 0xFF};
        switch (filter.type) {
            case OBSIDIAN:
                return new int[]{0x70, 0x50, 0xA8};
            case END_STONE:
                return new int[]{0xE0, 0xE2, 0xA8};
            case GLASS:
                return new int[]{0x8C, 0xD8, 0xE8};
            case WOOD:
                return new int[]{0xB8, 0x88, 0x58};
            case WOOL:
                return new int[]{0xF0, 0xF0, 0xF0};
            case CLAY:
                return new int[]{0xA8, 0xA8, 0xB8};
            default:
                return new int[]{0x58, 0xB8, 0xFF};
        }
    }
}
