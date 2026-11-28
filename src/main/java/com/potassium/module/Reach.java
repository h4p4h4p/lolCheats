package com.potassium.module;

import com.potassium.settings.SliderSetting;
import net.minecraftforge.common.MinecraftForge;

/**
 * Reach: extends the aura's attack ray past vanilla's 3.0 block limit. OpenAdjust keeps the
 * range in a module so every combat feature reads the same number instead of each one carrying
 * its own; KillAura's Reach slider remains the floor and this setting raises it while it is on.
 *
 * <p>The block-interaction reach is left alone: in 1.8.9 it is computed inside
 * {@code PlayerControllerMP.getBlockReachDistance}, which this client has no hook into, so a
 * longer block reach here would only be a claim the server never sees.</p>
 */
public class Reach extends Module {

    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 3.2, 3.0, 6.0, 0.05);

    private static Reach instance;

    public Reach() {
        super("Reach", Category.COMBAT);
        settings.add(rangeSetting);
        instance = this;
        MinecraftForge.EVENT_BUS.register(this);
    }

    /** The configured reach while the module is on, otherwise the caller's own value. */
    public static double extend(double original) {
        Reach reach = instance;
        if (reach == null || !reach.isEnabled()) return original;
        return Math.max(original, reach.rangeSetting.getValue());
    }

    @Override
    public String getTag() {
        return String.format("%.2f", rangeSetting.getValue());
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
