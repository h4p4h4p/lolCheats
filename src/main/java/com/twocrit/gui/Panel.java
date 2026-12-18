package com.twocrit.gui;

import com.twocrit.module.Category;
import com.twocrit.module.Module;
import com.twocrit.util.RenderUtil;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.List;

/**
 * The module list for one category: the scrollable rows a column fills under its plate header.
 */
public class Panel implements GuiSection {

    private static final float PREFERRED_WIDTH = 160f;
    private static final float SCROLLBAR_W = 3f;

    private final Category category;
    private final MenuHost host;
    private final List<ModuleButton> buttons = new ArrayList<>();

    private float x;
    private float y;
    private float scroll;
    private boolean draggingScrollbar;
    private float scrollGrab;
    private float forcedWidth = -1f;

    public Panel(Category category, MenuHost host) {
        this.category = category;
        this.host = host;
        List<Module> modules = new ArrayList<>(
                host.getClient().moduleManager.getModulesInCategory(category));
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

    /** Folds every module row except one, used when another module's settings open. */
    public void collapseExpandedExcept(ModuleButton keep) {
        for (ModuleButton button : buttons) {
            if (button != keep && button.isExpanded()) button.setExpanded(false);
        }
    }

    private float contentHeight() {
        float h = 0f;
        for (ModuleButton button : buttons) h += button.getHeight();
        return h;
    }

    private float viewHeight() {
        return Math.min(contentHeight(), Math.max(0f, host.getMaxPanelHeight()));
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

    /** The content width set by the column layout. */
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
        RenderUtil.enableScissor(x, y, width, view, GuiMetrics.pixelsPerUnit());
        try {
            for (ModuleButton button : buttons) {
                float bh = button.getHeight();
                if (by + bh > y && by < y + view) {
                    button.setPosition(x, by, inner);
                    button.draw(mx, my);
                }
                by += bh;
            }
        } finally {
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
        for (ModuleButton moduleButton : buttons) {
            float bh = moduleButton.getHeight();
            if (by + bh > y && my >= by && my <= by + bh) {
                return moduleButton.onClick(mx, my, button);
            }
            by += bh;
        }
        return false;
    }

    public MenuHost getHost() {
        return host;
    }
}
