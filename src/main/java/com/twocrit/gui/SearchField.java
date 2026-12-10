package com.twocrit.gui;

import com.twocrit.module.Module;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import org.lwjgl.input.Keyboard;

import java.util.Locale;

/**
 * Filter for the module list, docked in the window's title bar so it never floats over the
 * game or hides below the panels.
 *
 * <p>Module names and categories are matched as well, so the field is also a way to find a
 * module rather than only a setting. The star on the left turns the same filter into
 * favourites-only; the x on the right clears the query. Both filters share one version number,
 * which the panel list uses to cache its visible rows until something actually changes.</p>
 */
public class SearchField {

    static final float HEIGHT = 16f;
    private static final String PLACEHOLDER = "Search";
    private static final int MAX_QUERY = 32;
    private static final float STAR_ZONE = 15f;
    private static final float CLEAR_ZONE = 13f;

    private final StringBuilder query = new StringBuilder();
    private float x;
    private float y;
    private float width;
    private boolean focused;
    private boolean favoritesOnly;
    private int version;

    public void layout(float x, float y, float width) {
        this.x = x;
        this.y = y;
        this.width = Math.max(60f, width);
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    public float getWidth() {
        return width;
    }

    public float getHeight() {
        return HEIGHT;
    }

    public String query() {
        return query.toString();
    }

    private String lowerQuery() {
        return query.toString().toLowerCase(Locale.ROOT);
    }

    public boolean isFiltering() {
        return query.length() > 0;
    }

    public boolean isFocused() {
        return focused;
    }

    public boolean isFavoritesOnly() {
        return favoritesOnly;
    }

    /** Changes whenever the visible set can change, so panel caches can key on it. */
    public int version() {
        return version;
    }

    public void focus() {
        focused = true;
    }

    public void clear() {
        if (query.length() == 0) return;
        query.setLength(0);
        version++;
    }

    public void unfocus() {
        focused = false;
    }

    public boolean contains(float mx, float my) {
        return mx >= x && mx <= x + width && my >= y && my <= y + HEIGHT;
    }

    public boolean matches(String text) {
        if (!isFiltering()) return true;
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerQuery());
    }

    /** Module-name and category matching, so typing "aura" finds KillAura itself. */
    public boolean matchesModule(Module module) {
        if (!isFiltering()) return true;
        return matches(module.getName()) || matches(NameFormat.module(module))
                || matches(module.getCategory().getName());
    }

    public void draw(float mx, float my) {
        boolean hovered = contains(mx, my);
        int border = focused ? Theme.ACCENT : (hovered ? Theme.TEXT_FAINT : Theme.PANEL_BORDER);
        RenderUtil.drawRect(x, y, width, HEIGHT, focused ? Theme.SEARCH_BG_FOCUS : Theme.SEARCH_BG);
        RenderUtil.drawRect(x, y, width, 1, border);
        RenderUtil.drawRect(x, y + HEIGHT - 1, width, 1, border);
        RenderUtil.drawRect(x, y, 1, HEIGHT, border);
        RenderUtil.drawRect(x + width - 1, y, 1, HEIGHT, border);

        // Favourites chip: the star doubles as the filter's toggle.
        float starRight = x + STAR_ZONE;
        boolean starHovered = mx >= x + 2 && mx <= starRight && my >= y && my <= y + HEIGHT;
        int starColor = favoritesOnly ? Theme.ACCENT
                : (starHovered ? Theme.TEXT : Theme.TEXT_FAINT);
        RenderUtil.drawGuiString("*", x + 5, RenderUtil.guiTextY(y, HEIGHT), starColor);
        RenderUtil.drawRect(starRight, y + 3, 1, HEIGHT - 6, Theme.PANEL_BORDER);

        String text = isFiltering() ? query.toString() : PLACEHOLDER;
        int color = isFiltering() ? Theme.TEXT : (hovered ? Theme.TEXT_DIM : Theme.TEXT_GRAY);
        float tx = x + STAR_ZONE + 5;
        float textY = RenderUtil.guiTextY(y, HEIGHT);
        float clearX = x + width - CLEAR_ZONE;

        RenderUtil.enableScissor(tx, y + 2, Math.max(0f, clearX - tx - 2f), HEIGHT - 4,
                ClickGUI.pixelsPerUnit());
        try {
            if (isFiltering() && (System.currentTimeMillis() / 450L) % 2 == 0) {
                float cursor = tx + RenderUtil.getGuiTextWidth(text);
                RenderUtil.drawRect(cursor + 1, textY, 1, RenderUtil.getGuiTextHeight(),
                        Theme.ACCENT);
            }
            RenderUtil.drawGuiString(text, tx, textY, color);
        } finally {
            RenderUtil.disableScissor();
        }

        if (isFiltering()) {
            boolean clearHovered = mx >= clearX && mx <= x + width - 2
                    && my >= y && my <= y + HEIGHT;
            RenderUtil.drawGuiString("x", clearX, textY,
                    clearHovered ? Theme.TEXT : Theme.TEXT_FAINT);
        }
    }

    public boolean onClick(float mx, float my, int button) {
        if (button != 0 || !contains(mx, my)) return false;
        if (mx <= x + STAR_ZONE) {
            favoritesOnly = !favoritesOnly;
            version++;
            return true;
        }
        if (isFiltering() && mx >= x + width - CLEAR_ZONE) {
            clear();
            return true;
        }
        focused = true;
        return true;
    }

    /** Returns true when the key was consumed by the field. */
    public boolean onKey(char typedChar, int keyCode) {
        if (!focused) return false;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (isFiltering()) clear();
            else focused = false;
            return true;
        }
        if (keyCode == Keyboard.KEY_BACK) {
            if (query.length() > 0) {
                query.setLength(query.length() - 1);
                version++;
            }
            return true;
        }
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            focused = false;
            return true;
        }
        if (typedChar >= ' ' && query.length() < MAX_QUERY) {
            query.append(typedChar);
            version++;
        }
        return true;
    }
}
