package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.module.Module;
import com.twocrit.settings.Setting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;

import java.util.ArrayList;
import java.util.List;

public class ModuleButton {

    /** Tall enough to read at a glance and to click without aiming. */
    private static final float ROW_HEIGHT = 24f;

    private final Module module;
    private final Panel panel;
    private final List<Widget> widgets = new ArrayList<>();
    private final List<Setting> builtSettings = new ArrayList<>();
    private BindWidget bindWidget;
    private boolean expanded;
    private boolean builtWhileFiltering;
    /** Short accent flash after search navigation lands on this row. */
    private long highlightUntil;

    private float x;
    private float y;
    private float width;

    public ModuleButton(Module module, Panel panel) {
        this.module = module;
        this.panel = panel;
        refreshWidgets();
    }

    public void setPosition(float x, float y, float width) {
        this.x = x;
        this.y = y;
        this.width = width;
    }

    public float getHeight() {
        float h = ROW_HEIGHT;
        if (expanded) h += widgetsHeight();
        return h;
    }

    private float widgetsHeight() {
        float h = 0;
        for (Widget widget : widgets) h += widget.getHeight();
        return h;
    }

    private void refreshWidgets() {
        SearchField search = panel.getGui().getSearchField();
        // A module-name match shows the whole module, not just the settings whose own
        // names happen to contain the query.
        boolean wholeModule = search.matchesModule(module);
        List<Setting> visible = new ArrayList<>();
        for (Setting setting : module.getSettings()) {
            if (!module.isSettingVisible(setting)) continue;
            if (!wholeModule && !matchesSearch(setting, search)) continue;
            visible.add(setting);
        }
        // A module with no settings still needs its bind row, so an empty widget list
        // cannot be treated as already built while the bind widget is still missing.
        boolean needsBind = module.canBind() && bindWidget == null;
        boolean same = !needsBind && builtSettings.size() == visible.size()
                && builtWhileFiltering == search.isFiltering();
        if (same) {
            for (int i = 0; i < visible.size(); i++) {
                if (builtSettings.get(i) != visible.get(i)) {
                    same = false;
                    break;
                }
            }
        }
        if (same) return;

        widgets.clear();
        builtSettings.clear();
        builtWhileFiltering = search.isFiltering();
        for (int i = 0; i < visible.size(); i++) {
            Setting setting = visible.get(i);
            String group = setting.getGroup();
            if (group == null) {
                addSettingWidget(setting);
                continue;
            }
            int end = i + 1;
            while (end < visible.size() && group.equals(visible.get(end).getGroup())) end++;
            SettingsDropdown dropdown = new SettingsDropdown(
                    module.getName(), group, visible.subList(i, end));
            dropdown.setForcedExpanded(search.isFiltering());
            widgets.add(dropdown);
            i = end - 1;
        }
        builtSettings.addAll(visible);
        if (module.canBind()) {
            bindWidget = new BindWidget(module);
            widgets.add(bindWidget);
        }
    }

    private void addSettingWidget(Setting setting) {
        Widget widget = Widget.forSetting(setting);
        if (widget != null) widgets.add(widget);
    }

    private boolean matchesSearch(Setting setting, SearchField search) {
        if (search == null || !search.isFiltering()) return true;
        if (search.matches(setting.getName()) || search.matches(NameFormat.setting(setting))) return true;
        String group = setting.getGroup();
        return group != null && search.matches(group);
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean expanded) {
        if (this.expanded == expanded) return;
        if (expanded) panel.getGui().collapseExpandedModules(this);
        this.expanded = expanded;
        if (expanded) refreshWidgets();
        panel.getGui().invalidateLayout();
    }

    /** Flashes the row so Enter/Tab navigation visibly lands somewhere. */
    public void highlight() {
        highlightUntil = System.currentTimeMillis() + 900L;
    }

    /** Rebuilds the filtered widget list now; used before the panel measures its width. */
    public void refresh() {
        refreshWidgets();
    }

    /** Middle-click and the small star both flip the favourite; returned to the panel list. */
    private void toggleFavorite() {
        module.setFavorite(!module.isFavorite());
        TwoCrit.scheduleSave();
        panel.getGui().invalidateLayout();
    }

    private boolean overFavoriteStar(float mx) {
        String indicator = expanded ? "-" : "+";
        float indicatorX = x + width - 5 - RenderUtil.getGuiTextWidth(indicator);
        float starWidth = RenderUtil.getGuiTextWidth("*");
        float starX = indicatorX - 6 - starWidth;
        return mx >= starX - 3 && mx <= starX + starWidth + 3;
    }

