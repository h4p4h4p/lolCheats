package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Active potion effects, one line each: name, amplifier and time left. */
public class PotionsHudElement extends HudElement {

    private final Minecraft mc = Minecraft.getMinecraft();

    /**
     * One copy of the effect list per tick. Four reads per frame (visibility, width, height,
     * draw) used to copy the whole collection four times.
     */
    private List<PotionEffect> cached;
    private List<String> lines;
    private List<Integer> colors;
    private int cachedWidth;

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
        build();
        return cachedWidth;
    }

    @Override
    public int getHeight() {
        build();
        int count = lines.size();
        return count == 0 ? 0 : count * lineHeight();
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowPotions() && !effects().isEmpty();
    }

    /**
     * The editor only shows the row while Potions is selected in the HUD Elements dropdown.
     * Being selected is enough to position it with no active effects; isVisible() still
     * requires a non-empty effect list for normal play.
     */
    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowPotions();
    }

    /** The editor draws the row's name when it is empty; make that whole label draggable. */
    @Override
    public int getHitWidth() {
        return Math.max(super.getHitWidth(), RenderUtil.getGuiTextWidthInt(getDisplayName()));
    }

    @Override
    public void render(int x, int y) {
        build();
        int lineHeight = lineHeight();
        for (int row = 0; row < lines.size(); row++) {
            RenderUtil.drawGuiStringShadow(lines.get(row), x, y + row * lineHeight, colors.get(row));
        }
    }

    /** Rebuilt by the HUD manager once per tick. */
    public void invalidateCache() {
        cached = null;
        lines = null;
        colors = null;
        cachedWidth = 0;
    }

    private List<PotionEffect> effects() {
        build();
        return cached;
    }

    /**
     * Formats the effect rows once per tick. A frame used to format every effect three or
     * four times (visibility, width, height and the draw).
     */
    private void build() {
        if (cached != null) return;
        if (mc.thePlayer == null) {
            cached = Collections.emptyList();
        } else {
            Collection<PotionEffect> active = mc.thePlayer.getActivePotionEffects();
            cached = active == null || active.isEmpty()
                    ? Collections.emptyList() : new ArrayList<>(active);
        }

        lines = new ArrayList<>(cached.size());
        colors = new ArrayList<>(cached.size());
        for (PotionEffect effect : cached) {
            String line = text(effect);
            lines.add(line);
            colors.add(color(effect));
            cachedWidth = Math.max(cachedWidth, RenderUtil.getGuiTextWidthInt(line));
        }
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
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }
}
