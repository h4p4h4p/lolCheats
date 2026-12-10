package com.twocrit.gui;

import com.twocrit.module.Category;
import com.twocrit.settings.Setting;
import com.twocrit.util.RenderUtil;
import com.twocrit.util.Targets;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.List;

/**
 * The Targets section: the entity filters every combat module reads. It is not a module, so
 * the rows have no on/off header, bind or settings chevron; they are always active.
 */
final class TargetsPanel implements GuiSection {

    private static final float HINT_HEIGHT = 18f;
    private static final float ROW_HEIGHT = 20f;
    private static final float SCROLLBAR_W = 3f;

    private final ClickGUI gui;
    private final List<Widget> widgets = new ArrayList<>();

    private float x;
    private float y;
    private float width;
    private float scroll;
    private boolean draggingScrollbar;
    private float scrollGrab;

    TargetsPanel(ClickGUI gui) {
        this.gui = gui;
        for (Setting setting : Targets.settings()) {
            Widget widget = Widget.forSetting(setting);
            if (widget != null) widgets.add(widget);
        }
    }

    @Override
    public String getName() {
        return "Targets";
    }

    @Override
    public Category getCategory() {
        return null;
    }

    @Override
    public void setPosition(float x, float y) {
        this.x = x;
        this.y = y;
    }

    @Override
    public void setForcedWidth(float width) {
        this.width = width;
    }

    private float contentHeight() {
        return HINT_HEIGHT + widgets.size() * ROW_HEIGHT;
    }

    private float viewHeight() {
        return Math.min(contentHeight(), Math.max(0f, gui.getMaxPanelHeight()));
    }

    private float maxScroll() {
        return Math.max(0f, contentHeight() - viewHeight());
    }

    private float clampScroll(float value) {
        return Math.max(0f, Math.min(value, maxScroll()));
    }

    @Override
    public void draw(float mx, float my) {
        if (draggingScrollbar) updateScrollbarDrag(my);
        scroll = clampScroll(scroll);

        float view = viewHeight();
        if (view <= 0f) return;

        RenderUtil.drawGuiString("Shared by all combat modules", x + 8f,
                RenderUtil.guiTextY(y, HINT_HEIGHT), Theme.TEXT_FAINT);

        float top = y + HINT_HEIGHT;
        float rowsView = Math.max(0f, view - HINT_HEIGHT);
        if (rowsView > 0f) {
            RenderUtil.enableScissor(x, top, width, rowsView, ClickGUI.pixelsPerUnit());
            try {
                float rowY = top - scroll;
                for (Widget widget : widgets) {
                    if (rowY + ROW_HEIGHT > top && rowY < top + rowsView) {
                        boolean hovered = mx >= x && mx <= x + width
                                && my >= rowY && my <= rowY + ROW_HEIGHT;
                        if (hovered) RenderUtil.drawRect(x, rowY, width, ROW_HEIGHT, Theme.HOVER);
                        widget.setPosition(x + 4f, rowY, width - 8f, ROW_HEIGHT);
                        widget.draw(mx, my);
                    }
                    rowY += ROW_HEIGHT;
                }
            } finally {
                RenderUtil.disableScissor();
            }
        }

        if (maxScroll() > 0f) drawScrollbar(view);
    }

    private void drawScrollbar(float view) {
        RenderUtil.drawRect(x + width - SCROLLBAR_W - 1, y, SCROLLBAR_W, view,
                Theme.SCROLL_TRACK);
        float content = contentHeight();
        float thumbH = Math.max(18f, view * (view / content));
        float t = maxScroll() <= 0f ? 0f : scroll / maxScroll();
        float thumbY = y + t * (view - thumbH);
        RenderUtil.drawRect(x + width - SCROLLBAR_W - 1, thumbY, SCROLLBAR_W, thumbH,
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
        if (maxScroll() <= 0f) return false;
        return mx >= x + width - SCROLLBAR_W - 4 && my >= y && my <= y + viewHeight();
    }

    @Override
    public boolean contains(float mx, float my) {
        return mx >= x && mx <= x + width && my >= y && my <= y + viewHeight();
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (!contains(mx, my)) return false;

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

        float top = y + HINT_HEIGHT;
        if (my < top) return true;
        int index = (int) ((my - top + scroll) / ROW_HEIGHT);
        if (index < 0 || index >= widgets.size()) return true;

        Widget widget = widgets.get(index);
        return widget.onClick(mx, my, button);
    }

    @Override
    public void scrollBy(float amount) {
        if (amount != 0f) Popups.close();
        scroll = clampScroll(scroll + amount);
    }

    @Override
    public void stopScrollbarDrag() {
        draggingScrollbar = false;
    }

    /** The section always has its filter rows, so it never shows the module empty state. */
    @Override
    public boolean showsEmptyState() {
        return false;
    }
}
