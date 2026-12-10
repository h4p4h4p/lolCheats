package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.command.CommandManager;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Owns the HUD elements and the live values the text tokens read.
 *
 * Watermark and module list keep their HUD module toggles; every element has its own
 * position, which on-canvas editing moves and the config persists. Text elements are a
 * dynamic list so the user can place any number of lines.
 */
public class HudManager {

    /** The speed is averaged over a short window of real time, not a fixed tick count. */
    private static final long BPS_WINDOW_NANOS = 250_000_000L;
    /** A tick that arrives later than this means the game was paused or stalled. */
    private static final long BPS_MAX_TICK_NANOS = 500_000_000L;
    /** Enough for the Timer module's maximum of ten times vanilla, plus slack. */
    private static final int BPS_MAX_SAMPLES = 256;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final WatermarkHudElement watermark = new WatermarkHudElement();
    private final ModuleListHudElement moduleList = new ModuleListHudElement();
    private final HotkeysHudElement hotkeys = new HotkeysHudElement(watermark);
    private final FpsHudElement fps = new FpsHudElement();
    private final BpsHudElement bps = new BpsHudElement(this);
    private final PingHudElement ping = new PingHudElement();
    private final TpsHudElement tps = new TpsHudElement(this);
    private final ScaffoldBlocksHudElement scaffoldBlocks = new ScaffoldBlocksHudElement();
    private final BlinkTextHudElement blinkText = new BlinkTextHudElement();
    private final ArmorHudElement armor = new ArmorHudElement();
    private final PotionsHudElement potions = new PotionsHudElement();
    private final KeystrokesHudElement keystrokes = new KeystrokesHudElement();
    private final TargetInfoHudElement targetInfo = new TargetInfoHudElement();
    private final List<TextHudElement> texts = new ArrayList<>();
    private final List<HudElement> elements = new ArrayList<>();
    /** One visibility read per element per frame; the draw pass used to repeat it. */
    private boolean[] visibleCache = new boolean[0];

    private final double[] sampleDistances = new double[BPS_MAX_SAMPLES];
    private final long[] sampleDurations = new long[BPS_MAX_SAMPLES];
    private final long[] sampleTimes = new long[BPS_MAX_SAMPLES];
    private int sampleIndex;
    private int sampleCount;
    private double blocksPerSecond;
    private double lastX;
    private double lastZ;
    private long lastSampleTime;
    private boolean hasLast;
    private long lastTickNanos;
    private double tpsValue = 20.0D;
    private int textCounter;

    public HudManager() {
        elements.add(watermark);
        elements.add(moduleList);
        elements.add(hotkeys);
        elements.add(fps);
        elements.add(bps);
        elements.add(ping);
        elements.add(tps);
        elements.add(scaffoldBlocks);
        elements.add(armor);
        elements.add(potions);
        elements.add(keystrokes);
        elements.add(blinkText);
        elements.add(targetInfo);
        MinecraftForge.EVENT_BUS.register(this);
    }

    public WatermarkHudElement getWatermark() {
        return watermark;
    }

    public ModuleListHudElement getModuleList() {
        return moduleList;
    }

    public HotkeysHudElement getHotkeys() {
        return hotkeys;
    }

    public FpsHudElement getFps() {
        return fps;
    }

    public BpsHudElement getBps() {
        return bps;
    }

    public PingHudElement getPing() {
        return ping;
    }

    public TpsHudElement getTps() {
        return tps;
    }

    public ScaffoldBlocksHudElement getScaffoldBlocks() {
        return scaffoldBlocks;
    }

    public BlinkTextHudElement getBlinkText() {
        return blinkText;
    }

    public ArmorHudElement getArmor() {
        return armor;
    }

    public PotionsHudElement getPotions() {
        return potions;
    }

    public KeystrokesHudElement getKeystrokes() {
        return keystrokes;
    }

    public TargetInfoHudElement getTargetInfo() {
        return targetInfo;
    }

    public List<TextHudElement> getTexts() {
        return texts;
    }

    public List<HudElement> getElements() {
        return elements;
    }

    public double getBlocksPerSecond() {
        return blocksPerSecond;
    }

    /** Client tick rate, smoothed so one late frame does not make the HUD flicker. */
    public double getTicksPerSecond() {
        return tpsValue;
    }

    public void clearTexts() {
        for (TextHudElement text : texts) elements.remove(text);
        texts.clear();
        textCounter = 0;
    }

    public TextHudElement addText(String value, int x, int y) {
        TextHudElement element = new TextHudElement(this, "text" + textCounter++, value, x, y);
        texts.add(element);
        elements.add(element);
        return element;
    }

    public void render() {
        HUD hud = hudModule();
        if (hud != null && !CommandManager.rainbow) hud.applyAccent();

        // One state snapshot for the whole HUD instead of one per text string; the per-string
        // glGet snapshot was the largest frame cost with OptiFine installed.
        if (visibleCache.length != elements.size()) visibleCache = new boolean[elements.size()];
        for (int i = 0; i < visibleCache.length; i++) {
            visibleCache[i] = elements.get(i).isVisible();
        }

        GuiFont.beginBatch();
        try {
            // Shadows first, then all text, so one element's shadow can never cover another
            // element's text when the user places two HUD rows close together.
            for (int i = 0; i < visibleCache.length; i++) {
                if (visibleCache[i]) drawScaledShadow(elements.get(i));
            }
            for (int i = 0; i < visibleCache.length; i++) {
                if (visibleCache[i]) renderScaled(elements.get(i));
            }
        } finally {
            GuiFont.endBatch();
        }
    }

