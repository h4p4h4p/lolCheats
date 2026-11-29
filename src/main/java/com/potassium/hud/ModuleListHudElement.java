package com.potassium.hud;

import com.potassium.Potassium;
import com.potassium.gui.Theme;
import com.potassium.module.HUD;
import com.potassium.module.Module;
import com.potassium.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The enabled-module list, right-aligned like the old fixed one but movable. */
public class ModuleListHudElement extends HudElement {

    private static final int LINE_GAP = 1;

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
        if (rightEdge != Integer.MIN_VALUE) return rightEdge - getWidth();
        ScaledResolution sr = new ScaledResolution(mc);
        return Math.max(2, sr.getScaledWidth() - 2 - getWidth());
    }

    /** Dragging grabs the left edge; the right edge it lands on is what gets kept. */
    @Override
    public void setX(int x) {
        rightEdge = x + getWidth();
    }

    /** Places the list by the corner it is anchored to. */
    public void setRightEdge(int right) {
        rightEdge = right;
    }

    public int getStoredRightEdge() {
        return rightEdge == Integer.MIN_VALUE ? getX() + getWidth() : rightEdge;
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
        List<Row> rows = rows();
        int widest = getWidth();
        for (Row row : rows) {
            int rowX = x + widest - row.width;
            RenderUtil.drawGuiStringShadow(row.name, rowX, y, Theme.ACCENT);
            if (row.suffixWidth > 0) {
                RenderUtil.drawGuiStringShadow(row.suffix, rowX + row.nameWidth, y, Theme.TEXT_GRAY);
            }
            y += RenderUtil.getGuiTextHeightInt() + LINE_GAP;
        }
    }

    private List<Row> rows() {
        if (cachedRows != null) return cachedRows;
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) {
            return Collections.emptyList();
        }
        HUD hud = hudModule();
        if (hud == null) return Collections.emptyList();
        boolean hideTags = hud.shouldHideTags();
        boolean dumbNames = hud.shouldUseDumbNames();
        List<Row> rows = new ArrayList<>();
        for (Module module : Potassium.INSTANCE.moduleManager.getEnabledModules()) {
            // Hidden modules are matched on the real name, not the alias.
            if (hud.isModuleHidden(module.getName())) continue;
            String tag = hideTags ? null : module.getTag();
            String name = dumbNames ? DumbNames.of(module.getName()) : module.getName();
            rows.add(new Row(name, tag == null || tag.isEmpty() ? "" : " " + tag));
        }
        // Adjust's list is widest-first, and equal widths keep registration order (stable sort).
        rows.sort((a, b) -> Integer.compare(b.width, a.width));
        List<Row> built = Collections.unmodifiableList(rows);
        cachedRows = built;
        return built;
    }

    private HUD hudModule() {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return null;
        Module module = Potassium.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD ? (HUD) module : null;
    }

    private static final class Row {
        private final String name;
        private final String suffix;
        // Measured when the tick cache is built, so a frame never scans a row's text again.
        private final int nameWidth;
        private final int suffixWidth;
        private final int width;

        private Row(String name, String suffix) {
            this.name = name;
            this.suffix = suffix;
            this.nameWidth = RenderUtil.getGuiTextWidthInt(name);
            this.suffixWidth = RenderUtil.getGuiTextWidthInt(suffix);
            this.width = nameWidth + suffixWidth;
        }
    }
}