    /** Hidden while the filter excludes this module, either by name or by its settings. */
    public boolean matchesFilter(SearchField search) {
        if (search == null) return true;
        if (search.isFavoritesOnly() && !module.isFavorite()) return false;
        if (!search.isFiltering()) return true;
        if (search.matchesModule(module)) return true;
        for (Setting setting : module.getSettings()) {
            if (module.isSettingVisible(setting) && matchesSearch(setting, search)) return true;
        }
        return false;
    }

    public BindWidget getBindWidget() {
        return bindWidget;
    }

    public List<Widget> getWidgets() {
        return widgets;
    }

    public Module getModule() {
        return module;
    }

    public void draw(float mx, float my) {
        // Collapsed rows draw no widgets, so rebuilding their filtered list every frame was
        // pure overhead; only an expanded row can show or measure them.
        if (expanded) refreshWidgets();
        float rowHeight = ROW_HEIGHT;
        boolean hovered = mx >= x && mx <= x + width && my >= y && my <= y + rowHeight;
        // Rows bleed to the panel's full width, the way the reference highlights them; the
        // scrollbar gutter is still part of the row's fill.
        float full = panel.getWidth();

        if (module.isEnabled()) {
            RenderUtil.drawRect(x, y, full, rowHeight, Theme.ACCENT);
        }
        if (hovered) {
            RenderUtil.drawRect(x, y, full, rowHeight, Theme.MODULE_HOVER);
        }
        if (System.currentTimeMillis() < highlightUntil) {
            RenderUtil.drawRect(x, y, full, 1, 0xFFFFFFFF);
            RenderUtil.drawRect(x, y + rowHeight - 1, full, 1, 0xFFFFFFFF);
        }

        int textColor = module.isEnabled() ? Theme.TEXT : Theme.TEXT_GRAY;
        RenderUtil.drawGuiString(NameFormat.module(module), x + 7, RenderUtil.guiTextY(y, rowHeight), textColor);

        // The expander only appears under the cursor; at rest the rows stay as clean as the
        // reference. A favourite keeps its star visible, left of the expander's slot.
        String indicator = expanded ? "-" : "+";
        float indicatorX = x + width - 5 - RenderUtil.getGuiTextWidth(indicator);
        if (module.isFavorite() || hovered) {
            String star = "*";
            float starX = indicatorX - 6 - RenderUtil.getGuiTextWidth(star);
            int starColor = module.isFavorite()
                    ? (module.isEnabled() ? Theme.TEXT : Theme.ACCENT)
                    : Theme.TEXT_FAINT;
            RenderUtil.drawGuiString(star, starX, RenderUtil.guiTextY(y, rowHeight), starColor);
        }
        if (hovered) {
            RenderUtil.drawGuiString(indicator, indicatorX, RenderUtil.guiTextY(y, rowHeight),
                    module.isEnabled() ? 0xFFFFFFFF : Theme.TEXT_GRAY);
        }

        if (expanded) {
            float wh = widgetsHeight();
            RenderUtil.drawRect(x, y + rowHeight, full, wh, Theme.BODY_BG);

            float wy = y + rowHeight;
            // Everything under the module row draws one size down, the way the reference
            // client's config list sets its settings in a smaller face than its module names.
            float previousTextScale = RenderUtil.getGuiTextScale();
            RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
            try {
                for (Widget widget : widgets) {
                    widget.setPosition(x + 4, wy, width - 8, widget.getHeight());
                    widget.draw(mx, my);
                    wy += widget.getHeight();
                }
            } finally {
                RenderUtil.setGuiTextScale(previousTextScale);
            }
            RenderUtil.drawRect(x, y + rowHeight + wh - 1, full, 1, Theme.SEPARATOR);
        } else {
            RenderUtil.drawRect(x, y + rowHeight - 1, full, 1, Theme.SEPARATOR);
        }
    }

    public boolean onClick(float mx, float my, int button) {
        if (my > y + ROW_HEIGHT) {
            if (!expanded) return false;
            for (Widget widget : widgets) {
                if (widget.contains(mx, my)) {
                    return widget.onClick(mx, my, button);
                }
            }
            return false;
        }

        if (button == 1) {
            setExpanded(!expanded);
            return true;
        }
        if (button == 2) {
            toggleFavorite();
            return true;
        }
        if (button == 0 && overFavoriteStar(mx)) {
            toggleFavorite();
            return true;
        }

        module.toggle();
        return true;
    }
}