    /** Called while editing, which draws hidden elements too so they can be positioned. */
    public void renderEditable(HudElement element) {
        drawScaledShadow(element);
        renderScaled(element);
    }

    private void drawScaledShadow(HudElement element) {
        float scale = element.getScale();
        if (scale == 1.0f) {
            drawShadow(element);
            return;
        }
        pushScale(element, scale);
        try {
            drawShadow(element);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void renderScaled(HudElement element) {
        float scale = element.getScale();
        if (scale == 1.0f) {
            element.render(element.getX(), element.getY());
            return;
        }
        pushScale(element, scale);
        try {
            element.render(element.getX(), element.getY());
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void pushScale(HudElement element, float scale) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(element.getX(), element.getY(), 0.0F);
        GlStateManager.scale(scale, scale, 1.0F);
        GlStateManager.translate(-element.getX(), -element.getY(), 0.0F);
    }

    /**
     * Puts the configured plate behind the element's text. None draws no backing at all.
     */
    private void drawShadow(HudElement element) {
        if (element.drawsOwnBackground()) return;
        int w = element.getWidth();
        int h = element.getHeight();
        if (w <= 0 || h <= 0) return;

        HUD hud = hudModule();
        if (hud != null && !hud.showsPanelBackground()) return;
        RenderUtil.drawHudShadow(element.getX(), element.getY(), w, h);
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }

    /** Replaces the supported tokens with their current values. */
    public String resolve(String template) {
        if (template == null || template.isEmpty()) return "";
        String out = template;
        out = out.replace("%fps%", Integer.toString(Minecraft.getDebugFPS()));
        out = out.replace("%bps%", String.format(Locale.ROOT, "%.2f", blocksPerSecond));
        out = out.replace("%server%", serverName());
        out = out.replace("%player%", playerName());
        out = out.replace("%version%", TwoCrit.VERSION);
        return out;
    }

    private String serverName() {
        return mc.getCurrentServerData() == null ? "Singleplayer" : mc.getCurrentServerData().serverIP;
    }

    private String playerName() {
        return mc.thePlayer != null ? mc.thePlayer.getName() : mc.getSession().getUsername();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        // The module list measures its rows once per tick; see ModuleListHudElement. The
        // potion rows also change on a tick-sized scale, not once per frame.
        moduleList.invalidateCache();
        potions.invalidateCache();

        long now = System.nanoTime();
        updateTps(now);

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            resetBps();
            hasLast = false;
            return;
        }

        if (!hasLast) {
            lastX = player.posX;
            lastZ = player.posZ;
            lastSampleTime = now;
            hasLast = true;
            return;
        }

        double distance = Math.hypot(player.posX - lastX, player.posZ - lastZ);
        long duration = now - lastSampleTime;
        lastX = player.posX;
        lastZ = player.posZ;
        lastSampleTime = now;

        // A teleport, dimension change or stalled game is not walking; start over rather
        // than let one huge step dominate the reading.
        if (duration <= 0L || duration > BPS_MAX_TICK_NANOS || distance > 10.0D) {
            resetBps();
            return;
        }

        sampleDistances[sampleIndex] = distance;
        sampleDurations[sampleIndex] = duration;
        sampleTimes[sampleIndex] = now;
        sampleIndex = (sampleIndex + 1) % BPS_MAX_SAMPLES;
        if (sampleCount < BPS_MAX_SAMPLES) sampleCount++;
        updateBlocksPerSecond(now);
    }

    /**
     * Divides the distance covered by the time it actually took. Counting ticks instead
     * would under-report whenever the Timer module raises the tick rate, and a stalled
     * frame would count as if no time had passed at all.
     */
    private void updateBlocksPerSecond(long now) {
        int oldest = (sampleIndex - sampleCount + BPS_MAX_SAMPLES) % BPS_MAX_SAMPLES;
        double distance = 0.0D;
        long windowStart = 0L;
        boolean found = false;

        for (int i = 0; i < sampleCount; i++) {
            int index = (oldest + i) % BPS_MAX_SAMPLES;
            if (now - sampleTimes[index] > BPS_WINDOW_NANOS) continue;
            if (!found) {
                found = true;
                windowStart = sampleTimes[index] - sampleDurations[index];
            }
            distance += sampleDistances[index];
        }

        if (!found) {
            blocksPerSecond = 0.0D;
            return;
        }

        long elapsed = now - windowStart;
        blocksPerSecond = elapsed > 0L ? distance * 1.0E9D / elapsed : 0.0D;
    }

    /**
     * Measures the client tick interval. The server's TPS is not exposed to the client, so
     * this is the rate the client is actually ticking at, which also follows the Timer module.
     */
    private void updateTps(long now) {
        if (lastTickNanos != 0L) {
            long delta = now - lastTickNanos;
            if (delta > 0L && delta < 1_000_000_000L) {
                double instant = Math.min(20.0D, 1.0E9D / delta);
                tpsValue += (instant - tpsValue) * 0.1D;
            } else if (delta >= 1_000_000_000L) {
                tpsValue = 20.0D;
            }
        }
        lastTickNanos = now;
    }

    private void resetBps() {
        sampleIndex = 0;
        sampleCount = 0;
        blocksPerSecond = 0.0D;
    }
}
