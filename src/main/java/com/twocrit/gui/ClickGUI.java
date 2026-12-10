package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.module.Category;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The client's only menu: one centred window with a title bar, a section sidebar and the
 * selected section's content. A section is a module category or the shared Targets filter.
 * There is no second layout any more - the old draggable columns split every draw, click and
 * scroll path, so they are gone.
 */
public class ClickGUI extends GuiScreen {

    /**
     * Physical pixels per ClickGUI unit at 100% GUI Scale. The interface is authored at a
     * 2 px/unit design scale and drawn at 80% of it; the HUD's GUI Scale setting multiplies
     * this value, so the menu can be made larger without touching Minecraft's own setting.
     */
    private static final float BASE_PIXELS_PER_UNIT = 1.6f;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<Panel> panels = new ArrayList<>();
    private final List<GuiSection> sections = new ArrayList<>();
    private final TargetsPanel targetsPanel = new TargetsPanel(this);
    private final SearchField searchField = new SearchField();
    /** Section icons live at textures/gui/categories; a missing file leaves that row text-only. */
    private final ResourceLocation[] categoryIcons =
            new ResourceLocation[Category.values().length];
    /** Targets is a settings section, not a category, so its icon is loaded separately. */
    private ResourceLocation targetsIcon;
    private boolean sectionIconsLoaded;
    private final ImGuiLayout layout = new ImGuiLayout();
    private final GuiAnimation animation = new GuiAnimation();

    private int selectedSectionIndex;
    private float maxPanelHeight = 200f;
    private float lastPixelsPerUnit = BASE_PIXELS_PER_UNIT;

    private long layoutVersion;
    private boolean layoutDirty = true;
    private int lastSearchVersion = -1;
    private ModuleButton focusedResult;

    public ClickGUI() {
        for (Category category : Category.values()) {
            panels.add(category == Category.FRIENDS
                    ? new FriendsPanel(category, this) : new Panel(category, this));
        }
        sections.addAll(panels);
        // The shared target filters sit next to Combat, where every combat module's target
        // rules are found in one place. The first section stays Combat, so the menu opens
        // where it always did.
        sections.add(1, targetsPanel);
        // The Theme section is a preview plate until the theme artwork is supplied.
        sections.add(new ThemePanel());
    }

    /** Loads every category icon and the extra Targets icon once. */
    private void loadSectionIcons() {
        if (sectionIconsLoaded) return;
        sectionIconsLoaded = true;
        for (Category candidate : Category.values()) {
            categoryIcons[candidate.ordinal()] = findIcon(candidate.name());
        }
        targetsIcon = findIcon("targets");
    }

    private ResourceLocation findIcon(String name) {
        ResourceLocation icon = new ResourceLocation("twocrit",
                "textures/gui/categories/" + name.toLowerCase(Locale.ROOT) + ".png");
        try {
            mc.getResourceManager().getResource(icon);
            return icon;
        } catch (IOException ignored) {
            // A missing file leaves that sidebar row text-only.
            return null;
        }
    }

    /** The sidebar icon for a section, or null when it has none. */
    private ResourceLocation sectionIcon(GuiSection section) {
        loadSectionIcons();
        if (section == targetsPanel) return targetsIcon;
        Category category = section.getCategory();
        return category == null ? null : categoryIcons[category.ordinal()];
    }

    /** Bumped whenever the visible row set or the content width can change. */
    public long layoutVersion() {
        return layoutVersion;
    }

    public void invalidateLayout() {
        layoutVersion++;
        layoutDirty = true;
    }

    /** Only one module's settings may be expanded at a time, across every panel. */
    public void collapseExpandedModules(ModuleButton keep) {
        for (Panel panel : panels) {
            panel.collapseExpandedExcept(keep);
        }
    }

    public TwoCrit getClient() {
        return TwoCrit.INSTANCE;
    }

    public SearchField getSearchField() {
        return searchField;
    }

    public float getMaxPanelHeight() {
        return maxPanelHeight;
    }

    /** The active scale, from the HUD's GUI Scale setting. */
    public static float pixelsPerUnit() {
        HUD hud = HUD.get();
        return hud == null ? BASE_PIXELS_PER_UNIT : BASE_PIXELS_PER_UNIT * hud.getGuiScale();
    }

    /** The screen's own viewport in ClickGUI units, taken from the framebuffer. */
    private float viewWidth() {
        return mc.displayWidth / pixelsPerUnit();
    }

    private float viewHeight() {
        return mc.displayHeight / pixelsPerUnit();
    }

    @Override
    public void initGui() {
        lastPixelsPerUnit = pixelsPerUnit();
        layout();
        layoutVersion++;
        layoutDirty = false;
        lastSearchVersion = searchField.version();
    }

