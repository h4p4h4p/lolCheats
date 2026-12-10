package com.twocrit.gui;

import com.twocrit.module.Category;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The module list for one category. It no longer owns a header, fold control or free position:
 * the window names the category in its sidebar, so the panel is just the scrollable rows that
 * fill the content area it is given.
 */
public class Panel implements GuiSection {

    private static final float PREFERRED_WIDTH = 160f;
    private static final float SCROLLBAR_W = 3f;

    private final Category category;
    private final ClickGUI gui;
    private final List<ModuleButton> buttons = new ArrayList<>();

    /**
     * Rows that pass the current filter. The visible set only changes when the search version
     * moves, so the per-frame walks became one build per keystroke.
     */
    private List<ModuleButton> cachedVisible;
    private long cachedLayoutVersion = -1L;

    private float x;
    private float y;
    private float scroll;
    private boolean draggingScrollbar;
    private float scrollGrab;
    private float forcedWidth = -1f;

    public Panel(Category category, ClickGUI gui) {
        this.category = category;
        this.gui = gui;
        List<Module> modules = new ArrayList<>(
                gui.getClient().moduleManager.getModulesInCategory(category));
        // Alphabetical, case-insensitive: registration order left the lists jumbled.
        modules.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (Module module : modules) {
            buttons.add(new ModuleButton(module, this));
        }
    }

    public void setPosition(float x, float y) {
        this.x = x;
        this.y = y;
    }

    @Override
    public String getName() {
        return category.getName();
    }

