package com.twocrit.hud;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.module.Hotkeys;
import com.twocrit.module.Module;
import com.twocrit.util.BindKeys;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * The hotkey list as a HUD element. Until the user drags it, the list sits on the top-left
 * corner. The Hotkeys module owns the on/off switch.
 */
public class HotkeysHudElement extends HudElement {

    private static final int LINE_GAP = 1;
    private static final int DEFAULT_MARGIN = 2;

    private boolean positioned;

    @Override
    public String getId() {
        return "keybinds";
    }

    @Override
    public String getDisplayName() {
        return "Hotkeys";
    }

    @Override
    public int getWidth() {
        List<Row> rows = rows();
        if (rows.isEmpty()) return RenderUtil.getGuiTextWidthInt("No keybinds");
        int widest = 0;
        for (Row row : rows) {
            widest = Math.max(widest, RenderUtil.getGuiTextWidthInt(row.name) + 3
                    + RenderUtil.getGuiTextWidthInt(row.key));
        }
        return widest;
    }

    @Override
    public int getHeight() {
        int count = Math.max(1, rows().size());
        return count * (RenderUtil.getGuiTextHeightInt() + LINE_GAP) - LINE_GAP;
    }

    @Override
    public boolean isVisible() {
        return isEnabled();
    }

    @Override
    public boolean isEnabled() {
        Hotkeys module = module();
        return module != null && module.isEnabled();
    }

    @Override
    public boolean hasStoredPosition() {
        return positioned;
    }

    @Override
    public int getX() {
        return positioned ? x : DEFAULT_MARGIN;
    }

    @Override
    public int getY() {
        return positioned ? y : DEFAULT_MARGIN;
    }

    @Override
    public int getStoredX() {
        return positioned ? x : getX();
    }

    @Override
    public int getStoredY() {
        return positioned ? y : getY();
    }

    @Override
    public void setX(int value) {
        if (!positioned) {
            y = getY();
            positioned = true;
        }
        x = value;
    }

    @Override
    public void setY(int value) {
        if (!positioned) {
            x = getX();
            positioned = true;
        }
        y = value;
    }

    /** Restores both axes together so a config load cannot leave one side on its default. */
    public void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
        this.positioned = true;
    }

    @Override
    public void render(int x, int y) {
        List<Row> rows = rows();
        if (rows.isEmpty()) {
            RenderUtil.drawGuiStringShadow("No keybinds", x, y, Theme.TEXT_GRAY);
            return;
        }
        for (Row row : rows) {
            int nameColor = row.module.isEnabled() ? Theme.ACCENT : Theme.TEXT_GRAY;
            RenderUtil.drawGuiStringShadow(row.name, x, y, nameColor);
            RenderUtil.drawGuiStringShadow(row.key, x + RenderUtil.getGuiTextWidthInt(row.name) + 3, y,
                    Theme.TEXT_GRAY);
            y += RenderUtil.getGuiTextHeightInt() + LINE_GAP;
        }
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return rows;

        for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
            if (module.canBind() && BindKeys.isBound(module.getKey())) {
                rows.add(new Row(module, keyName(module)));
            }
        }
        rows.sort((a, b) -> a.module.getName().compareToIgnoreCase(b.module.getName()));
        return rows;
    }

    private String keyName(Module module) {
        String name = BindKeys.name(module.getKey());
        return "[" + (module.isHoldBind() ? name + " (Hold)" : name) + "]";
    }

    private Hotkeys module() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("Hotkeys");
        return module instanceof Hotkeys ? (Hotkeys) module : null;
    }

    private static final class Row {
        private final Module module;
        private final String name;
        private final String key;

        private Row(Module module, String key) {
            this.module = module;
            this.name = NameFormat.module(module);
            this.key = key;
        }
    }
}
