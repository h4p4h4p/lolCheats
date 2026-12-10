package com.twocrit.gui;

/**
 * The one open dropdown or colour picker, shared by every panel.
 *
 * <p>Each popup type used to keep its own static "open" widget and the menu had to close the
 * other two by hand. One registry keeps the rule in a single place: opening a popup closes the
 * previous one, and a click, a wheel event or Escape reaches only that popup.</p>
 */
final class Popups {

    /** A control that draws its list after the module rows so nothing covers it. */
    interface Popup {

        void drawPopup(float mx, float my, float bottomLimit);

        boolean popupClick(float mx, float my, int button);

        /** @return true when the wheel was used by the list */
        default boolean popupScroll(float mx, float my, int wheel) {
            return false;
        }

        /** Clears per-open state such as a colour drag in progress. */
        default void onPopupClosed() {
        }
    }

    private static Popup open;

    private Popups() {
    }

    static void open(Popup popup) {
        if (open != null && open != popup) open.onPopupClosed();
        open = popup;
    }

    static void close() {
        if (open != null) {
            open.onPopupClosed();
            open = null;
        }
    }

    static boolean isOpen() {
        return open != null;
    }

    static boolean isOpen(Popup popup) {
        return open == popup;
    }

    static void draw(float mx, float my, float bottomLimit) {
        if (open != null) open.drawPopup(mx, my, bottomLimit);
    }

    static boolean click(float mx, float my, int button) {
        return open != null && open.popupClick(mx, my, button);
    }

    static boolean scroll(float mx, float my, int wheel) {
        return open != null && open.popupScroll(mx, my, wheel);
    }
}
