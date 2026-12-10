package com.twocrit.gui;

import com.twocrit.module.Category;

/**
 * One entry in the menu's sidebar. A category panel lists modules; the Targets section lists
 * shared settings. Both fill the same content area, so the window only needs this contract.
 */
interface GuiSection {

    String getName();

    /** The category this section lists, or null for a section without modules. */
    Category getCategory();

    void setPosition(float x, float y);

    void setForcedWidth(float width);

    void draw(float mx, float my);

    boolean contains(float mx, float my);

    boolean onClick(float mx, float my, int button);

    void scrollBy(float amount);

    void stopScrollbarDrag();

    boolean showsEmptyState();
}
