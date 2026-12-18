package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.module.Category;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Shared state for the category panels: the body height the screen gives them and the
 * single-expanded-module rule. Both menu styles build their panels on one host.
 */
final class MenuHost {

    private final List<Panel> panels = new ArrayList<>();
    private float maxPanelHeight = 200f;

    TwoCrit getClient() {
        return TwoCrit.INSTANCE;
    }

    /** Builds the category panels on first use, so the ImGui style never pays for them. */
    List<Panel> getPanels() {
        if (panels.isEmpty()) {
            for (Category category : Category.values()) {
                panels.add(category == Category.FRIENDS
                        ? new FriendsPanel(category, this) : new Panel(category, this));
            }
        }
        return Collections.unmodifiableList(panels);
    }

    float getMaxPanelHeight() {
        return maxPanelHeight;
    }

    /** Used by the column layout, which gives every category the same body height. */
    void setMaxPanelHeight(float height) {
        this.maxPanelHeight = Math.max(20f, height);
    }

    /** Only one module's settings may be expanded at a time, across every panel. */
    void collapseExpandedModules(ModuleButton keep) {
        for (Panel panel : panels) {
            panel.collapseExpandedExcept(keep);
        }
    }
}
