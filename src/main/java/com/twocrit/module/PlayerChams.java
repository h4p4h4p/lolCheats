package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ChamsRenderer;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import java.lang.reflect.Field;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;

import java.awt.Color;

/**
 * Radium's Chams as its own Visuals module, moved out of PlayerESP.
 *
 * <p>Other players are drawn in two passes. The occluded pass uses a deep polygon offset and
 * no depth writes, so the occluded colour shows through walls. The visible pass then draws
 * over it with normal depth, so the visible colour shows where the player can be seen. Each
 * pass can keep the skin texture (Tex Occluded, Tex Visible) and can keep or drop lighting
 * (Occluded Flat, Visible Flat).</p>
 *
 * <p>Visible and occluded colours have their own mode: Color uses one colour, Rainbow cycles
 * the hue per entity with Visible Alpha or Occluded Alpha, and Pulsing fades between the
 * first and second colours. Hurt Effect adds Radium's red flash (Old or New) or the chosen
 * Hurt Color while the player is hurt or dying. Hands draws the empty first-person hand in
 * the Hands Color; while Viewmodel uses a custom hand animation, Viewmodel keeps the hand.</p>
 *
 * <p>Forge has no hook inside the model render, so the module draws the chams passes at
 * RenderLivingEvent.Pre. The visible pass is written one depth step toward the camera, so
 * vanilla's own model draw fails the depth test behind it. Armour, held items, head blocks
 * and nametags are drawn by vanilla's layers after the model and keep their attachment
 * transforms. The occluded pass runs with the depth test off, so the occluded colour shows
 * through walls.</p>
 */
public class PlayerChams extends Module {

    public static final String COLOR_COLOR = "Color";
    public static final String COLOR_RAINBOW = "Rainbow";
    public static final String COLOR_PULSING = "Pulsing";
    public static final String HURT_STYLE_OLD = "Old";
    public static final String HURT_STYLE_NEW = "New";
    public static final String HURT_STYLE_COLOR = "Color";

    private static final String VISIBLE_GROUP = "Visible";
    private static final String OCCLUDED_GROUP = "Occluded";
    private static final String RENDERING_GROUP = "Rendering";
    private static final String HURT_GROUP = "Hurt Effect";
    private static final String HANDS_GROUP = "Hands";

    private static final int DEFAULT_RED = 0xFFF44336;
    private static final int DEFAULT_GREEN = 0xFF00FF46;
    private static final int DEFAULT_PURPLE = 0xFFBA68C8;

    private final ModeSetting visibleColorModeSetting = new ModeSetting("V-Color Mode",
            new String[]{COLOR_COLOR, COLOR_RAINBOW, COLOR_PULSING}, 0);
    private final SliderSetting visibleAlphaSetting =
            new SliderSetting("Visible Alpha", 1.0D, 0.0D, 1.0D, 0.1D);
    private final ColorSetting visibleColorSetting = new ColorSetting("V-Color", DEFAULT_RED);
    private final ColorSetting secondVisibleColorSetting =
            new ColorSetting("V-Color-2", DEFAULT_RED);
    private final ModeSetting occludedColorModeSetting = new ModeSetting("O-Color Mode",
            new String[]{COLOR_COLOR, COLOR_RAINBOW, COLOR_PULSING}, 0);
    private final SliderSetting occludedAlphaSetting =
            new SliderSetting("Occluded Alpha", 0.4D, 0.0D, 1.0D, 0.1D);
    private final ColorSetting occludedColorSetting = new ColorSetting("O-Color", DEFAULT_GREEN);
    private final ColorSetting secondOccludedColorSetting =
            new ColorSetting("O-Color-2", DEFAULT_GREEN);
    private final BooleanSetting occludedFlatSetting = new BooleanSetting("Occluded Flat", true);
    private final BooleanSetting visibleFlatSetting = new BooleanSetting("Visible Flat", true);
    private final BooleanSetting texOccludedSetting = new BooleanSetting("Tex Occluded", false);
    private final BooleanSetting texVisibleSetting = new BooleanSetting("Tex Visible", false);
    private final BooleanSetting hurtEffectSetting = new BooleanSetting("Hurt Effect", true);
    private final ModeSetting hurtStyleSetting = new ModeSetting("Hurt Style",
            new String[]{HURT_STYLE_OLD, HURT_STYLE_NEW, HURT_STYLE_COLOR}, 2);
    private final ColorSetting hurtColorSetting = new ColorSetting("Hurt Color", DEFAULT_PURPLE);
    private final BooleanSetting handsSetting = new BooleanSetting("Hands", true);
    private final ColorSetting handsColorSetting = new ColorSetting("Hands Color", DEFAULT_RED);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** RenderLivingEvent does not carry a partial tick, so cache the current frame's. */
    private float partialTicks = 1.0F;

