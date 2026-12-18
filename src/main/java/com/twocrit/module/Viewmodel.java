package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;

/**
 * First-person hand placement and animations.
 *
 * <p>Forge fires RenderHandEvent before vanilla sets up the hand projection. The event is
 * cancelled only when a visual setting differs from vanilla, a blockhit is being drawn, or an
 * animated hold is active; the hand is then rendered with the same projection, hurt shake and
 * view bobbing, plus this module's size, offsets and rotations. When nothing needs changing,
 * the event is left alone and vanilla renders the hand.</p>
 */
public class Viewmodel extends Module {

    public static final String ANIMATION_STANDARD = "Standard";
    public static final String ANIMATION_V18 = "1.8";
    public static final String ANIMATION_V17 = "1.7";
    public static final String ANIMATION_SLIDE = "Slide";
    public static final String ANIMATION_XIV = "XIV";
    public static final String ANIMATION_EXHIBITION = "Exhibition";
    public static final String ANIMATION_OLD_EXHIBITION = "Old Exhibition";
    public static final String ANIMATION_WINGY = "Wingy";
    public static final String ANIMATION_HIT = "Hit";
    public static final String ANIMATION_SPIN = "Spin";

    public static final String ASPECT_AUTO = "Auto";
    public static final String ASPECT_WIDE = "16:9";
    public static final String ASPECT_CLASSIC = "4:3";

    /** Vanilla's first-person hand pivot, used so rotation turns the viewmodel in place. */
    private static final float HAND_PIVOT_X = 0.56F;
    private static final float HAND_PIVOT_Y = -0.52F;
    private static final float HAND_PIVOT_Z = -0.72F;

    /** Sprinting's movement-speed boost, and the resulting FOV factor of (1.3 + 1) / 2. */
    private static final float SPRINT_SPEED_BOOST = 1.15F;

    // ModeSetting stores the mode name. ConfigManager maps the old names and indexes, so a
    // saved Stab opens Hit and a saved Flip opens Spin.
    private final ModeSetting animationSetting = new ModeSetting("Animations",
            new String[]{ANIMATION_STANDARD, ANIMATION_HIT, ANIMATION_V18, ANIMATION_V17,
                    ANIMATION_SLIDE, ANIMATION_XIV, ANIMATION_EXHIBITION,
                    ANIMATION_OLD_EXHIBITION, ANIMATION_WINGY, ANIMATION_SPIN}, 0);
    private final SliderSetting sizeSetting =
            new SliderSetting("Size", 1.0, 0.5, 2.0, 0.05);
    private final BooleanSetting blockhittingSetting = new BooleanSetting("Block Hitting", "Blockhitting", true);
    private final SliderSetting xSetting =
            new SliderSetting("X Offset", "Hand X Offset", 0.0, -1.0, 1.0, 0.01);
    private final SliderSetting ySetting =
            new SliderSetting("Y Offset", "Hand Y Offset", 0.0, -1.0, 1.0, 0.01);
    private final SliderSetting zSetting =
            new SliderSetting("Z Offset", "Hand Z Offset", 0.0, -1.0, 1.0, 0.01);
    private final SliderSetting rotationXSetting =
            new SliderSetting("Rotation X", "Hand Rotation X", 0.0, -180.0, 180.0, 1.0);
    private final SliderSetting rotationYSetting =
            new SliderSetting("Rotation Y", "Hand Rotation Y", 0.0, -180.0, 180.0, 1.0);
    private final SliderSetting rotationZSetting =
            new SliderSetting("Rotation Z", "Hand Rotation Z", 0.0, -180.0, 180.0, 1.0);

    private final SliderSetting gripXSetting =
            new SliderSetting("Grip X", 0.56D, -1.5D, 1.5D, 0.01D);
    private final SliderSetting gripYSetting =
            new SliderSetting("Grip Y", -0.52D, -1.5D, 1.5D, 0.01D);
    private final SliderSetting gripZSetting =
            new SliderSetting("Grip Z", -0.72D, -1.5D, 1.5D, 0.01D);
    private final ModeSetting aspectSetting = new ModeSetting("Aspect",
            new String[]{ASPECT_AUTO, ASPECT_WIDE, ASPECT_CLASSIC}, 0);

    private final Minecraft mc = Minecraft.getMinecraft();

