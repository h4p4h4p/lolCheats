package com.twocrit.module;

import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Brightens the world with gamma or a client-side Night Vision effect.
 *
 * <p>Gamma writes the game's brightness option and puts the old value back when the module is
 * disabled or the mode changes. Night Vision adds the potion effect to the local player only:
 * no packet is involved, so the server never learns about it. The effect is re-added if the
 * server clears the player's effects (a respawn or a world change), and only an effect this
 * module added is removed again, so a real potion's Night Vision is left alone.</p>
 */
public class Fullbright extends Module {

    public static final String MODE_GAMMA = "Gamma";
    public static final String MODE_NIGHT_VISION = "Night Vision";

    /** The effect is removed on disable, so its timer must not run out while enabled. */
    private static final int NIGHT_VISION_TICKS = Integer.MAX_VALUE;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_GAMMA, MODE_NIGHT_VISION}, 0);
    private final SliderSetting gammaSetting = new SliderSetting("Gamma", 100, 0.5, 100, 0.5);

    private final Minecraft mc = Minecraft.getMinecraft();

    private float oldGamma;
    /** The mode currently applied, so a mode switch can undo the old one first. */
    private String appliedMode;
    /** The exact effect this module added, so a real potion's Night Vision is not removed. */
    private PotionEffect nightVisionEffect;

    public Fullbright() {
        super("Fullbright", Category.VISUALS);
        settings.add(modeSetting);
        settings.add(gammaSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        applyMode(mode());
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_GAMMA : mode;
    }

    private void applyMode(String mode) {
        if (!mode.equals(appliedMode)) {
            revert(appliedMode);
            appliedMode = mode;
            if (MODE_GAMMA.equals(mode) && mc.gameSettings != null) {
                oldGamma = mc.gameSettings.gammaSetting;
            }
        }

        if (MODE_GAMMA.equals(mode)) {
            if (mc.gameSettings != null) {
                mc.gameSettings.gammaSetting = (float) gammaSetting.getValue();
            }
        } else {
            applyNightVision();
        }
    }

    private void revert(String mode) {
        if (MODE_GAMMA.equals(mode)) {
            if (mc.gameSettings != null) mc.gameSettings.gammaSetting = oldGamma;
        } else if (MODE_NIGHT_VISION.equals(mode)) {
            removeNightVision();
        }
    }

    private void applyNightVision() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        if (player.getActivePotionEffect(Potion.nightVision) != null) return;
        PotionEffect effect = new PotionEffect(Potion.nightVision.id, NIGHT_VISION_TICKS,
                0, true, false);
        player.addPotionEffect(effect);
        nightVisionEffect = effect;
    }

    private void removeNightVision() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && nightVisionEffect != null
                && player.getActivePotionEffect(Potion.nightVision) == nightVisionEffect) {
            player.removePotionEffect(Potion.nightVision.id);
        }
        nightVisionEffect = null;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == gammaSetting) return MODE_GAMMA.equals(mode());
        return true;
    }

    @Override
    public String getTag() {
        return mode();
    }

    @Override
    public void onEnable() {
        appliedMode = null;
        nightVisionEffect = null;
        applyMode(mode());
    }

    @Override
    public void onDisable() {
        revert(appliedMode);
        appliedMode = null;
        nightVisionEffect = null;
    }
}