    private Field equippedProgressField;
    private Field previousEquippedProgressField;
    private boolean equipFieldsResolved;

    public PlayerChams() {
        super("PlayerChams", Category.VISUALS);
        visibleColorModeSetting.setGroup(VISIBLE_GROUP);
        visibleAlphaSetting.setGroup(VISIBLE_GROUP);
        visibleColorSetting.setGroup(VISIBLE_GROUP);
        secondVisibleColorSetting.setGroup(VISIBLE_GROUP);
        occludedColorModeSetting.setGroup(OCCLUDED_GROUP);
        occludedAlphaSetting.setGroup(OCCLUDED_GROUP);
        occludedColorSetting.setGroup(OCCLUDED_GROUP);
        secondOccludedColorSetting.setGroup(OCCLUDED_GROUP);
        occludedFlatSetting.setGroup(RENDERING_GROUP);
        visibleFlatSetting.setGroup(RENDERING_GROUP);
        texOccludedSetting.setGroup(RENDERING_GROUP);
        texVisibleSetting.setGroup(RENDERING_GROUP);
        hurtEffectSetting.setGroup(HURT_GROUP);
        hurtStyleSetting.setGroup(HURT_GROUP);
        hurtColorSetting.setGroup(HURT_GROUP);
        handsSetting.setGroup(HANDS_GROUP);
        handsColorSetting.setGroup(HANDS_GROUP);
        // These rows show or hide other rows, so the menu must rebuild its list on a change.
        visibleColorModeSetting.setLayoutAffecting(true);
        occludedColorModeSetting.setLayoutAffecting(true);
        hurtEffectSetting.setLayoutAffecting(true);
        hurtStyleSetting.setLayoutAffecting(true);
        handsSetting.setLayoutAffecting(true);

        settings.add(visibleColorModeSetting);
        settings.add(visibleAlphaSetting);
        settings.add(visibleColorSetting);
        settings.add(secondVisibleColorSetting);
        settings.add(occludedColorModeSetting);
        settings.add(occludedAlphaSetting);
        settings.add(occludedColorSetting);
        settings.add(secondOccludedColorSetting);
        settings.add(occludedFlatSetting);
        settings.add(visibleFlatSetting);
        settings.add(texOccludedSetting);
        settings.add(texVisibleSetting);
        settings.add(hurtEffectSetting);
        settings.add(hurtStyleSetting);
        settings.add(hurtColorSetting);
        settings.add(handsSetting);
        settings.add(handsColorSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        String visibleMode = visibleColorModeSetting.getValue();
        String occludedMode = occludedColorModeSetting.getValue();
        if (setting == visibleAlphaSetting) return COLOR_RAINBOW.equals(visibleMode);
        if (setting == visibleColorSetting) return !COLOR_RAINBOW.equals(visibleMode);
        if (setting == secondVisibleColorSetting) return COLOR_PULSING.equals(visibleMode);
        if (setting == occludedAlphaSetting) return COLOR_RAINBOW.equals(occludedMode);
        if (setting == occludedColorSetting) return !COLOR_RAINBOW.equals(occludedMode);
        if (setting == secondOccludedColorSetting) return COLOR_PULSING.equals(occludedMode);
        if (setting == hurtStyleSetting) return hurtEffectSetting.getValue();
        if (setting == hurtColorSetting) {
            return hurtEffectSetting.getValue()
                    && HURT_STYLE_COLOR.equals(hurtStyleSetting.getValue());
        }
        if (setting == handsColorSetting) return handsSetting.getValue();
        return true;
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) partialTicks = event.renderTickTime;
    }

