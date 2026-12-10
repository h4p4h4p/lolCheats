package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** The enabled-module list, right-aligned like the old fixed one but movable. */
public class ModuleListHudElement extends HudElement {

    private static final int LINE_GAP = 1;
    /** Short enough that a toggle still feels instant, long enough to read as motion. */
    private static final float FADE_SECONDS = 0.18F;
    /** How far a row travels while fading in or out, in scaled pixels. */
    private static final float SLIDE_PIXELS = 4.0F;

    private final Minecraft mc = Minecraft.getMinecraft();

    /**
     * The right edge the list is anchored to, which is what a drag places.
     *
     * <p>Keeping the right edge instead of the left one is what pins the list to the top right
     * corner: every row is right-aligned, so a module appearing or leaving changes the width.
     * Anchored on the left, that change would slide the whole list sideways, which is what
     * made the corner wander when modules were toggled.</p>
     */
    private int rightEdge = Integer.MIN_VALUE;

    /**
     * Rows and their measured width, rebuilt once a tick instead of once per read.
     *
     * <p>One frame asks for the list four times (visibility, width, height and the draw
     * itself), and every one of those walked the modules and measured every row with the font.
     * The list can only change when a module is toggled or a HUD setting moves, so a tick is
     * the right refresh interval: a toggle shows up on the next frame either way.</p>
     */
    private List<Row> cachedRows;
    private int cachedWidth = -1;
    private int cachedHeight = -1;

    /**
     * Per-module fade, 0 to 1. Entries outlive the enabled list so a module that just went off
     * can fade out; the rows pass drops them once they reach zero.
     */
    private final Map<Module, Float> progress = new IdentityHashMap<Module, Float>();
    private long lastFrameNanos;

    public ModuleListHudElement() {
        // No stored edge until the user drags it: the default follows the right screen edge.
        y = 2;
    }

    @Override
    public String getId() {
        return "modulelist";
    }

    @Override
    public String getDisplayName() {
        return "Module List";
    }

    @Override
    public int getX() {
        if (rightEdge != Integer.MIN_VALUE) return rightEdge - getScaledWidth();
        ScaledResolution sr = new ScaledResolution(mc);
        return Math.max(2, sr.getScaledWidth() - 2 - getScaledWidth());
    }

    /** Dragging grabs the left edge; the right edge it lands on is what gets kept. */
    @Override
    public void setX(int x) {
        rightEdge = x + getScaledWidth();
    }

    /** Places the list by the corner it is anchored to. */
    public void setRightEdge(int right) {
        rightEdge = right;
    }

    public int getStoredRightEdge() {
        return rightEdge == Integer.MIN_VALUE ? getX() + getScaledWidth() : rightEdge;
    }

    /** Until it is dragged, the list keeps following the right screen edge. */
    @Override
    public boolean hasStoredPosition() {
        return rightEdge != Integer.MIN_VALUE;
    }

    @Override
    public int getStoredX() {
        return getX();
    }

    /** Drops the cached rows; the HUD calls this once per tick. */
    public void invalidateCache() {
        cachedRows = null;
        cachedWidth = -1;
        cachedHeight = -1;
    }

    @Override
    public int getWidth() {
        if (cachedWidth < 0) {
            int widest = 0;
            for (Row row : rows()) {
                widest = Math.max(widest, row.width);
            }
            cachedWidth = widest;
        }
        return cachedWidth;
    }

    @Override
    public int getHeight() {
        if (cachedHeight < 0) {
            int count = rows().size();
            cachedHeight = count == 0 ? 0
                    : count * (RenderUtil.getGuiTextHeightInt() + LINE_GAP) - LINE_GAP;
        }
        return cachedHeight;
    }

    @Override
    public boolean isVisible() {
        HUD hud = hudModule();
        return hud != null && hud.isEnabled() && hud.shouldShowModuleList() && !rows().isEmpty();
    }

    @Override
    public boolean isEnabled() {
        HUD hud = hudModule();
        return hud != null && hud.shouldShowModuleList();
    }

    @Override
    public void render(int x, int y) {
        updateAnimations();
        List<Row> rows = rows();
        int widest = getWidth();
        int lineHeight = RenderUtil.getGuiTextHeightInt() + LINE_GAP;

        for (Row row : rows) {
            float visible = progressOf(row.module);
            if (visible > 0.001F) {
                int rowX = x + widest - row.width;
                // New rows slide in from the right edge while they fade in.
                float slide = (1.0F - visible) * SLIDE_PIXELS;
                RenderUtil.drawGuiStringShadow(row.name, rowX + slide, y,
                        RenderUtil.withAlpha(Theme.ACCENT, visible));
                if (row.suffixWidth > 0) {
                    RenderUtil.drawGuiStringShadow(row.suffix, rowX + slide + row.nameWidth, y,
                            RenderUtil.withAlpha(Theme.TEXT_GRAY, visible));
                }
            }
            y += lineHeight;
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
        HUD hud = hudModule();
        if (hud == null) return Collections.emptyList();
        boolean hideTags = hud.shouldHideTags();
        boolean dumbNames = hud.shouldUseDumbNames();
        List<Row> rows = new ArrayList<Row>();
        for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
            boolean shown = module.isEnabled();
            // A row that is fading out is kept until its progress reaches zero.
            if (!shown && !progress.containsKey(module)) continue;
            String tag = hideTags ? null : module.getTag();
            String name = dumbNames ? DumbNames.of(module.getName()) : NameFormat.module(module);
            rows.add(new Row(module, name, tag == null || tag.isEmpty() ? "" : " " + tag, shown));
        }
        // Adjust's list is widest-first, and equal widths keep registration order (stable sort).
        rows.sort((a, b) -> Integer.compare(b.width, a.width));
        List<Row> built = Collections.unmodifiableList(rows);
        cachedRows = built;
        return built;
    }

    private HUD hudModule() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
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
}
