package com.twocrit.module;

import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Locale;

/**
 * Compact target readout based on Raven bS: the aura target name, health and optional win or
 * loss letter, above a delayed health bar. The target is held for 400 ms and then fades out
 * over 400 ms. The HUD element owns the position and the generic HUD scale.
 */
public class TargetInfo extends Module {

    private static final long HOLD_MS = 400L;
    private static final long FADE_MS = 400L;

    private static final float PAD = 4.0F;
    private static final float BAR_HEIGHT = 5.0F;
    private static final float BAR_GAP = 2.0F;
    private static final int MODERN_BACKGROUND = 0xE6111318;

    private static final String MODE_MODERN = "Modern";
    private static final String MODE_LEGACY = "Legacy";

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_MODERN, MODE_LEGACY}, 0);
    private final BooleanSetting statusSetting = new BooleanSetting("Show Win or Loss", true);
    private final BooleanSetting traditionalHealthSetting =
            new BooleanSetting("Traditional Health Color", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    private EntityLivingBase lastTarget;
    private long lastSeen;

    private EntityLivingBase healthTarget;
    private float healthFrom = 1.0F;
    private float healthTo = 1.0F;
    private long healthStart;

    public TargetInfo() {
        super("TargetInfo", Category.VISUALS);
        settings.add(modeSetting);
        settings.add(statusSetting);
        settings.add(traditionalHealthSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null
                || mc.currentScreen != null) {
            reset();
            return;
        }

        Aura aura = Aura.instance();
        EntityLivingBase current = aura != null && aura.isEnabled() ? aura.getTarget() : null;
        long now = System.currentTimeMillis();
        if (current != null && current.isEntityAlive()) {
            lastTarget = current;
            lastSeen = now;
        } else if (lastTarget != null
                && (lastTarget.worldObj != mc.theWorld || now - lastSeen > HOLD_MS + FADE_MS)) {
            lastTarget = null;
        }
    }

    /** The target that should be shown now, or null once the hold and fade have run out. */
    public EntityLivingBase getHeldTarget() {
        if (!isEnabled() || lastTarget == null) return null;
        if (lastTarget.worldObj != mc.theWorld
                || System.currentTimeMillis() - lastSeen > HOLD_MS + FADE_MS) {
            reset();
            return null;
        }
        return lastTarget;
    }

    /** Full opacity while the aura holds the target, then a short fade. */
    public float getAlpha() {
        long since = System.currentTimeMillis() - lastSeen;
        if (since <= HOLD_MS) return 1.0F;
        return Math.max(0.0F, Math.min(1.0F, 1.0F - (since - HOLD_MS) / (float) FADE_MS));
    }

    /** Width of the card for the current target, or for the editor placeholder. */
    public float getPanelWidth(EntityLivingBase target) {
        String text = displayText(target);
        float width = GuiFont.width(text, false) + PAD * 2.0F;
        String status = status(target);
        if (status != null) width += 4.0F + GuiFont.width(status, true);
        return Math.max(60.0F, width);
    }

    public float getPanelHeight() {
        return PAD + GuiFont.height() + BAR_GAP + BAR_HEIGHT + PAD;
    }

    /** Draws the real panel at the HUD element's top-left corner. */
    public void renderAt(EntityLivingBase target, int originX, int originY, float alpha) {
        String text = displayText(target);
        String status = status(target);
        float width = getPanelWidth(target);
        float height = getPanelHeight();
        float barWidth = width - PAD * 2.0F;

        boolean modern = MODE_MODERN.equals(modeSetting.getValue());
        if (modern) {
            RenderUtil.drawRoundedRect(originX, originY, width, height, 4.0F,
                    RenderUtil.withAlpha(MODERN_BACKGROUND, alpha));
        } else {
            drawLegacyOutline(originX, originY, width, height, alpha);
        }

        float textY = originY + PAD;
        float barX = originX + PAD;
        float barY = textY + GuiFont.height() + BAR_GAP;
        RenderUtil.drawRoundedRect(barX, barY, barWidth, BAR_HEIGHT, 2.0F,
                RenderUtil.withAlpha(0x90000000, alpha));

        float health = healthFraction(target);
        int healthColor = traditionalHealthSetting.getValue()
                ? RenderUtil.healthColor(health) : Theme.ACCENT;
        RenderUtil.drawRoundedRect(barX, barY, barWidth * health, BAR_HEIGHT, 2.0F,
                RenderUtil.withAlpha(healthColor, alpha));

        RenderUtil.drawGuiStringShadow(text, originX + PAD, textY,
                RenderUtil.withAlpha(Theme.TEXT, alpha));
        if (status != null) {
            float statusX = originX + width - PAD - GuiFont.width(status, true);
            boolean win = win(target);
            RenderUtil.drawGuiStringBold(status, statusX, textY,
                    RenderUtil.withAlpha(win ? 0xFF55FF55 : 0xFFFF5555, alpha));
        }
    }

    /** Shown only in the HUD editor when there is no target to display. */
    public void renderPlaceholder(int originX, int originY) {
        String text = "TargetInfo 20.0";
        float width = Math.max(60.0F, GuiFont.width(text, false) + PAD * 2.0F);
        float height = getPanelHeight();
        float barWidth = width - PAD * 2.0F;

        if (MODE_MODERN.equals(modeSetting.getValue())) {
            RenderUtil.drawRoundedRect(originX, originY, width, height, 4.0F,
                    MODERN_BACKGROUND);
        } else {
            drawLegacyOutline(originX, originY, width, height, 1.0F);
        }
        float textY = originY + PAD;
        float barY = textY + GuiFont.height() + BAR_GAP;
        RenderUtil.drawRoundedRect(originX + PAD, barY, barWidth, BAR_HEIGHT, 2.0F,
                0x90000000);
        RenderUtil.drawRoundedRect(originX + PAD, barY, barWidth * 0.6F,
                BAR_HEIGHT, 2.0F, Theme.ACCENT);
        RenderUtil.drawGuiStringShadow(text, originX + PAD, textY, Theme.TEXT);
    }

    private void drawLegacyOutline(float x, float y, float width, float height,
                                   float alpha) {
        int color = RenderUtil.withAlpha(0x80FFFFFF, alpha);
        RenderUtil.drawRect(x, y, width, 1.0F, color);
        RenderUtil.drawRect(x, y + height - 1.0F, width, 1.0F, color);
        RenderUtil.drawRect(x, y, 1.0F, height, color);
        RenderUtil.drawRect(x + width - 1.0F, y, 1.0F, height, color);
    }

    private String displayText(EntityLivingBase target) {
        if (target == null) return "TargetInfo 20.0";
        return target.getName() + " " + String.format(Locale.ROOT, "%.1f",
                Math.max(0.0F, target.getHealth()));
    }

    private String status(EntityLivingBase target) {
        if (!statusSetting.getValue() || target == null) return null;
        return win(target) ? "W" : "L";
    }

    /**
     * The letter compares what each side can still take, not raw health. Armor keeps a share
     * of every hit, so a player with the same health is not the same opponent without it.
     * 1.8.9 keeps 4% of a hit per armor point, up to 80%, the same estimate Aura uses.
     */
    private boolean win(EntityLivingBase target) {
        if (mc.thePlayer == null) return false;
        return effectiveHealth(target) <= effectiveHealth(mc.thePlayer);
    }

    /** Health as if the worn armor had already absorbed its share: health divided by the kept damage. */
    private float effectiveHealth(EntityLivingBase entity) {
        float health = Math.max(0.0F, entity.getHealth());
        float keep = (25.0F - Math.min(20, Math.max(0, entity.getTotalArmorValue()))) / 25.0F;
        return health / keep;
    }

    private float rawHealth(EntityLivingBase target) {
        return target == null || target.getMaxHealth() <= 0.0F ? 0.0F
                : Math.max(0.0F, Math.min(1.0F, target.getHealth() / target.getMaxHealth()));
    }

    private float healthFraction(EntityLivingBase target) {
        float raw = rawHealth(target);
        long now = System.currentTimeMillis();
        if (target != healthTarget) {
            healthTarget = target;
            healthFrom = raw;
            healthTo = raw;
            healthStart = now;
            return raw;
        }
        if (raw != healthTo) {
            healthFrom = currentHealth(now);
            healthTo = raw;
            healthStart = now;
        }
        return currentHealth(now);
    }

    private float currentHealth(long now) {
        long duration = MODE_MODERN.equals(modeSetting.getValue()) ? 500L : 350L;
        float progress = Math.min(1.0F, (now - healthStart) / (float) duration);
        float eased = 1.0F - (1.0F - progress) * (1.0F - progress) * (1.0F - progress);
        return healthFrom + (healthTo - healthFrom) * eased;
    }

    private void reset() {
        lastTarget = null;
        lastSeen = 0L;
        healthTarget = null;
        healthFrom = 1.0F;
        healthTo = 1.0F;
        healthStart = 0L;
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }
}