    @SubscribeEvent
    public void onRenderLivingPre(RenderLivingEvent.Pre event) {
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;
        if (!(event.entity instanceof AbstractClientPlayer)) return;
        AbstractClientPlayer player = (AbstractClientPlayer) event.entity;
        if (!isTarget(player)) return;

        ModelBase mainModel = event.renderer.getMainModel();
        if (!(mainModel instanceof ModelPlayer)) return;
        ModelPlayer model = (ModelPlayer) mainModel;

        int visibleColor = resolveColor(visibleColorModeSetting.getValue(),
                visibleColorSetting.getValue(), secondVisibleColorSetting.getValue(),
                visibleAlphaSetting.getValue(), player.getEntityId(), true);
        int occludedColor = resolveColor(occludedColorModeSetting.getValue(),
                occludedColorSetting.getValue(), secondOccludedColorSetting.getValue(),
                occludedAlphaSetting.getValue(), player.getEntityId(), false);
        int hurtColor = hurtColor(player);

        ChamsRenderer.renderChamsLive(player, model, event.x, event.y, event.z, partialTicks,
                occludedColor, occludedFlatSetting.getValue(), texOccludedSetting.getValue(),
                visibleColor, visibleFlatSetting.getValue(), texVisibleSetting.getValue(),
                hurtColor);
    }

    /** Radium's filter plus the client's bot check; the local player is left alone. */
    private boolean isTarget(AbstractClientPlayer player) {
        if (player == mc.thePlayer || player.worldObj != mc.theWorld) return false;
        if (!player.isEntityAlive() || player.isInvisible()) return false;
        return !AntiBot.isBot(player);
    }

    private int hurtColor(AbstractClientPlayer player) {
        if (!hurtEffectSetting.getValue()) return 0;
        if (player.hurtTime <= 0 && player.deathTime <= 0) return 0;
        String style = hurtStyleSetting.getValue();
        if (HURT_STYLE_OLD.equals(style)) return 0x66FF0000;
        if (HURT_STYLE_NEW.equals(style)) return 0x4DFF0000;
        return hurtColorSetting.getValue();
    }

    /** Radium's colour choice for one pass of one entity. */
    private static int resolveColor(String mode, int color, int secondColor, double alpha,
                                    int entityId, boolean invert) {
        if (COLOR_RAINBOW.equals(mode)) {
            float time = Math.floorMod(System.currentTimeMillis() + entityId * 300L, 6000L)
                    / 6000.0F;
            int rainbow = Color.HSBtoRGB(invert ? 1.0F - time : time, 0.9F, 0.9F);
            double clamped = Math.max(0.0D, Math.min(1.0D, alpha));
            int a = ((int) (clamped * 255.0D)) & 0xFF;
            return (a << 24) | (rainbow & 0xFFFFFF);
        }
        if (COLOR_PULSING.equals(mode)) return fadeBetween(color, secondColor);
        return color;
    }

    /** Radium's Pulsing fade: one second from the first colour to the second and back. */
    private static int fadeBetween(int startColor, int endColor) {
        float progress = (System.currentTimeMillis() % 2000L) / 1000.0F;
        if (progress > 1.0F) progress = 1.0F - progress % 1.0F;
        float invert = 1.0F - progress;
        int red = (int) (((startColor >> 16) & 0xFF) * invert
                + ((endColor >> 16) & 0xFF) * progress);
        int green = (int) (((startColor >> 8) & 0xFF) * invert
                + ((endColor >> 8) & 0xFF) * progress);
        int blue = (int) ((startColor & 0xFF) * invert + (endColor & 0xFF) * progress);
        int alpha = (int) (((startColor >>> 24) & 0xFF) * invert
                + ((endColor >>> 24) & 0xFF) * progress);
        return ((alpha & 0xFF) << 24) | ((red & 0xFF) << 16)
                | ((green & 0xFF) << 8) | (blue & 0xFF);
    }

    // ---- First-person hand --------------------------------------------------

