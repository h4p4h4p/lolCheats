package com.twocrit.module;

import com.twocrit.settings.ColorSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Radium's WorldColor: one Light Map colour tints the world's light map.
 *
 * <p>Vanilla rebuilds the 16x16 light map texture at the start of the world render. Forge has
 * no event for the light map itself, so the texture is filled with the chosen colour right
 * after vanilla's rebuild, at {@code CameraSetup}, before the terrain is drawn. Every pixel
 * is set to the same ARGB value, the way Radium fills its light map array, so the whole
 * world takes the tint and full brightness.</p>
 */
public class WorldTint extends Module {

    private final ColorSetting lightMapSetting = new ColorSetting("Light Map", 0xFFFF8080);

    private final Minecraft mc = Minecraft.getMinecraft();
    private EntityRenderer cachedRenderer;
    private DynamicTexture lightmapTexture;
    private Field lightmapUpdateField;
    private boolean fieldsResolved;

    public WorldTint() {
        super("WorldTint", Category.VISUALS);
        settings.add(lightMapSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onCameraSetup(EntityViewRenderEvent.CameraSetup event) {
        if (!isEnabled() || event.renderer != mc.entityRenderer || mc.theWorld == null) return;
        DynamicTexture texture = lightmap();
        if (texture == null) return;
        Arrays.fill(texture.getTextureData(), lightMapSetting.getValue());
        texture.updateDynamicTexture();
    }

    /** Looks up vanilla's light map fields once for each entity renderer. */
    private DynamicTexture lightmap() {
        EntityRenderer renderer = mc.entityRenderer;
        if (renderer == null) return null;
        if (renderer != cachedRenderer) {
            cachedRenderer = renderer;
            lightmapTexture = null;
            lightmapUpdateField = null;
            fieldsResolved = false;
        }
        if (!fieldsResolved) {
            fieldsResolved = true;
            Field textureField = findField("lightmapTexture");
            lightmapUpdateField = findField("lightmapUpdateNeeded");
            try {
                if (textureField != null) {
                    lightmapTexture = (DynamicTexture) textureField.get(renderer);
                }
            } catch (Throwable ignored) {
                lightmapTexture = null;
            }
        }
        return lightmapTexture;
    }

    /** Tries the runtime-remapped field name first, then the plain MCP name in development. */
    private static Field findField(String name) {
        try {
            String[] remapped = ObfuscationReflectionHelper.remapFieldNames(
                    EntityRenderer.class.getName(), name);
            Field field = ReflectionHelper.findField(EntityRenderer.class, remapped);
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
        }
        try {
            Field field = ReflectionHelper.findField(EntityRenderer.class, name);
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        // Make vanilla rebuild the light map on its next world render so the tint goes away.
        if (mc.entityRenderer == null || mc.entityRenderer != cachedRenderer) return;
        if (lightmapUpdateField == null) return;
        try {
            lightmapUpdateField.setBoolean(mc.entityRenderer, true);
        } catch (Throwable ignored) {
        }
    }
}
