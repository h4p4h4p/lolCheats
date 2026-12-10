package com.twocrit.gui;

/**
 * Palette for the menu and HUD: near-black slate plates, a header band one step lighter, grey
 * labels and a full-width banana-amber highlight on the modules that are on. Accent-derived
 * tints are methods, so a colour change follows the accent instead of freezing the old value.
 */
public class Theme {

    /** Window and row plate. */
    public static final int PANEL_BG = 0xF0131519;
    /** Title bar and other raised bands. */
    public static final int HEADER_BG = 0xF01E1F23;
    /** Settings area and the category sidebar. */
    public static final int BODY_BG = 0xF00E1014;
    /** Search field at rest and while focused. */
    public static final int SEARCH_BG = 0xFF0B0D12;
    public static final int SEARCH_BG_FOCUS = 0xFF12151C;
    /** Window and field outline. */
    public static final int PANEL_BORDER = 0x1FFFFFFF;
    /** Thin dark rule between rows, spanning the full panel width. */
    public static final int SEPARATOR = 0x30000000;
    public static final int HOVER = 0x16FFFFFF;
    /** Slightly brighter than the shared hover, so module rows stand out from other controls. */
    public static final int MODULE_HOVER = 0x26FFFFFF;
    /** Flat plate behind a dropdown value. */
    public static final int FIELD_BG = 0x3D000000;
    public static final int POPUP_BG = 0xFF14161C;
    public static final int POPUP_BORDER = 0xFF08090C;
    public static final int TOGGLE_OFF = 0xFF343A48;
    public static final int SCROLL_TRACK = 0x1AFFFFFF;
    public static int ACCENT = 0xFFF0A612;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int TEXT_DIM = 0xFFD6DAE1;
    /** Disabled row labels. */
    public static final int TEXT_GRAY = 0xFFB2B4B7;
    public static final int TEXT_FAINT = 0xFF6F7276;
    /** Ring around the colour swatch. */
    public static final int SWATCH_RING = 0x40FFFFFF;
    public static final int TRACK = 0xFF2A2F3C;
    public static final int KNOB = 0xFFFFFFFF;
    /** Destructive action, such as removing a friend. */
    public static final int DANGER = 0xFFFF6B6B;

    /** Accent plate behind an open or active field. */
    public static int accentField() {
        return (0x40 << 24) | (ACCENT & 0xFFFFFF);
    }

    /** Accent outline around a focused field, such as the colour hex box. */
    public static int accentFieldStrong() {
        return (0x80 << 24) | (ACCENT & 0xFFFFFF);
    }

    /** Scrollbar thumb. */
    public static int accentScroll() {
        return (0x88 << 24) | (ACCENT & 0xFFFFFF);
    }

    /** Brighter scrollbar thumb, used where the track is narrow. */
    public static int accentScrollStrong() {
        return (0xAA << 24) | (ACCENT & 0xFFFFFF);
    }
}