    /**
     * Radium draws the bare first-person arm in the Hands Color. The handler runs at LOW
     * priority so Viewmodel, Freecam and shader paths that cancel RenderHandEvent first keep
     * their own hand.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onRenderHand(RenderHandEvent event) {
        if (!isEnabled() || !handsSetting.getValue()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null) return;
        if (player.getHeldItem() != null || player.isInvisible()) return;
        if (mc.getRenderViewEntity() != player) return;
        if (mc.gameSettings.thirdPersonView != 0 || mc.gameSettings.hideGUI) return;
        if (mc.playerController.isSpectator() || player.isPlayerSleeping()) return;
        if (mc.entityRenderer.isShaderActive()) return;
        event.setCanceled(true);
        renderFlatHand(player, event.partialTicks, event.renderPass);
    }

    private void renderFlatHand(EntityPlayerSP player, float partialTicks, int renderPass) {
        Render<?> render = mc.getRenderManager().getEntityRenderObject(player);
        if (!(render instanceof RenderPlayer)) return;
        ModelPlayer model = ((RenderPlayer) render).getMainModel();
        if (model == null) return;

        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);

        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.loadIdentity();
        if (mc.gameSettings.anaglyph) {
            GlStateManager.translate(-(renderPass * 2 - 1) * 0.07F, 0.0F, 0.0F);
        }
        Project.gluPerspective(handFov(), (float) mc.displayWidth / (float) mc.displayHeight,
                0.05F, mc.gameSettings.renderDistanceChunks * 32.0F);

        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.loadIdentity();
        if (mc.gameSettings.anaglyph) {
            GlStateManager.translate((renderPass * 2 - 1) * 0.1F, 0.0F, 0.0F);
        }

        GlStateManager.pushMatrix();
        try {
            hurtCamera(partialTicks);
            if (mc.gameSettings.viewBobbing) viewBobbing(partialTicks);
            renderFlatArm(player, model, partialTicks);
        } finally {
            GlStateManager.popMatrix();
        }

        if (!mc.gameSettings.showDebugInfo) {
            mc.getItemRenderer().renderOverlays(partialTicks);
            hurtCamera(partialTicks);
        }
        if (mc.gameSettings.viewBobbing) viewBobbing(partialTicks);
    }

    /**
     * Renders the right arm with vanilla's first-person transforms, but with the texture and
     * lighting off and the Hands Color set, the way Radium's preHandRender draws it.
     */
    private void renderFlatArm(EntityPlayerSP player, ModelPlayer model, float partialTicks) {
        float pitch = player.prevRotationPitch
                + (player.rotationPitch - player.prevRotationPitch) * partialTicks;
        float yaw = player.prevRotationYaw
                + (player.rotationYaw - player.prevRotationYaw) * partialTicks;
        GlStateManager.pushMatrix();
        GlStateManager.rotate(pitch, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(yaw, 0.0F, 1.0F, 0.0F);
        RenderHelper.enableStandardItemLighting();
        GlStateManager.popMatrix();

        int light = mc.theWorld.getCombinedLight(new BlockPos(player.posX,
                player.posY + (double) player.getEyeHeight(), player.posZ), 0);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,
                (float) (light & 65535), (float) (light >> 16));

        float armPitch = player.prevRenderArmPitch
                + (player.renderArmPitch - player.prevRenderArmPitch) * partialTicks;
        float armYaw = player.prevRenderArmYaw
                + (player.renderArmYaw - player.prevRenderArmYaw) * partialTicks;
        GlStateManager.rotate((player.rotationPitch - armPitch) * 0.1F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate((player.rotationYaw - armYaw) * 0.1F, 0.0F, 1.0F, 0.0F);

        float equip = equippedProgress(partialTicks);
        float swing = player.getSwingProgress(partialTicks);
        float f = -0.3F * MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI);
        float f1 = 0.4F * MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI * 2.0F);
        float f2 = -0.4F * MathHelper.sin(swing * (float) Math.PI);

