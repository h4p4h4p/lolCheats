package com.potassium.module;

import com.potassium.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * Third-person camera offset and distance.
 *
 * <p>1.8.9's {@code CameraSetup} event only carries the camera angles, so the two knobs need
 * different hooks. The distance is {@code EntityRenderer.thirdPersonDistance}, the field vanilla
 * reads while it places the third-person camera; it is private, so it is reached reflectively
 * with both its MCP and SRG names and put back when the module is turned off.</p>
 *
 * <p>The offset is applied in camera space at {@code RenderFogEvent}. Forge fires that after
 * {@code orientCamera} has built the view matrix and before the world and its entities are
 * drawn, so translating there moves the camera without moving the player, the aim or any
 * packet. X is right, Y is up and Z is towards the camera's back; the crosshair stays on the
 * player's real line of sight.</p>
 *
 * <p>Both settings only show in third person: the first-person hand is rendered from
 * {@code ActiveRenderInfo} and would not follow a shifted world pass.</p>
 */
public class CameraView extends Module {

    private final SliderSetting distanceSetting =
            new SliderSetting("Distance", 4.0, 1.0, 20.0, 0.1);
    private final SliderSetting xSetting =
            new SliderSetting("X Offset", 0.0, -3.0, 3.0, 0.05);
    private final SliderSetting ySetting =
            new SliderSetting("Y Offset", 0.0, -3.0, 3.0, 0.05);
    private final SliderSetting zSetting =
            new SliderSetting("Z Offset", 0.0, -3.0, 3.0, 0.05);

    private final Minecraft mc = Minecraft.getMinecraft();

    private Field distanceField;
    private boolean distanceFailed;
    private float savedDistance = 4.0F;

    public CameraView() {
        super("CameraView", Category.RENDER);
        settings.add(distanceSetting);
        settings.add(xSetting);
        settings.add(ySetting);
        settings.add(zSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.entityRenderer == null) return;
        applyDistance();
    }

    /** Writes the slider into vanilla's third-person distance while the module is on. */
    private void applyDistance() {
        if (distanceFailed) return;
        if (distanceField == null) {
            try {
                distanceField = ReflectionHelper.findField(EntityRenderer.class,
                        "thirdPersonDistance", "field_78490_B");
                distanceField.setAccessible(true);
                savedDistance = distanceField.getFloat(mc.entityRenderer);
            } catch (Throwable missing) {
                distanceFailed = true;
                return;
            }
        }
        try {
            distanceField.setFloat(mc.entityRenderer, (float) distanceSetting.getValue());
        } catch (Throwable ignored) {
            distanceFailed = true;
        }
    }

    /**
     * Moves the world pass, not the camera entity. Rendering the offset by translating here
     * keeps the player where he is and leaves every packet untouched.
     */
    @SubscribeEvent
    public void onRenderFog(EntityViewRenderEvent.RenderFogEvent event) {
        if (!isEnabled()) return;
        if (mc.gameSettings.thirdPersonView == 0) return;
        if (mc.thePlayer == null || mc.getRenderViewEntity() != mc.thePlayer) return;

        double x = xSetting.getValue();
        double y = ySetting.getValue();
        double z = zSetting.getValue();
        if (x == 0.0D && y == 0.0D && z == 0.0D) return;
        GlStateManager.translate((float) x, (float) y, (float) z);
    }

    @Override
    public String getTag() {
        return String.format("%.1f", distanceSetting.getValue());
    }

    @Override
    public void onEnable() {
        distanceFailed = false;
        // The field is read again on the first tick, so the value captured is the one that was
        // in use before this module touched it.
        distanceField = null;
    }

    @Override
    public void onDisable() {
        if (distanceField == null || distanceFailed) return;
        try {
            distanceField.setFloat(mc.entityRenderer, savedDistance);
        } catch (Throwable ignored) {
            distanceFailed = true;
        }
    }
}