    @Override
    public Category getCategory() {
        return category;
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    private List<ModuleButton> visibleButtons() {
        long version = gui.layoutVersion();
        if (cachedVisible != null && cachedLayoutVersion == version) return cachedVisible;

        List<ModuleButton> out = new ArrayList<>();
        for (ModuleButton button : buttons) {
            if (button.matchesFilter(gui.getSearchField())) out.add(button);
        }
        cachedVisible = Collections.unmodifiableList(out);
        cachedLayoutVersion = version;
        return cachedVisible;
    }

    public List<ModuleButton> getVisibleButtons() {
        return visibleButtons();
    }

    /** Folds every module row except one, used when another module's settings open. */
    public void collapseExpandedExcept(ModuleButton keep) {
        for (ModuleButton button : buttons) {
            if (button != keep && button.isExpanded()) button.setExpanded(false);
        }
    }

    public int getVisibleCount() {
        return visibleButtons().size();
    }

    /** True when the window should draw its hint instead of the panel. Friends overrides it. */
    @Override
    public boolean showsEmptyState() {
        return getVisibleCount() == 0;
    }

    private float contentHeight() {
        float h = 0f;
        for (ModuleButton button : visibleButtons()) h += button.getHeight();
        return h;
    }

    private float viewHeight() {
        return Math.min(contentHeight(), Math.max(0f, gui.getMaxPanelHeight()));
    }

    private float maxScroll() {
        return Math.max(0f, contentHeight() - viewHeight());
    }

    private boolean hasScrollbar() {
        return maxScroll() > 0f;
    }

    private float bodyWidth() {
        // Always keep the scrollbar gutter reserved. Otherwise the first expansion that
        // makes this panel scroll narrows every row by 5 px and the whole list shifts.
        return getWidth() - SCROLLBAR_W - 2f;
    }

    /** The content width set by the window. */
    public float getWidth() {
        return forcedWidth <= 0f ? PREFERRED_WIDTH : forcedWidth;
    }

    public void setForcedWidth(float width) {
        this.forcedWidth = width;
    }

    public float getHeight() {
        return viewHeight();
    }

    public boolean contains(float mx, float my) {
        return mx >= x && mx <= x + getWidth() && my >= y && my <= y + getHeight();
    }

    /** Scrolls just far enough that the given row is visible, used by search navigation. */
    public void scrollTo(ModuleButton target) {
        float top = 0f;
        boolean found = false;
        for (ModuleButton button : visibleButtons()) {
            if (button == target) {
                found = true;
                break;
            }
            top += button.getHeight();
        }
        if (!found) return;
        float view = viewHeight();
        if (top < scroll) scroll = top;
        else if (top + target.getHeight() > scroll + view) {
            scroll = top + target.getHeight() - view;
        }
        scroll = clampScroll(scroll);
    }

    public void scrollBy(float amount) {
        if (amount != 0f) Popups.close();
        scroll = clampScroll(scroll + amount);
    }

    /** Mouse release ends a scrollbar drag started by a click on the track. */
    public void stopScrollbarDrag() {
        draggingScrollbar = false;
    }

    private float clampScroll(float value) {
        float max = maxScroll();
        return value < 0f ? 0f : (value > max ? max : value);
    }

    public BindWidget getCapturingBind() {
        for (ModuleButton button : buttons) {
            BindWidget bindWidget = button.getBindWidget();
            if (bindWidget != null && bindWidget.isCapturing()) return bindWidget;
        }
        return null;
    }

    public TextInput getCapturingText() {
        for (ModuleButton button : buttons) {
            for (Widget widget : button.getWidgets()) {
                TextInput input = widget.getCapturingText();
                if (input != null) return input;
            }
        }
        return null;
    }

    public void draw(float mx, float my) {
        if (draggingScrollbar) updateScrollbarDrag(my);

        scroll = clampScroll(scroll);

        float width = getWidth();
        float view = viewHeight();
        if (view <= 0f) return;
        float inner = bodyWidth();
        float by = y - scroll;
        RenderUtil.enableScissor(x, y, width, view, ClickGUI.pixelsPerUnit());
        RenderUtil.setSearchHighlight(gui.getSearchField().isFiltering()
                ? gui.getSearchField().query() : null);
        try {
            for (ModuleButton button : visibleButtons()) {
                float bh = button.getHeight();
                if (by + bh > y && by < y + view) {
                    button.setPosition(x, by, inner);
                    button.draw(mx, my);
                }
                by += bh;
            }
        } finally {
            // The query must not leak into headers or the search field.
            RenderUtil.setSearchHighlight(null);
            RenderUtil.disableScissor();
        }

        if (hasScrollbar()) drawScrollbar(view);
    }

    private void drawScrollbar(float view) {
        RenderUtil.drawRect(x + getWidth() - SCROLLBAR_W - 1, y, SCROLLBAR_W, view,
                Theme.SCROLL_TRACK);

        float content = contentHeight();
        float thumbH = Math.max(18f, view * (view / content));
        float t = maxScroll() <= 0f ? 0f : scroll / maxScroll();
        float thumbY = y + t * (view - thumbH);
        RenderUtil.drawRect(x + getWidth() - SCROLLBAR_W - 1, thumbY, SCROLLBAR_W, thumbH,
                Theme.accentScroll());
    }

    private void updateScrollbarDrag(float my) {
        if (!Mouse.isButtonDown(0)) {
            draggingScrollbar = false;
            return;
        }
        float view = viewHeight();
        float content = contentHeight();
        float thumbH = Math.max(18f, view * (view / content));
        float usable = Math.max(1f, view - thumbH);
        scroll = clampScroll((my - scrollGrab - y) / usable * maxScroll());
    }

    private boolean onScrollbar(float mx, float my) {
        if (!hasScrollbar()) return false;
        return mx >= x + getWidth() - SCROLLBAR_W - 4
                && my >= y && my <= y + getHeight();
    }

    public boolean onClick(float mx, float my, int button) {
        if (my < y || my > y + getHeight()) return false;

        if (onScrollbar(mx, my)) {
            if (button == 0) {
                float view = viewHeight();
                float content = contentHeight();
                float thumbH = Math.max(18f, view * (view / content));
                float t = Math.max(0f, Math.min(1f, (my - y) / Math.max(1f, view)));
                scroll = clampScroll(t * maxScroll());
                draggingScrollbar = true;
                scrollGrab = my - (y + t * (view - thumbH));
            }
            return true;
        }

        if (mx > x + bodyWidth()) return false;

        float by = y - scroll;
        for (ModuleButton moduleButton : visibleButtons()) {
            float bh = moduleButton.getHeight();
            if (by + bh > y && my >= by && my <= by + bh) {
                return moduleButton.onClick(mx, my, button);
            }
            by += bh;
        }
        return false;
    }

    public ClickGUI getGui() {
        return gui;
    }
}
