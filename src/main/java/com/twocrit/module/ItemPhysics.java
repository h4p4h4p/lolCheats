package com.twocrit.module;

import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.Random;

/**
 * Lays dropped items flat and spins them while they fall, like the item-physics mods, instead
 * of the vanilla standing, bobbing item.
 *
 * <p>The renderer is swapped in the render manager's entity map, so it runs in vanilla's own
 * entity pass and keeps the light, shadow and depth state the world is drawn with. That also
 * avoids a coremod: Forge 1.8.9 has no cancellable EntityItem render event. The vanilla renderer
 * is captured on enable and put back on disable, and a renderer that is not ours is never
 * overwritten when the module is switched off.</p>
 */
public class ItemPhysics extends Module {

    private static final Random RANDOM = new Random();

    private final SliderSetting rotationSpeedSetting =
            new SliderSetting("Rotation Speed", 1.5, 1.0, 3.0, 0.5);
    private final Minecraft mc = Minecraft.getMinecraft();

    private Render<EntityItem> previousRenderer;

    public ItemPhysics() {
        super("ItemPhysics", Category.VISUALS);
        settings.add(rotationSpeedSetting);
    }

    @Override
    public void onEnable() {
        RenderManager manager = mc.getRenderManager();
        if (manager == null) return;
        Render<EntityItem> current = renderer(manager);
        // Nothing to capture means the item renderer is not registered yet; leaving the map
        // alone is safer than installing a renderer we could not restore later.
        if (current == null || current instanceof PhysicsRenderer) return;
        previousRenderer = current;
        manager.entityRenderMap.put(EntityItem.class, new PhysicsRenderer(manager));
    }

    @Override
    public void onDisable() {
        RenderManager manager = mc.getRenderManager();
        if (manager == null) return;
        if (renderer(manager) instanceof PhysicsRenderer) {
            if (previousRenderer != null) {
                manager.entityRenderMap.put(EntityItem.class, previousRenderer);
            } else {
                manager.entityRenderMap.remove(EntityItem.class);
            }
        }
        previousRenderer = null;
    }

    @SuppressWarnings("unchecked")
    private static Render<EntityItem> renderer(RenderManager manager) {
        return (Render<EntityItem>) (Render<? extends Entity>) manager.entityRenderMap
                .get(EntityItem.class);
    }

    /**
     * The replacement renderer. It keeps vanilla's shadow size and name tag pass, and only
     * replaces the item model drawing.
     */
    private final class PhysicsRenderer extends Render<EntityItem> {

        private PhysicsRenderer(RenderManager manager) {
            super(manager);
            shadowSize = 0.15F;
            shadowOpaque = 0.75F;
        }

        @Override
        public void doRender(EntityItem item, double x, double y, double z, float entityYaw,
                             float partialTicks) {
            drawItem(item, x, y, z);
            super.doRender(item, x, y, z, entityYaw, partialTicks);
        }

        @Override
        protected ResourceLocation getEntityTexture(EntityItem entity) {
            return TextureMap.locationBlocksTexture;
        }
    }

    private void drawItem(EntityItem item, double x, double y, double z) {
        ItemStack stack = item.getEntityItem();
        if (stack == null || stack.getItem() == null) return;

        // Items with the same item and metadata use the same spread offsets every frame
        // instead of jittering as they are redrawn.
        RANDOM.setSeed(Item.getIdFromItem(stack.getItem()) + stack.getMetadata());

        ITextureObject texture = mc.getTextureManager().getTexture(TextureMap.locationBlocksTexture);
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        if (texture != null) texture.setBlurMipmap(false, false);

        IBakedModel model = mc.getRenderItem().getItemModelMesher().getItemModel(stack);
        boolean gui3d = model.isGui3d();
        int count = stack.stackSize >= 49 ? 5 : stack.stackSize >= 33 ? 4
                : stack.stackSize >= 17 ? 3 : stack.stackSize >= 2 ? 2 : 1;

        GlStateManager.enableRescaleNormal();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
        GlStateManager.enableBlend();
        RenderHelper.enableStandardItemLighting();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate((float) x, (float) y, (float) z);
            if (gui3d) GlStateManager.scale(0.5F, 0.5F, 0.5F);
            // The quarter turn lays the model on its back; the yaw keeps its heading and the
            // pitch is the physics spin while it is in the air.
            GlStateManager.rotate(90.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate(item.rotationYaw, 0.0F, 0.0F, 1.0F);
            GlStateManager.translate(0.0F, 0.0F, gui3d ? -0.08F : -0.04F);

            float speed = (float) rotationSpeedSetting.getValue();
            if (gui3d) {
                if (!item.onGround) item.rotationPitch += speed;
            } else if (item.worldObj != null) {
                if (item.onGround) item.rotationPitch = 0.0F;
                else item.rotationPitch += speed;
            }
            GlStateManager.rotate(item.rotationPitch, 1.0F, 0.0F, 0.0F);

            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            for (int i = 0; i < count; i++) {
                GlStateManager.pushMatrix();
                try {
                    if (i > 0 && gui3d) {
                        GlStateManager.translate((RANDOM.nextFloat() * 2.0F - 1.0F) * 0.15F,
                                (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.15F,
                                (RANDOM.nextFloat() * 2.0F - 1.0F) * 0.15F);
                    }
                    model.getItemCameraTransforms().applyTransform(
                            ItemCameraTransforms.TransformType.GROUND);
                    mc.getRenderItem().renderItem(stack, model);
                } finally {
                    GlStateManager.popMatrix();
                }
                // Flat models stack along their local depth; 3D models are spread randomly.
                if (!gui3d) GlStateManager.translate(0.0F, 0.0F, 0.05375F);
            }
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.disableRescaleNormal();
            GlStateManager.disableBlend();
            mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
            if (texture != null) texture.restoreLastBlurMipmap();
        }
    }
}
