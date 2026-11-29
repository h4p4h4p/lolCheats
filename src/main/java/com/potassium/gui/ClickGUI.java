package com.potassium.gui;

import com.potassium.Potassium;
import com.potassium.module.Category;
import com.potassium.module.HUD;
import com.potassium.module.Module;
import com.potassium.util.GuiFont;
import com.potassium.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ClickGUI extends GuiScreen {

    private static final float PANEL_MARGIN = 8f;
    private static final float PANEL_GAP = 4f;

    /**
     * Physical pixels per ClickGUI unit. The interface is authored at a 2 px/unit design
     * scale and drawn at 80% of it; unlike every other screen it does not follow Minecraft's
     * GUI Scale setting, so changing that setting leaves it exactly the same size.
     */
    public static final float PIXELS_PER_UNIT = 1.6f;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<Panel> panels = new ArrayList<>();
    /** Back-to-front paint order; clicking a panel brings it to the top. */
    private final List<Panel> drawOrder = new ArrayList<>();
    private final SearchField searchField = new SearchField();

    private long layoutVersion;
    private boolean layoutDirty = true;
    private int lastSearchVersion = -1;
    private ModuleButton focusedResult;

    private float maxPanelHeight = 200f;
    /** Shared column width, frozen after the screen opens so expanding a module cannot
     *  make the other categories jump sideways. */
    private float uniformWidth = -1f;

    public ClickGUI() {
        for (Category category : Category.values()) {
            panels.add(new Panel(category, this));
        }
        drawOrder.addAll(panels);
    }

    public List<Panel> getPanels() {
        return panels;
    }

    /** Bumped whenever the visible row set or the column widths can change. */
    public long layoutVersion() {
        return layoutVersion;
    }

    public void invalidateLayout(boolean resetWidth) {
        layoutVersion++;
        layoutDirty = true;
        if (resetWidth) uniformWidth = -1f;
    }

    public void invalidateLayout() {
        invalidateLayout(false);
    }

    private void bringToFront(Panel panel) {
        if (drawOrder.isEmpty() || drawOrder.get(drawOrder.size() - 1) == panel) return;
        drawOrder.remove(panel);
        drawOrder.add(panel);
    }

    /** Header right-click: fold every other panel away, leaving this one open. */
    private void collapseOthers(Panel keep) {
        for (Panel panel : panels) {
            if (panel != keep && !panel.isCollapsed()) panel.setCollapsed(true);
        }
    }

    /** The HUD's Persist GUI Layout toggle; off means every open re-flows the columns. */
    private boolean persistsLayout() {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return false;
        Module module = Potassium.INSTANCE.moduleManager.getModule("HUD");
        return module instanceof HUD && ((HUD) module).shouldPersistGuiLayout();
    }

    public Potassium getClient() {
        return Potassium.INSTANCE;
    }

    public SearchField getSearchField() {
        return searchField;
    }

    public float getMaxPanelHeight() {
        return maxPanelHeight;
    }

    public static float pixelsPerUnit() {
        return PIXELS_PER_UNIT;
    }

    /** The screen's own viewport in ClickGUI units, taken from the framebuffer. */
    private float viewWidth() {
        return mc.displayWidth / PIXELS_PER_UNIT;
    }

    private float viewHeight() {
        return mc.displayHeight / PIXELS_PER_UNIT;
    }

    @Override
    public void initGui() {
        // Layout measures text, so it has to measure with the same bake the drawing uses.
        GuiFont.pushScale(PIXELS_PER_UNIT);
        try {
            layout();
            boolean persist = persistsLayout();
            for (Panel panel : panels) {
                // A saved layout is only kept while the HUD toggle asks for it.
                if (!persist) panel.resetManualPosition();
                panel.clampTo(viewWidth(), viewHeight());
            }
            uniformWidth = -1f;
            reflow();
            layoutVersion++;
            layoutDirty = false;
            lastSearchVersion = searchField.version();
        } finally {
            GuiFont.popScale();
        }
    }

    private void layout() {
        maxPanelHeight = Math.max(60f, viewHeight() - PANEL_MARGIN);
        searchField.layout(Math.round(viewWidth()), Math.round(viewHeight()));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);

        ScaledResolution sr = new ScaledResolution(mc);
        int scaleFactor = sr.getScaleFactor();
        int mx = Math.round(mouseX * scaleFactor / PIXELS_PER_UNIT);
        int my = Math.round(mouseY * scaleFactor / PIXELS_PER_UNIT);
        float viewHeight = viewHeight();

        // One transform for the whole screen: every coordinate below is a ClickGUI unit, so
        // the size is set by PIXELS_PER_UNIT instead of Minecraft's GUI scale.
        GlStateManager.pushMatrix();
        GlStateManager.scale(PIXELS_PER_UNIT / scaleFactor, PIXELS_PER_UNIT / scaleFactor, 1.0F);
        GuiFont.pushScale(PIXELS_PER_UNIT);
        try {
            if (lastSearchVersion != searchField.version()) {
                lastSearchVersion = searchField.version();
                invalidateLayout(true);
            }
            // Reflow was running sixty times a second; it only has to run when the filter,
            // the window size or a panel moved.
            if (layoutDirty) {
                layout();
                reflow();
                layoutDirty = false;
            }

            RenderUtil.drawRect(0, 0, viewWidth(), viewHeight, getDimColor());

            // One renderer-state snapshot for every glyph in the frame, not one per string.
            GuiFont.beginBatch();
            try {
                for (Panel panel : drawOrder) {
                    panel.draw(mx, my);
                }
                // After every panel, so open dropdowns are not painted over by the settings
                // below them. They belong to the settings column, so they draw at its smaller
                // size too.
                float previousTextScale = RenderUtil.getGuiTextScale();
                RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
                try {
                    ModeWidget.drawOpenPopup(mx, my, viewHeight - 4f);
                    searchField.draw(mx, my);
                    SelectWidget.drawOpenPopup(mx, my, viewHeight - 4f);
                } finally {
                    RenderUtil.setGuiTextScale(previousTextScale);
                }
                drawSearchCount();
                drawModuleTooltip(mx, my);
            } finally {
                GuiFont.endBatch();
            }
        } finally {
            GuiFont.popScale();
            GlStateManager.popMatrix();
        }
    }

    /** Live result count beside the field, so a filter never looks like an empty client. */
    private void drawSearchCount() {
        if (!searchField.isFiltering() && !searchField.isFavoritesOnly()) return;
        int count = 0;
        for (Panel panel : panels) count += panel.getVisibleCount();
        String text = count == 0 ? "no matches"
                : count + (count == 1 ? " module" : " modules");
        float tx = Math.min(searchField.getCountX(),
                viewWidth() - RenderUtil.getGuiTextWidth(text) - 3f);
        RenderUtil.drawGuiString(text, tx,
                RenderUtil.guiTextY(searchField.getY(), searchField.getHeight()),
                count == 0 ? Theme.TEXT_FAINT : Theme.TEXT_GRAY);
    }

    /** Name, one-line description and controls for the module row under the cursor. */
    private void drawModuleTooltip(int mx, int my) {
        if (searchField.contains(mx, my)) return;
        ModuleButton hovered = null;
        for (int i = drawOrder.size() - 1; i >= 0; i--) {
            hovered = drawOrder.get(i).getModuleButtonAt(mx, my);
            if (hovered != null) break;
        }
        if (hovered == null) return;

        Module module = hovered.getModule();
        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        float width = RenderUtil.getGuiTextWidth(module.getName()) + 4f;

        lines.add(module.getName());
        colors.add(Theme.ACCENT);

        String description = ModuleDescriptions.describe(module.getName());
        if (description != null && !description.isEmpty()) {
            for (String line : wrap(description, 190f)) {
                lines.add(line);
                colors.add(Theme.TEXT_DIM);
                width = Math.max(width, RenderUtil.getGuiTextWidth(line));
            }
        }

        String key = "Unbound";
        if (module.getKey() > 0) {
            String name = Keyboard.getKeyName(module.getKey());
            key = name == null || name.isEmpty() ? "Key " + module.getKey() : name;
            if (module.isHoldBind()) key += " (Hold)";
        }
        lines.add("Key: " + key);
        colors.add(Theme.TEXT_GRAY);
        width = Math.max(width, RenderUtil.getGuiTextWidth("Key: " + key));

        String hint = "LMB toggle  ·  RMB settings  ·  MMB favourite";
        lines.add(hint);
        colors.add(Theme.TEXT_FAINT);
        width = Math.max(width, RenderUtil.getGuiTextWidth(hint));

        float lineHeight = RenderUtil.getGuiTextHeight() + 2f;
        float w = width + 12f;
        float h = lines.size() * lineHeight + 8f;
        float tx = Math.min(mx + 10f, viewWidth() - w - 2f);
        float ty = Math.min(my + 12f, viewHeight() - h - 2f);
        if (tx < 2f) tx = 2f;
        if (ty < 2f) ty = 2f;

        RenderUtil.drawRect(tx, ty, w, h, 0xF014161C);
        RenderUtil.drawRect(tx, ty, w, 1, Theme.PANEL_BORDER);
        RenderUtil.drawRect(tx, ty + h - 1, w, 1, Theme.PANEL_BORDER);
        RenderUtil.drawRect(tx, ty, 1, h, Theme.PANEL_BORDER);
        RenderUtil.drawRect(tx + w - 1, ty, 1, h, Theme.PANEL_BORDER);

        float ly = ty + 4f;
        for (int i = 0; i < lines.size(); i++) {
            RenderUtil.drawGuiString(lines.get(i), tx + 6f, ly, colors.get(i));
            ly += lineHeight;
        }
    }

    /** Greedy word wrap for the tooltip description. */
    private List<String> wrap(String text, float maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && RenderUtil.getGuiTextWidth(candidate) > maxWidth) {
                lines.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(candidate);
            }
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    private void reflow() {
        float margin = PANEL_MARGIN / 2f;
        float availWidth = Math.max(60f, viewWidth() - margin * 2f);
        float availHeight = Math.max(60f, viewHeight() - margin * 2f);

        // Freeze the shared width once per screen. Recomputing it from the settings
        // columns while a module was expanded made every category shift sideways;
        // the panels now keep their positions, and only a side preview can grow.
        if (uniformWidth <= 0f) {
            for (Panel panel : panels) {
                uniformWidth = Math.max(uniformWidth, panel.getBaseWidth());
            }
        }
        for (Panel panel : panels) {
            panel.setForcedWidth(uniformWidth);
        }

        // Wrap the columns into rows so a high GUI scale does not push the last categories
        // past the right edge, and split the available height between the rows so the
        // columns in the lower rows scroll instead of running off the bottom.
        List<List<Panel>> rows = wrapRows(availWidth);
        for (int pass = 0; pass < 4; pass++) {
            maxPanelHeight = Math.max(60f,
                    (availHeight - (rows.size() - 1) * PANEL_GAP) / rows.size());
            List<List<Panel>> next = wrapRows(availWidth);
            boolean sameShape = next.size() == rows.size();
            rows = next;
            if (sameShape) break;
        }

        float y = margin;
        for (List<Panel> row : rows) {
            float x = margin;
            for (Panel panel : row) {
                float slot = uniformWidth > 0f ? uniformWidth : panel.getWidth();
                if (!panel.isDragging() && !panel.hasManualPosition()) {
                    panel.setPosition(x, y);
                }
                // Advance by the frozen slot width, not the panel's live width: an ESP
                // side preview grows inside its column instead of shoving the next panel.
                x += slot + PANEL_GAP;
            }
            // Every row takes its full share of the height, used or not. Sized from the live
            // panel heights instead, expanding a module grew its row and pushed every row
            // below it down, which moved categories that had not been touched at all.
            y += maxPanelHeight + PANEL_GAP;
        }
    }

    /** Packs the panels left to right into as many rows as the scaled width needs. */
    private List<List<Panel>> wrapRows(float availWidth) {
        List<List<Panel>> rows = new ArrayList<>();
        List<Panel> row = new ArrayList<>();
        float used = 0f;
        for (Panel panel : panels) {
            float width = uniformWidth > 0f ? uniformWidth : panel.getWidth();
            if (!row.isEmpty() && used + PANEL_GAP + width > availWidth) {
                rows.add(row);
                row = new ArrayList<>();
                used = 0f;
            }
            if (!row.isEmpty()) used += PANEL_GAP;
            row.add(panel);
            used += width;
        }
        if (!row.isEmpty()) rows.add(row);
        return rows;
    }

    private int getDimColor() {
        int alpha = 153;
        if (Potassium.INSTANCE != null) {
            Module hudModule = Potassium.INSTANCE.moduleManager.getModule("HUD");
            if (hudModule instanceof HUD) {
                alpha = ((HUD) hudModule).getBgDimAlpha();
            }
        }
        return (alpha << 24) | 0x000000;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        int mx = Math.round(Mouse.getEventX() * viewWidth() / mc.displayWidth);
        int my = Math.round(viewHeight() - Mouse.getEventY() * viewHeight() / mc.displayHeight - 1);
        GuiFont.pushScale(PIXELS_PER_UNIT);
        try {
            float previousTextScale = RenderUtil.getGuiTextScale();
            RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
            try {
                if (SelectWidget.handleOpenPopupScroll(mx, my, wheel)) return;
            } finally {
                RenderUtil.setGuiTextScale(previousTextScale);
            }
            for (Panel panel : panels) {
                if (panel.isCollapsed() || !panel.contains(mx, my)) continue;
                panel.scrollBy(-wheel * 14f);
                return;
            }
        } finally {
            GuiFont.popScale();
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        GuiFont.pushScale(PIXELS_PER_UNIT);
        try {
            clickAt(toView(mouseX), toView(mouseY), mouseButton);
        } finally {
            GuiFont.popScale();
        }
    }

    /** Vanilla hands the screen GUI-scaled coordinates; the ClickGUI works in its own units. */
    private int toView(int coordinate) {
        return Math.round(coordinate * new ScaledResolution(mc).getScaleFactor() / PIXELS_PER_UNIT);
    }

    private void clickAt(int mouseX, int mouseY, int mouseButton) {
        TextInput capturing = findCapturingText();
        if (capturing != null) {
            if (capturing.hitsTextField(mouseX, mouseY)) {
                capturing.onClick(mouseX, mouseY, mouseButton);
                return;
            } else {
                capturing.commitTextInput();
            }
        }


        // A mode list swallows every click while it is open: pick, or dismiss without
        // letting the click through to the module row and toggle it. The list is laid out at
        // the settings text size, so its hit boxes are tested at that size as well.
        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
        try {
            if (ModeWidget.handleOpenPopupClick(mouseX, mouseY, mouseButton)) {
                return;
            }
            if (SelectWidget.handleOpenPopupClick(mouseX, mouseY, mouseButton)) {
                return;
            }
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }

        if (searchField.onClick(mouseX, mouseY, mouseButton)) {
            return;
        }
        // Clicking anywhere else moves focus out of the search box. Otherwise a stale
        // search focus would keep consuming the key that the bind widget is waiting for.
        searchField.unfocus();

        // Topmost panel first, so overlapping columns behave like windows. A click also
        // raises the panel it landed on, and a header right-click folds the others away.
        for (int i = drawOrder.size() - 1; i >= 0; i--) {
            Panel panel = drawOrder.get(i);
            if (panel.isInHeader(mouseX, mouseY)) {
                bringToFront(panel);
                if (mouseButton == 1) {
                    collapseOthers(panel);
                } else if (mouseButton == 0) {
                    if (mouseX >= panel.getX() + panel.getWidth() - 20
                            && mouseX <= panel.getX() + panel.getWidth()) {
                        panel.toggleCollapsed();
                    } else {
                        panel.startHeaderDrag(mouseX, mouseY);
                    }
                }
                return;
            }
            if (!panel.isCollapsed() && panel.contains(mouseX, mouseY)) {
                bringToFront(panel);
                panel.onClick(mouseX, mouseY, mouseButton);
                return;
            }
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        for (Panel panel : panels) {
            panel.stopHeaderDrag();
        }
        getClient().saveConfig();
    }

    private TextInput findCapturingText() {
        for (Panel panel : panels) {
            TextInput input = panel.getCapturingText();
            if (input != null) return input;
        }
        return null;
    }

    private BindWidget findCapturingBind() {
        for (Panel panel : panels) {
            BindWidget widget = panel.getCapturingBind();
            if (widget != null) return widget;
        }
        return null;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE && ModeWidget.isOpen()) {
            ModeWidget.closeOpen();
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE && SelectWidget.isOpen()) {
            SelectWidget.closeOpen();
            return;
        }

        TextInput textInput = findCapturingText();
        if (textInput != null) {
            textInput.onTextKey(typedChar, keyCode);
            return;
        }

        KeyWidget keyWidget = KeyWidget.capturing();
        if (keyWidget != null) {
            keyWidget.setKey(keyCode);
            return;
        }

        BindWidget capturing = findCapturingBind();
        if (capturing != null) {
            if (keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_DELETE) {
                // Escape while listening clears the bind rather than only leaving the
                // listener, the same unbind Delete performs; there is no other key left to
                // press to abandon the capture without choosing something.
                capturing.setBind(-1);
            } else {
                capturing.setBind(keyCode);
            }
            return;
        }

        // Slash or Ctrl+F arms the field without reaching for the mouse.
        if (keyCode == Keyboard.KEY_SLASH
                || (keyCode == Keyboard.KEY_F
                && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
                || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL)))) {
            searchField.focus();
            return;
        }

        if (searchField.isFocused()) {
            // Enter jumps to the first match, Tab walks the list; otherwise the field keeps
            // its usual typing, backspace and Escape handling.
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER
                    || keyCode == Keyboard.KEY_TAB) {
                boolean backwards = keyCode == Keyboard.KEY_TAB
                        && (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)
                        || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT));
                focusNextResult(backwards ? -1 : 1);
                return;
            }
            searchField.onKey(typedChar, keyCode);
            return;
        }

        if (keyCode == Keyboard.KEY_ESCAPE) {
            return;
        }

        if (Potassium.INSTANCE != null) {
            if (Potassium.INSTANCE.clickGuiKey.getKeyCode() == keyCode) {
                close();
                return;
            }
            for (Module module : getClient().moduleManager.getModules()) {
                if (module.getKey() == keyCode && module.getKey() != -1) {
                    module.toggle();
                    return;
                }
            }
        }

        super.keyTyped(typedChar, keyCode);
    }

    /** Expands, scrolls to and flashes the next visible module row. */
    private void focusNextResult(int direction) {
        List<ModuleButton> results = new ArrayList<>();
        for (Panel panel : panels) results.addAll(panel.getVisibleButtons());
        if (results.isEmpty()) return;

        int index;
        if (focusedResult == null) {
            index = direction > 0 ? 0 : results.size() - 1;
        } else {
            index = results.indexOf(focusedResult);
            if (index < 0) index = 0;
            else index = Math.floorMod(index + direction, results.size());
        }

        ModuleButton button = results.get(index);
        focusedResult = button;
        button.setExpanded(true);
        button.highlight();
        for (Panel panel : panels) {
            if (panel.getVisibleButtons().contains(button)) {
                if (panel.isCollapsed()) panel.setCollapsed(false);
                panel.scrollTo(button);
                bringToFront(panel);
                break;
            }
        }
    }

    public void close() {
        TextInput textInput = findCapturingText();
        if (textInput != null) textInput.commitTextInput();
        ModeWidget.closeOpen();
        SelectWidget.closeOpen();
        searchField.unfocus();
        mc.displayGuiScreen(null);
        getClient().saveConfig();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