        GlStateManager.enableRescaleNormal();
        GlStateManager.pushMatrix();
        try {
            // Vanilla ItemRenderer.renderPlayerArm transforms.
            GlStateManager.translate(f, f1, f2);
            GlStateManager.translate(0.64000005F, -0.6F, -0.71999997F);
            GlStateManager.translate(0.0F, equip * -0.6F, 0.0F);
            GlStateManager.rotate(45.0F, 0.0F, 1.0F, 0.0F);
            float f3 = MathHelper.sin(swing * swing * (float) Math.PI);
            float f4 = MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI);
            GlStateManager.rotate(f4 * 70.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(f3 * -20.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.translate(-1.0F, 3.6F, 3.5F);
            GlStateManager.rotate(120.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.rotate(200.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate(-135.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.scale(1.0F, 1.0F, 1.0F);
            GlStateManager.translate(5.6F, 0.0F, 0.0F);

            boolean armShown = model.bipedRightArm.showModel;
            boolean sleeveShown = model.bipedRightArmwear.showModel;
            float oldSwingProgress = model.swingProgress;
            boolean oldSneak = model.isSneak;
            boolean oldRiding = model.isRiding;
            int oldHeldItem = model.heldItemRight;
            RenderUtil.GlState state = RenderUtil.saveGlState();
            try {
                GlStateManager.disableCull();
                int color = handsColorSetting.getValue();
                GlStateManager.disableTexture2D();
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,
                        GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
                GlStateManager.disableLighting();
                GlStateManager.color(((color >> 16) & 0xFF) / 255.0F,
                        ((color >> 8) & 0xFF) / 255.0F,
                        (color & 0xFF) / 255.0F,
                        ((color >>> 24) & 0xFF) / 255.0F);

                model.bipedRightArm.showModel = true;
                model.bipedRightArmwear.showModel =
                        player.isWearing(EnumPlayerModelParts.RIGHT_SLEEVE);
                model.swingProgress = 0.0F;
                model.isSneak = false;
                model.isRiding = false;
                model.heldItemRight = 0;
                model.setRotationAngles(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0625F, player);
                model.renderRightArm();
            } finally {
                model.bipedRightArm.showModel = armShown;
                model.bipedRightArmwear.showModel = sleeveShown;
                model.swingProgress = oldSwingProgress;
                model.isSneak = oldSneak;
                model.isRiding = oldRiding;
                model.heldItemRight = oldHeldItem;
                RenderUtil.restoreGlState(state);
            }
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.disableRescaleNormal();
            RenderHelper.disableStandardItemLighting();
        }
    }

    /** Reads ItemRenderer's equip progress so the empty hand slides in like vanilla's. */
    private float equippedProgress(float partialTicks) {
        if (!equipFieldsResolved) {
            equipFieldsResolved = true;
            previousEquippedProgressField = findItemRendererField("prevEquippedProgress");
            equippedProgressField = findItemRendererField("equippedProgress");
        }
        if (previousEquippedProgressField == null || equippedProgressField == null) return 0.0F;
        try {
            ItemRenderer renderer = mc.getItemRenderer();
            float previous = previousEquippedProgressField.getFloat(renderer);
            float current = equippedProgressField.getFloat(renderer);
            return 1.0F - (previous + (current - previous) * partialTicks);
        } catch (Throwable ignored) {
            return 0.0F;
        }
    }

    /** Tries the runtime-remapped name first, then the plain MCP name in development. */
    private static Field findItemRendererField(String name) {
        try {
            String[] remapped = ObfuscationReflectionHelper.remapFieldNames(
                    ItemRenderer.class.getName(), name);
            Field field = ReflectionHelper.findField(ItemRenderer.class, remapped);
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
        }
        try {
            Field field = ReflectionHelper.findField(ItemRenderer.class, name);
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private float handFov() {
        float fov = 70.0F;
        Entity view = mc.getRenderViewEntity();
        if (view instanceof AbstractClientPlayer) {
            fov *= ((AbstractClientPlayer) view).getFovModifier();
        }
        return fov;
    }

    private void hurtCamera(float partialTicks) {
        Entity view = mc.getRenderViewEntity();
        if (!(view instanceof EntityLivingBase)) return;
        EntityLivingBase living = (EntityLivingBase) view;
        if (living.hurtTime <= 0 || living.maxHurtTime <= 0) return;
        float hurt = (float) living.hurtTime - partialTicks;
        hurt /= (float) living.maxHurtTime;
        hurt = MathHelper.sin(hurt * hurt * hurt * hurt * (float) Math.PI);
        float yaw = living.attackedAtYaw;
        GlStateManager.rotate(-yaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-hurt * 14.0F, 0.0F, 0.0F, 1.0F);
        GlStateManager.rotate(yaw, 0.0F, 1.0F, 0.0F);
    }

    private void viewBobbing(float partialTicks) {
        if (!(mc.getRenderViewEntity() instanceof EntityPlayer)) return;
        EntityPlayer player = (EntityPlayer) mc.getRenderViewEntity();
        float walked = player.distanceWalkedModified - player.prevDistanceWalkedModified;
        float phase = -(player.distanceWalkedModified + walked * partialTicks);
        float sway = player.prevCameraYaw
                + (player.cameraYaw - player.prevCameraYaw) * partialTicks;
        float pitch = player.prevCameraPitch
                + (player.cameraPitch - player.prevCameraPitch) * partialTicks;
        GlStateManager.translate(MathHelper.sin(phase * (float) Math.PI) * sway * 0.5F,
                -Math.abs(MathHelper.cos(phase * (float) Math.PI) * sway), 0.0F);
        GlStateManager.rotate(MathHelper.sin(phase * (float) Math.PI) * sway * 3.0F,
                0.0F, 0.0F, 1.0F);
        GlStateManager.rotate(Math.abs(MathHelper.cos(phase * (float) Math.PI - 0.2F) * sway)
                * 5.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(pitch, 1.0F, 0.0F, 0.0F);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