    /** Recomputes the window and puts the selected panel in its content area. */
    private void layout() {
        layout.compute(viewWidth(), viewHeight());
        maxPanelHeight = Math.max(60f, layout.contentHeight);
        searchField.layout(layout.searchX, layout.searchY, layout.searchWidth);

        GuiSection section = selectedSection();
        section.setForcedWidth(Math.max(80f, layout.contentWidth));
        section.setPosition(layout.contentX, layout.contentY);
    }

    private GuiSection selectedSection() {
        return sections.get(selectedSectionIndex);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);

        float ppu = pixelsPerUnit();
        if (ppu != lastPixelsPerUnit) {
            // The GUI Scale was changed while the menu was open; rebuild at the new size.
            lastPixelsPerUnit = ppu;
            invalidateLayout();
        }
        float viewW = viewWidth();
        float viewH = viewHeight();
        animation.prepare(viewW, viewH);

        ScaledResolution sr = new ScaledResolution(mc);
        int scaleFactor = sr.getScaleFactor();
        int mx = Math.round(animation.inverseX(mouseX * scaleFactor / ppu));
        int my = Math.round(animation.inverseY(mouseY * scaleFactor / ppu));

        // One transform for the whole screen: every coordinate below is a ClickGUI unit, so
        // the size is set by pixelsPerUnit() instead of Minecraft's GUI scale.
        GlStateManager.pushMatrix();
        GlStateManager.scale(ppu / scaleFactor, ppu / scaleFactor, 1.0F);
        try {
            if (lastSearchVersion != searchField.version()) {
                lastSearchVersion = searchField.version();
                invalidateLayout();
            }
            if (layoutDirty) {
                layout();
                layoutDirty = false;
            }

            RenderUtil.setUiAlpha(animation.alpha());
            RenderUtil.drawRect(0, 0, viewW, viewH, getDimColor());

            // The dim plate stays full-screen; the window and its popups move or scale as
            // one group around the viewport centre.
            GlStateManager.pushMatrix();
            animation.applyTransform();
            RenderUtil.setUiTransform(animation.centerX(), animation.centerY(),
                    animation.scale(), animation.offsetX(), animation.offsetY());
            try {
                // One renderer-state snapshot for every glyph in the frame, not one per string.
                GuiFont.beginBatch();
                try {
                    drawImGui(mx, my);
                    // Popups draw after the rows so settings below an open list cannot cover it.
                    float previousTextScale = RenderUtil.getGuiTextScale();
                    RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
                    try {
                        Popups.draw(mx, my, viewH - 4f);
                    } finally {
                        RenderUtil.setGuiTextScale(previousTextScale);
                    }
                } finally {
                    GuiFont.endBatch();
                }
            } finally {
                RenderUtil.clearUiTransform();
                GlStateManager.popMatrix();
            }
        } finally {
            RenderUtil.resetUiAlpha();
            GlStateManager.popMatrix();
        }
    }

    /** The window: plate, title bar with search, category sidebar, then the module list. */
    private void drawImGui(float mx, float my) {
        RenderUtil.drawRect(layout.x, layout.y, layout.width, layout.height, Theme.PANEL_BG);
        RenderUtil.drawRect(layout.x, layout.y, layout.width, ImGuiLayout.TITLE, Theme.HEADER_BG);
        RenderUtil.drawRect(layout.x, layout.y, layout.width, 1, Theme.PANEL_BORDER);

        // The brand is one step larger than the rows, so the menu has a clear title without
        // the duplicate category band the panels used to draw inside the window.
        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(ImGuiLayout.TITLE_TEXT_SCALE);
        try {
            RenderUtil.drawGuiStringBold("TwoCrit", layout.x + 10f,
                    RenderUtil.guiTextY(layout.y, ImGuiLayout.TITLE), Theme.ACCENT);
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }

        searchField.draw(mx, my);

        RenderUtil.drawRect(layout.sidebarX, layout.contentY,
                ImGuiLayout.SIDEBAR, layout.contentHeight, Theme.BODY_BG);
        float row = layout.sidebarRow(sections.size());
        for (int i = 0; i < sections.size(); i++) {
            GuiSection section = sections.get(i);
            float rowY = layout.contentY + i * row;
            boolean selected = i == selectedSectionIndex;
            boolean hovered = mx >= layout.sidebarX && mx <= layout.sidebarX + ImGuiLayout.SIDEBAR
                    && my >= rowY && my <= rowY + row;
            if (selected) {
                RenderUtil.drawRect(layout.sidebarX, rowY, ImGuiLayout.SIDEBAR, row,
                        Theme.ACCENT);
            } else if (hovered) {
                RenderUtil.drawRect(layout.sidebarX, rowY, ImGuiLayout.SIDEBAR, row,
                        Theme.HOVER);
            }
            int color = selected ? Theme.TEXT : (hovered ? Theme.TEXT_DIM : Theme.TEXT_GRAY);
            float textX = layout.sidebarX + 8f;
            ResourceLocation icon = sectionIcon(section);
            if (icon != null) {
                float iconSize = 10f;
                RenderUtil.drawTexture(icon, textX, rowY + (row - iconSize) * 0.5f,
                        iconSize, iconSize, color);
                textX += iconSize + 5f;
            }
            RenderUtil.drawGuiString(section.getName(), textX,
                    RenderUtil.guiTextY(rowY, row), color);
        }

        // No header band here: the highlighted sidebar row already names the section, so
        // the content starts directly under the title bar.
        selectedSection().draw(mx, my);
        if (selectedSection().showsEmptyState()) drawEmptyState();
    }

    /** Centred hint instead of an unexplained blank content area. */
    private void drawEmptyState() {
        String text = searchField.isFiltering() || searchField.isFavoritesOnly()
                ? "No matches" : "No modules";
        float tx = layout.contentX
                + (layout.contentWidth - RenderUtil.getGuiTextWidth(text)) / 2f;
        float ty = layout.contentY + layout.contentHeight / 2f - RenderUtil.getGuiTextHeight() / 2f;
        RenderUtil.drawGuiString(text, tx, ty, Theme.TEXT_FAINT);
    }

    /** Sidebar first, then the selected panel's rows. */
    private void clickImGui(int mx, int my, int button) {
        if (button == 0) {
            int index = layout.sidebarIndex(mx, my, sections.size());
            if (index >= 0) {
                if (selectedSectionIndex != index) {
                    selectedSectionIndex = index;
                    invalidateLayout();
                }
                return;
            }
        }
        GuiSection section = selectedSection();
        if (section.contains(mx, my)) {
            section.onClick(mx, my, button);
        }
    }

    private int getDimColor() {
        int alpha = 153;
        if (TwoCrit.INSTANCE != null) {
            Module hudModule = TwoCrit.INSTANCE.moduleManager.getModule("HUD");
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
        float ppu = pixelsPerUnit();
        int mx = Math.round(animation.inverseX(Mouse.getEventX() / ppu));
        int my = Math.round(animation.inverseY(
                viewHeight() - Mouse.getEventY() * viewHeight() / mc.displayHeight - 1));
        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
        try {
            if (Popups.scroll(mx, my, wheel)) return;
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }
        GuiSection section = selectedSection();
        if (section.contains(mx, my)) {
            section.scrollBy(-wheel * 14f);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        clickAt(toView(mouseX), toView(mouseY), mouseButton);
    }

    /** Vanilla hands the screen GUI-scaled coordinates; the ClickGUI works in its own units. */
    private int toView(int coordinate) {
        float view = coordinate * new ScaledResolution(mc).getScaleFactor() / pixelsPerUnit();
        return Math.round(animation.inverseX(view));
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

        // A popup swallows every click while it is open: pick, or dismiss without letting the
        // click through to the module row and toggle it. Popups are laid out at the settings
        // text size, so their hit boxes are tested at that size as well.
        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
        try {
            if (Popups.click(mouseX, mouseY, mouseButton)) {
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

        clickImGui(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        for (GuiSection section : sections) {
            section.stopScrollbarDrag();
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
        TextInput textInput = findCapturingText();
        if (textInput != null) {
            textInput.onTextKey(typedChar, keyCode);
            return;
        }

        if (keyCode == Keyboard.KEY_ESCAPE && Popups.isOpen()) {
            Popups.close();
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

        if (TwoCrit.INSTANCE != null) {
            if (TwoCrit.INSTANCE.clickGuiKey.getKeyCode() == keyCode) {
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
                // The window shows one category, so navigation may have to switch it.
                int sectionIndex = sections.indexOf(panel);
                if (sectionIndex != selectedSectionIndex) {
                    selectedSectionIndex = sectionIndex;
                    invalidateLayout();
                }
                panel.scrollTo(button);
                break;
            }
        }
    }

    @Override
    public void onGuiClosed() {
        // A fresh open gets a fresh animation, even if the previous one finished.
        animation.reset();
        // Do not reopen with a dropdown from the previous visit still hanging open.
        Popups.close();
        searchField.unfocus();
    }

    public void close() {
        TextInput textInput = findCapturingText();
        if (textInput != null) textInput.commitTextInput();
        Popups.close();
        searchField.unfocus();
        mc.displayGuiScreen(null);
        getClient().saveConfig();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
