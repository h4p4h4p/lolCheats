package com.potassium.hud;

import com.potassium.Potassium;
import com.potassium.gui.Theme;
import com.potassium.module.HUD;
import com.potassium.module.Module;
import com.potassium.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** Active potion effects, one line each: name, amplifier and time left. */
public class PotionsHudElement extends HudElement {

    private final Minecraft mc = Minecraft.getMinecraft();

    public PotionsHudElement() {
        x = 2;
        y = 56;
    }

    @Override
    public String getId() {
        return "potions";
    }

    @Override
    public String getDisplayName() {
        return "Potions";
    }

    @Override
    public int getWidth() {
        int width = 0;
        for (PotionEffect effect : effects()) {
            width = Math.max(width, RenderUtil.getGuiTextWidthInt(text(effect)));
        }
        return width;
    }

    @Override
    public int getHeight() {
        int count = effects().size();
        return count == 0 ? 0 : count * lineHeight();
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowPotions() && !effects().isEmpty();
    }

    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowPotions();
    }

    @Override
    public void render(int x, int y) {
        int lineHeight = lineHeight();
        int row = 0;
        for (PotionEffect effect : effects()) {
            RenderUtil.drawGuiStringShadow(text(effect), x, y + row * lineHeight, color(effect));
            row++;
        }
    }

    private List<PotionEffect> effects() {
        if (mc.thePlayer == null) return new ArrayList<>();
        Collection<PotionEffect> active = mc.thePlayer.getActivePotionEffects();
        return active == null ? new ArrayList<>() : new ArrayList<>(active);
    }

    private String text(PotionEffect effect) {
        String name = I18n.format(effect.getEffectName());
        if (effect.getAmplifier() > 0) name = name + " " + roman(effect.getAmplifier() + 1);
        int seconds = Math.max(0, effect.getDuration() / 20);
        return name + " " + String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private int color(PotionEffect effect) {
        if (effect.getPotionID() < 0 || effect.getPotionID() >= Potion.potionTypes.length) {
            return Theme.TEXT;
        }
        Potion potion = Potion.potionTypes[effect.getPotionID()];
        return potion == null ? Theme.TEXT : (0xFF000000 | potion.getLiquidColor());
    }

    private static int lineHeight() {
        return RenderUtil.getGuiTextHeightInt() + 1;
    }

    /** Amplifiers only go a few names deep; anything past ten reads as a number. */
    private static String roman(int value) {
        switch (value) {
            case 2: return "II";
            case 3: return "III";
            case 4: return "IV";
            case 5: return "V";
            case 6: return "VI";
            case 7: return "VII";
            case 8: return "VIII";
            case 9: return "IX";
            case 10: return "X";
            default: return Integer.toString(value);
        }
    }

    private HUD hudModule() {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return null;
        Module module = Potassium.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