    public Viewmodel() {
        super("Viewmodel", Category.VISUALS);
        // Settings with the same group and declared next to each other collect into one
        // collapsible dropdown in the ClickGUI.
        xSetting.setGroup("Hand Offsets");
        ySetting.setGroup("Hand Offsets");
        zSetting.setGroup("Hand Offsets");
        rotationXSetting.setGroup("Hand Rotations");
        rotationYSetting.setGroup("Hand Rotations");
        rotationZSetting.setGroup("Hand Rotations");
        gripXSetting.setGroup("Viewmodel");
        gripYSetting.setGroup("Viewmodel");
        gripZSetting.setGroup("Viewmodel");
        aspectSetting.setGroup("Viewmodel");
        settings.add(animationSetting);
        settings.add(sizeSetting);
        settings.add(blockhittingSetting);
        settings.add(xSetting);
        settings.add(ySetting);
        settings.add(zSetting);
        settings.add(rotationXSetting);
        settings.add(rotationYSetting);
        settings.add(rotationZSetting);
        settings.add(gripXSetting);
        settings.add(gripYSetting);
        settings.add(gripZSetting);
        settings.add(aspectSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderHand(RenderHandEvent event) {
        if (!isEnabled() || !canRenderHand()) return;
        boolean blockhit = blockhittingActive();
        ItemStack held = mc.thePlayer.getHeldItem();
        boolean spin = isSpin() && held != null;
        // Hit only changes how a sword is held; every other item keeps the vanilla hand.
        boolean hit = isHit() && isSword(held);
        if (!hasVisualCustomization() && !blockhit && !spin && !hit) {
            return;
        }
        event.setCanceled(true);
        renderHand(event.partialTicks, event.renderPass, blockhit, spin, hit);
    }

    private boolean isSpin() {
        return ANIMATION_SPIN.equals(animationSetting.getValue());
    }

    private boolean isHit() {
        return ANIMATION_HIT.equals(animationSetting.getValue());
    }

    /** Bow draw, eating and drinking keep vanilla's own motion, whatever the mode is. */
    private boolean isUseAnimation(EntityPlayerSP player) {
        if (player == null || player.getItemInUseCount() <= 0) return false;
        ItemStack held = player.getHeldItem();
        if (held == null) return false;
        EnumAction action = held.getItemUseAction();
        return action == EnumAction.BOW || action == EnumAction.EAT || action == EnumAction.DRINK;
    }

    /** True for the block-hit modes ported from Moon Client's Animations module. */
    private boolean isMoonBlockAnimation() {
        String mode = animationSetting.getValue();
        return ANIMATION_V18.equals(mode) || ANIMATION_V17.equals(mode)
                || ANIMATION_SLIDE.equals(mode) || ANIMATION_XIV.equals(mode)
                || ANIMATION_EXHIBITION.equals(mode) || ANIMATION_OLD_EXHIBITION.equals(mode)
                || ANIMATION_WINGY.equals(mode);
    }

    private boolean isSword(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemSword;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == gripXSetting || setting == gripYSetting || setting == gripZSetting) {
            return isHit();
        }
        return super.isSettingVisible(setting);
    }

    private boolean hasVisualCustomization() {
        return Math.abs(sizeSetting.getValue() - 1.0D) > 1.0E-4D
                || Math.abs(xSetting.getValue()) > 1.0E-4D
                || Math.abs(ySetting.getValue()) > 1.0E-4D
                || Math.abs(zSetting.getValue()) > 1.0E-4D
                || Math.abs(rotationXSetting.getValue()) > 1.0E-4D
                || Math.abs(rotationYSetting.getValue()) > 1.0E-4D
                || Math.abs(rotationZSetting.getValue()) > 1.0E-4D
                || hasAspectClamp();
    }

    /**
     * True when the viewmodel projection needs the custom hand renderer: either a fixed ratio
     * was chosen, or Auto is clamping an ultrawide or narrow display.
     */
    private boolean hasAspectClamp() {
        String aspect = aspectSetting.getValue();
        if (!ASPECT_AUTO.equals(aspect)) return true;
        float display = (float) mc.displayWidth / (float) mc.displayHeight;
        // A small tolerance keeps 1366x768 and similar 16:9 framebuffers out of the clamp.
        return display < 4.0F / 3.0F - 1.0E-3F || display > 16.0F / 9.0F + 1.0E-3F;
    }

    /**
     * Mirrors the cases where vanilla skips the hand. The render view entity check keeps the
     * hand out of a Freecam view, and shader packs keep the vanilla path rather than a hand
     * rendered outside their pipeline.
     */
    private boolean canRenderHand() {
        if (mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) return false;
        if (mc.getRenderViewEntity() != mc.thePlayer) return false;
        if (mc.gameSettings.thirdPersonView != 0) return false;
        if (mc.gameSettings.hideGUI) return false;
        if (mc.playerController.isSpectator()) return false;
        if (mc.thePlayer.isPlayerSleeping()) return false;
        return !mc.entityRenderer.isShaderActive();
    }

    private void renderHand(float partialTicks, int renderPass, boolean blockhit, boolean spin,
                            boolean hit) {
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);

        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.loadIdentity();
        if (mc.gameSettings.anaglyph) {
            GlStateManager.translate(-(renderPass * 2 - 1) * 0.07F, 0.0F, 0.0F);
        }
        Project.gluPerspective(handFov(), handAspect(),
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

            // Offset first, then rotate around the hand's pivot. In OpenGL's reversed order
            // this keeps the three rotations local to the viewmodel instead of orbiting it
            // around the camera.
            GlStateManager.translate(xSetting.getValue(), ySetting.getValue(), zSetting.getValue());
            GlStateManager.translate(HAND_PIVOT_X, HAND_PIVOT_Y, HAND_PIVOT_Z);
            GlStateManager.rotate((float) rotationYSetting.getValue(), 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate((float) rotationXSetting.getValue(), 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate((float) rotationZSetting.getValue(), 0.0F, 0.0F, 1.0F);
            float size = (float) sizeSetting.getValue();
            GlStateManager.scale(size, size, size);
            GlStateManager.translate(-HAND_PIVOT_X, -HAND_PIVOT_Y, -HAND_PIVOT_Z);

            EntityPlayerSP player = mc.thePlayer;
            mc.entityRenderer.enableLightmap();
            try {
                if (blockhit) renderBlockhit(player, partialTicks);
                else if (hit) renderHitItem(player, partialTicks);
                else if (spin) renderSpinItem(player, partialTicks);
                else renderVanillaHand(partialTicks);
            } finally {
                mc.entityRenderer.disableLightmap();
            }
        } finally {
            GlStateManager.popMatrix();
        }

        if (!mc.gameSettings.showDebugInfo) {
            mc.getItemRenderer().renderOverlays(partialTicks);
            hurtCamera(partialTicks);
        }
        if (mc.gameSettings.viewBobbing) viewBobbing(partialTicks);
    }

    private void renderVanillaHand(float partialTicks) {
        mc.getItemRenderer().renderItemInFirstPerson(partialTicks);
    }

    /** Spin: one full turn for each swing, then the item comes back to rest. */
    private void renderSpinItem(EntityPlayerSP player, float partialTicks) {
        renderTurnedItem(player, partialTicks,
                -player.getSwingProgress(partialTicks) * 360.0F, 0.0F);
    }

    /**
     * Renders the held item alone, turned around its own X axis. The outer camera and arm
     * transforms are vanilla's; the equip animation is skipped because the hand itself is not
     * drawn, so a fully equipped item is the correct state.
     */
    private void renderTurnedItem(EntityPlayerSP player, float partialTicks, float angle,
                                  float swing) {
        ItemStack stack = player.getHeldItem();
        if (stack == null) {
            renderVanillaHand(partialTicks);
            return;
        }
        // A turning item would freeze the bow draw and the eating bob.
        if (isUseAnimation(player)) {
            renderVanillaHand(partialTicks);
            return;
        }

        beginAnimatedHold(player, partialTicks);

        GlStateManager.enableRescaleNormal();
        GlStateManager.pushMatrix();
        try {
            // Zero equip progress: the hand is not drawn, so the item is already in place.
            transformFirstPersonItem(0.0F, swing);
            // Like Rise's Spin, the item turns around X, so the tip traces a circle in the
            // reference instead of turning the flat of the item.
            GlStateManager.rotate(angle, 1.0F, 0.0F, 0.0F);
            mc.getItemRenderer().renderItem(player, stack,
                    ItemCameraTransforms.TransformType.FIRST_PERSON);
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.disableRescaleNormal();
            RenderHelper.disableStandardItemLighting();
        }
    }

    /**
     * Hit: vanilla's grip with a forward thrust. The sword alone is pushed into the screen
     * and the tip dips slightly at the peak of the swing; the arm is hidden.
     */
    private void renderHitItem(EntityPlayerSP player, float partialTicks) {
        ItemStack stack = player.getHeldItem();
        if (stack == null || !isSword(stack)) {
            renderVanillaHand(partialTicks);
            return;
        }

        beginAnimatedHold(player, partialTicks);

        float thrust = MathHelper.sin(player.getSwingProgress(partialTicks) * (float) Math.PI);
        float pivotX = (float) gripXSetting.getValue();
        float pivotY = (float) gripYSetting.getValue();
        float pivotZ = (float) gripZSetting.getValue();

        GlStateManager.enableRescaleNormal();
        try {
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(pivotX, pivotY, pivotZ);
                GlStateManager.rotate(-24.0F * thrust, 1.0F, 0.0F, 0.0F);
                GlStateManager.translate(0.0F, 0.0F, -0.35F * thrust);
                GlStateManager.translate(-pivotX, -pivotY, -pivotZ);

                GlStateManager.pushMatrix();
                try {
                    transformFirstPersonItem(0.0F, 0.0F);
                    mc.getItemRenderer().renderItem(player, stack,
                            ItemCameraTransforms.TransformType.FIRST_PERSON);
                } finally {
                    GlStateManager.popMatrix();
                }
            } finally {
                GlStateManager.popMatrix();
            }
        } finally {
            GlStateManager.disableRescaleNormal();
            RenderHelper.disableStandardItemLighting();
        }
    }

    /**
     * Camera rotation, held-light sample and arm sway shared by the animated holds.
     */
    private void beginAnimatedHold(EntityPlayerSP player, float partialTicks) {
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
    }

    /**
     * 1.7-style blockhit. Vanilla's BLOCK branch passes 0.0F into transformFirstPersonItem,
     * which freezes the sword in the block pose even while the arm is swinging. Passing the live
     * swing progress instead, with doBlockTransformations still after it, keeps the sword in the
     * block position but lets it swing through that pose.
     *
     * <p>The rest of this method mirrors the camera, light map and equipping work vanilla does
     * in renderItemInFirstPerson before it reaches the BLOCK branch.</p>
     */
    private void renderBlockhit(EntityPlayerSP player, float partialTicks) {
        ItemStack stack = player.getHeldItem();
        if (stack == null) return;

        beginAnimatedHold(player, partialTicks);

        GlStateManager.enableRescaleNormal();
        try {
            GlStateManager.pushMatrix();
            try {
                applyBlockhitTransform(player, partialTicks);
                mc.getItemRenderer().renderItem(player, stack,
                        ItemCameraTransforms.TransformType.FIRST_PERSON);
            } finally {
                GlStateManager.popMatrix();
            }
        } finally {
            GlStateManager.disableRescaleNormal();
            RenderHelper.disableStandardItemLighting();
        }
    }

    /**
     * The block pose. Standard keeps vanilla's swinging block, and the Moon modes replace it
     * with the transforms from Moon Client's Animations module.
     *
     * <p>The sword is already raised while blocking, so the equip offset is zero. Only 1.7 asks
     * for Moon's raised offset, which pulls the item 0.18 blocks up.</p>
     */
    private void applyBlockhitTransform(EntityPlayerSP player, float partialTicks) {
        String mode = animationSetting.getValue();
        float swing = player.getSwingProgress(partialTicks);

        if (ANIMATION_V18.equals(mode)) {
            // 1.8: the block pose with the swing frozen, so the sword stays still.
            transformFirstPersonItem(0.0F, 0.0F);
            doBlockTransformations();
            return;
        }
        if (ANIMATION_V17.equals(mode)) {
            // 1.7: raised by 0.3 and the live swing runs through the block pose.
            transformFirstPersonItem(-0.3F, swing);
            doBlockTransformations();
            return;
        }
        if (ANIMATION_SLIDE.equals(mode)) {
            float wave = MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI);
            transformFirstPersonItem(0.0F, 0.0F);
            doBlockTransformations();
            GlStateManager.translate(-0.05F, 0.0F, 0.35F);
            GlStateManager.rotate(-wave * 30.0F, -15.0F, 0.0F, 9.0F);
            GlStateManager.rotate(-wave * 70.0F, 1.0F, -0.4F, 0.0F);
            return;
        }
        if (ANIMATION_XIV.equals(mode)) {
            float spin = MathHelper.sin(swing * swing * (float) Math.PI);
            float arc = MathHelper.sin(swing * (float) Math.PI);
            transformFirstPersonItem(0.0F, 0.0F);
            doBlockTransformations();
            GlStateManager.rotate(-spin * 20.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(-arc * 20.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.rotate(-arc * 80.0F, 1.0F, 0.0F, 0.0F);
            return;
        }
        if (ANIMATION_EXHIBITION.equals(mode)) {
            float wave = MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI);
            GlStateManager.translate(-0.1F, 0.15F, 0.0F);
            transformFirstPersonItem(0.0F, 0.0F);
            GlStateManager.rotate(-wave * 45.0F / 1.5F, wave / 1.5F, 0.0F, 9.0F);
            GlStateManager.rotate(-wave * 55.0F, 1.0F, wave / 2.0F, 0.0F);
            doBlockTransformations();
            return;
        }
        if (ANIMATION_OLD_EXHIBITION.equals(mode)) {
            float wave = MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI);
            GlStateManager.translate(-0.1F, 0.1F, 0.0F);
            transformFirstPersonItem(0.0F, 0.0F);
            GlStateManager.rotate(-wave * 40.0F / 2.0F, wave / 2.0F, 0.0F, 9.0F);
            GlStateManager.rotate(-wave * 30.0F, 1.0F, wave / 2.0F, 0.0F);
            doBlockTransformations();
            return;
        }
        if (ANIMATION_WINGY.equals(mode)) {
            float wave = MathHelper.sin(MathHelper.sqrt_float(swing) * (float) Math.PI);
            GlStateManager.translate(0.1F, 0.1F, 0.1F);
            GlStateManager.rotate(-wave * 30.0F, -8.0F, -0.2F, 9.0F);
            transformFirstPersonItem(0.0F, swing);
            doBlockTransformations();
            return;
        }
        // Standard: the live swing is the value vanilla drops to 0.0F in its BLOCK case.
        transformFirstPersonItem(0.0F, swing);
        doBlockTransformations();
    }

