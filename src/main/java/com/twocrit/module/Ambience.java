package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

/**
 * Neverlose-style sky ambience: the horizon fog blended toward the chosen sky colour and a
 * soft colour gradient over the top of the screen.
 *
 * <p>The fog blend carries the colour to the horizon; the gradient carries it into the sky
 * dome itself, whose vertex colour is chosen inside RenderGlobal and is not reachable through
 * a Forge event.</p>
 */
public class Ambience extends Module {

    private static final String SKY_GROUP = "Sky";

    private final ColorSetting skyColorSetting = new ColorSetting("Sky Color", 0xFF4D8CFF);
    private final SliderSetting skyStrengthSetting =
            new SliderSetting("Sky Strength", 50, 0, 100, 5);
    private final BooleanSetting skyOverlaySetting = new BooleanSetting("Sky Overlay", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    public Ambience() {
        super("Ambience", Category.RENDER);
        skyColorSetting.setGroup(SKY_GROUP);
        skyStrengthSetting.setGroup(SKY_GROUP);
        skyOverlaySetting.setGroup(SKY_GROUP);
        settings.add(skyColorSetting);
        settings.add(skyStrengthSetting);
        settings.add(skyOverlaySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /** The sky colour blends into the horizon fog, so the distance matches the dome. */
    @SubscribeEvent
    public void onFogColors(EntityViewRenderEvent.FogColors event) {
        if (!isEnabled() || mc.thePlayer == null) return;
        float strength = (float) (skyStrengthSetting.getValue() / 100.0D) * 0.9F;
        if (strength <= 0.0F) return;
        int color = skyColorSetting.getValue();
        event.red = lerp(event.red, ((color >> 16) & 0xFF) / 255.0F, strength);
        event.green = lerp(event.green, ((color >> 8) & 0xFF) / 255.0F, strength);
        event.blue = lerp(event.blue, (color & 0xFF) / 255.0F, strength);
    }

    @SubscribeEvent
    public void onOverlayPre(RenderGameOverlayEvent.Pre event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;
        if (mc.gameSettings.hideGUI) return;

        int skyStrength = (int) Math.round(skyStrengthSetting.getValue());
        if (!skyOverlaySetting.getValue() || skyStrength <= 0) return;

        ScaledResolution resolution = new ScaledResolution(mc);
        float width = resolution.getScaledWidth();
        float height = resolution.getScaledHeight();
        drawSkyGradient(width, height, skyColorSetting.getValue(),
                skyStrength / 100.0F * 0.36F);
    }

    /** Colour at the top of the screen fading to transparent a little over halfway down. */
    private static void drawSkyGradient(float width, float height, int color, float alpha) {
        float red = ((color >> 16) & 0xFF) / 255.0F;
        float green = ((color >> 8) & 0xFF) / 255.0F;
        float blue = (color & 0xFF) / 255.0F;
        float bottom = height * 0.55F;

        RenderUtil.GlState state = RenderUtil.saveGlState();
        try {
            GlStateManager.enableBlend();
            GlStateManager.disableTexture2D();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,
                    GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);

            Tessellator tessellator = Tessellator.getInstance();
            WorldRenderer wr = tessellator.getWorldRenderer();
            wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            wr.pos(0.0D, bottom, 0.0D).color(red, green, blue, 0.0F).endVertex();
            wr.pos(width, bottom, 0.0D).color(red, green, blue, 0.0F).endVertex();
            wr.pos(width, 0.0D, 0.0D).color(red, green, blue, alpha).endVertex();
            wr.pos(0.0D, 0.0D, 0.0D).color(red, green, blue, alpha).endVertex();
            tessellator.draw();
        } finally {
            RenderUtil.restoreGlState(state);
        }
    }

    private static float lerp(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
