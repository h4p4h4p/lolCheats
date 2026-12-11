package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.DumbNames;
import com.twocrit.util.GuiFont;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The enabled-module list, right-aligned and drawn by its own module.
 *
 * <p>It used to be a HUD element, so it followed the HUD's toggle and settings. It is now a
 * module of its own: its toggle, filters, position and scale live here and it draws even when
 * the HUD is switched off.</p>
 */
public class ArrayListModule extends Module {

    private static final int LINE_GAP = 1;
    /** Short enough that a toggle still feels instant, long enough to read as motion. */
    private static final float FADE_SECONDS = 0.18F;
    /** How far a row travels while fading in or out, in scaled pixels. */
    private static final float SLIDE_PIXELS = 4.0F;

    private final BooleanSetting hideTagsSetting = new BooleanSetting("Hide Tags", false);
    private final BooleanSetting hideRenderModulesSetting =
            new BooleanSetting("Hide Render Modules", false);
    private final BooleanSetting hidePlayerModulesSetting =
            new BooleanSetting("Hide Player Modules", false);
    private final BooleanSetting dumbNamesSetting =
            new BooleanSetting("Dumb Names", "DumbNames", false);
    /** Distance of the list's right edge from the right edge of the screen. */
    private final SliderSetting xSetting = new SliderSetting("X Offset", "X", 2, 0, 1000, 1);
    private final SliderSetting ySetting = new SliderSetting("Y", 2, 0, 1000, 1);
    private final SliderSetting scaleSetting = new SliderSetting("Scale", 100, 50, 300, 5);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Rows and their measured width, rebuilt once a tick instead of once per read. */
    private List<Row> cachedRows;

    /**
     * Per-module fade, 0 to 1. Entries outlive the enabled list so a module that just went off
     * can fade out; the rows pass drops them once they reach zero.
     */
    private final Map<Module, Float> progress = new IdentityHashMap<Module, Float>();
    private long lastFrameNanos;

    public ArrayListModule() {
        super("Array List", Category.RENDER);
        settings.add(hideTagsSetting);
        settings.add(hideRenderModulesSetting);
        settings.add(hidePlayerModulesSetting);
        settings.add(dumbNamesSetting);
        settings.add(xSetting);
        settings.add(ySetting);
        settings.add(scaleSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRender(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.TEXT) return;
        if (!isEnabled()) return;
        // Any screen covers the game, and the F3 overlay uses the same screen space.
        if (mc.currentScreen != null || mc.gameSettings.showDebugInfo) return;

        GuiFont.beginBatch();
        try {
            drawRows();
        } finally {
            GuiFont.endBatch();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        cachedRows = null;
    }

    private void drawRows() {
        List<Row> rows = rows();
        if (rows.isEmpty()) return;
        updateAnimations();

        ScaledResolution sr = new ScaledResolution(mc);
        float right = Math.max(0.0F, sr.getScaledWidth() - (float) xSetting.getValue());
        float top = Math.max(0.0F, (float) ySetting.getValue());
        float scale = (float) (scaleSetting.getValue() / 100.0D);

        // Scale about the top-right corner, so a scaled list stays pinned to its edge.
        boolean scaled = scale != 1.0F;
        if (scaled) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(right, top, 0.0F);
            GlStateManager.scale(scale, scale, 1.0F);
            GlStateManager.translate(-right, -top, 0.0F);
        }
        try {
            int lineHeight = RenderUtil.getGuiTextHeightInt() + LINE_GAP;
            float y = top;
            for (Row row : rows) {
                float visible = progressOf(row.module);
                if (visible > 0.001F) {
                    // Rows are right-aligned; a new one slides in from the right edge.
                    float slide = (1.0F - visible) * SLIDE_PIXELS;
                    float rowX = right - row.width + slide;
                    RenderUtil.drawGuiStringShadow(row.name, rowX, y,
                            RenderUtil.withAlpha(Theme.ACCENT, visible));
                    if (row.suffixWidth > 0) {
                        RenderUtil.drawGuiStringShadow(row.suffix, rowX + row.nameWidth, y,
                                RenderUtil.withAlpha(Theme.TEXT_GRAY, visible));
                    }
                }
                y += lineHeight;
            }
        } finally {
            if (scaled) GlStateManager.popMatrix();
        }
    }

    /** Moves every row toward its target opacity once per frame, not once per tick. */
    private void updateAnimations() {
        long now = System.nanoTime();
        float delta = lastFrameNanos == 0L ? 1.0F / 60.0F
                : Math.min(0.1F, (now - lastFrameNanos) / 1.0E9F);
        lastFrameNanos = now;
        float step = delta / FADE_SECONDS;

        for (Row row : rows()) {
            float current = progressOf(row.module);
            float target = row.shown ? 1.0F : 0.0F;
            if (current < target) current = Math.min(target, current + step);
            else if (current > target) current = Math.max(target, current - step);

            if (current <= 0.0F && !row.shown) progress.remove(row.module);
            else progress.put(row.module, current);
        }
    }

    private float progressOf(Module module) {
        Float value = progress.get(module);
        return value == null ? 0.0F : value;
    }

    private List<Row> rows() {
        if (cachedRows != null) return cachedRows;
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) {
            return Collections.emptyList();
        }
        boolean hideTags = hideTagsSetting.getValue();
        boolean hideRender = hideRenderModulesSetting.getValue();
        boolean hidePlayer = hidePlayerModulesSetting.getValue();
        boolean dumbNames = dumbNamesSetting.getValue();
        List<Row> rows = new ArrayList<Row>();
        for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
            if (hideRender && module.getCategory() == Category.RENDER) continue;
            if (hidePlayer && module.getCategory() == Category.PLAYER) continue;
            boolean shown = module.isEnabled();
            // A row that is fading out is kept until its progress reaches zero.
            if (!shown && !progress.containsKey(module)) continue;
            String tag = hideTags ? null : module.getTag();
            String name = dumbNames ? DumbNames.of(module.getName())
                    : NameFormat.moduleSpaced(module);
            rows.add(new Row(module, name, tag == null || tag.isEmpty() ? "" : " " + tag, shown));
        }
        // Widest first, and equal widths keep registration order (stable sort).
        rows.sort((a, b) -> Integer.compare(b.width, a.width));
        List<Row> built = Collections.unmodifiableList(rows);
        cachedRows = built;
        return built;
    }

    private static final class Row {
        private final Module module;
        private final String name;
        private final String suffix;
        private final boolean shown;
        // Measured when the tick cache is built, so a frame never scans a row's text again.
        private final int nameWidth;
        private final int suffixWidth;
        private final int width;

        private Row(Module module, String name, String suffix, boolean shown) {
            this.module = module;
            this.name = name;
            this.suffix = suffix;
            this.shown = shown;
            this.nameWidth = RenderUtil.getGuiTextWidthInt(name);
            this.suffixWidth = RenderUtil.getGuiTextWidthInt(suffix);
            this.width = nameWidth + suffixWidth;
        }
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        cachedRows = null;
        progress.clear();
        lastFrameNanos = 0L;
    }
}
