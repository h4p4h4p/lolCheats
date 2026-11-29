package com.potassium.gui;

import com.potassium.module.Module;
import com.potassium.util.RenderUtil;
import org.lwjgl.input.Keyboard;

import java.util.Locale;

/**
 * Floating filter for the module list. Typing hides every setting that does not match, and any
 * module left without a matching setting disappears too, so modules with a lot of settings stay
 * navigable without scrolling past every row.
 *
 * <p>Module names and categories are matched as well, so the field is also a way to find a
 * module rather than only a setting. The star on the left turns the same filter into
 * favourites-only. Both filters share one version number, which the panel list uses to cache
 * its visible rows until something actually changes.</p>
 */
public class SearchField {

    private static final String PLACEHOLDER = "Search modules, settings...";
    private static final int MAX_QUERY = 32;
    private static final float WIDTH = 220f;
    private static final float HEIGHT = 15f;
    private static final float STAR_ZONE = 16f;

    private final StringBuilder query = new StringBuilder();
    private float x;
    private float y;
    private boolean focused;
    private boolean favoritesOnly;
    private int version;

    public void layout(int screenWidth, int screenHeight) {
        x = Math.max(4, (screenWidth - WIDTH) / 2f);
        y = screenHeight - HEIGHT - 4;
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    public float getWidth() {
        return WIDTH;
    }

    public float getHeight() {
        return HEIGHT;
    }

    /** X where a result count can be drawn, just right of the field. */
    public float getCountX() {
        return x + WIDTH + 7;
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
        return mx >= x && mx <= x + WIDTH && my >= y && my <= y + HEIGHT;
    }

    public boolean matches(String text) {
        if (!isFiltering()) return true;
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerQuery());
    }

    /** Module-name and category matching, so typing "aura" finds KillAura itself. */
    public boolean matchesModule(Module module) {
        if (!isFiltering()) return true;
        return matches(module.getName()) || matches(module.getCategory().getName());
    }

    public void draw(float mx, float my) {
        boolean hovered = contains(mx, my);
        int border = focused ? Theme.ACCENT : Theme.PANEL_BORDER;
        RenderUtil.drawRect(x, y, WIDTH, HEIGHT, focused ? 0xF0161920 : 0xE0121419);
        RenderUtil.drawRect(x, y, WIDTH, 1, border);
        RenderUtil.drawRect(x, y + HEIGHT - 1, WIDTH, 1, border);
        RenderUtil.drawRect(x, y, 1, HEIGHT, border);
        RenderUtil.drawRect(x + WIDTH - 1, y, 1, HEIGHT, border);

        // Favourites chip: the star doubles as the filter's toggle.
        boolean starHovered = mx >= x + 2 && mx <= x + STAR_ZONE && my >= y && my <= y + HEIGHT;
        int starColor = favoritesOnly ? Theme.ACCENT : (starHovered ? Theme.TEXT : Theme.TEXT_FAINT);
        RenderUtil.drawGuiString("*", x + 6, RenderUtil.guiTextY(y, HEIGHT), starColor);
        RenderUtil.drawRect(x + STAR_ZONE, y + 3, 1, HEIGHT - 6, Theme.PANEL_BORDER);

        String text = isFiltering() ? query.toString() : PLACEHOLDER;
        int color = isFiltering() ? Theme.TEXT : (hovered ? Theme.TEXT_DIM : Theme.TEXT_GRAY);

        float tx = x + STAR_ZONE + 5;
        float textY = RenderUtil.guiTextY(y, HEIGHT);
        if (isFiltering() && (System.currentTimeMillis() / 450L) % 2 == 0) {
            tx += RenderUtil.getGuiTextWidth(text);
            RenderUtil.drawRect(tx + 1, textY, 1, RenderUtil.getGuiTextHeight(), Theme.ACCENT);
        }
        RenderUtil.drawGuiString(text, tx, textY, color);
    }

    public boolean onClick(float mx, float my, int button) {
        if (button != 0 || !contains(mx, my)) return false;
        if (mx <= x + STAR_ZONE) {
            favoritesOnly = !favoritesOnly;
            version++;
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