    private boolean blockhittingActive() {
        if (!blockhittingSetting.getValue() || mc.thePlayer == null) return false;
        EntityPlayerSP player = mc.thePlayer;
        if (!player.isUsingItem()) return false;
        ItemStack held = player.getHeldItem();
        if (held == null || held.getItemUseAction() != EnumAction.BLOCK) return false;
        // Moon's modes hold their pose for the whole block, like Moon does. Standard only
        // draws while the arm swings.
        return isMoonBlockAnimation() || player.isSwingInProgress;
    }

    /** The transforms vanilla ItemRenderer applies before the held item, copied here. */
    private void transformFirstPersonItem(float equipProgress, float swingProgress) {
        GlStateManager.translate(0.56F, -0.52F, -0.72F);
        GlStateManager.translate(0.0F, equipProgress * -0.6F, 0.0F);
        GlStateManager.rotate(45.0F, 0.0F, 1.0F, 0.0F);
        float swing = MathHelper.sin(swingProgress * swingProgress * (float) Math.PI);
        float swingRoot = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * (float) Math.PI);
        GlStateManager.rotate(swing * -20.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(swingRoot * -20.0F, 0.0F, 0.0F, 1.0F);
        GlStateManager.rotate(swingRoot * -80.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.scale(0.4F, 0.4F, 0.4F);
    }

    /** The block pose vanilla applies after transformFirstPersonItem. */
    private void doBlockTransformations() {
        GlStateManager.translate(-0.5F, 0.2F, 0.0F);
        GlStateManager.rotate(30.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-80.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(60.0F, 0.0F, 1.0F, 0.0F);
    }

    /**
     * The projection's aspect ratio. Auto keeps the viewmodel between 4:3 and 16:9 so it does
     * not stretch on ultrawide or narrow windows; the fixed modes force one ratio.
     */
    private float handAspect() {
        float display = (float) mc.displayWidth / (float) mc.displayHeight;
        String aspect = aspectSetting.getValue();
        if (ASPECT_WIDE.equals(aspect)) return 16.0F / 9.0F;
        if (ASPECT_CLASSIC.equals(aspect)) return 4.0F / 3.0F;
        return MathHelper.clamp_float(display, 4.0F / 3.0F, 16.0F / 9.0F);
    }

    private float handFov() {
        float fov = 70.0F;
        Entity view = mc.getRenderViewEntity();
        if (view instanceof AbstractClientPlayer) {
            AbstractClientPlayer player = (AbstractClientPlayer) view;
            fov *= player.getFovModifier();
            // Sprinting boosts the movement-speed attribute, and the FOV modifier turns that
            // into a wider projection that drags the viewmodel toward the screen center. Take
            // the sprint boost back out so the animation keeps its place while sprinting; the
            // world FOV still widens normally.
            if (player.isSprinting()) {
                fov /= SPRINT_SPEED_BOOST;
            }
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
        float sway = player.prevCameraYaw + (player.cameraYaw - player.prevCameraYaw) * partialTicks;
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
    public String getTag() {
        if (isSpin()) return ANIMATION_SPIN;
        if (isHit()) return ANIMATION_HIT;
        if (isMoonBlockAnimation()) return animationSetting.getValue();
        return null;
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
