package com.twocrit.gui;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ButtonSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.KeySetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.settings.StringSetting;
import com.twocrit.util.RenderUtil;

public abstract class Widget {

    protected static final int MARKER = 0xFFF5BE5A;
    /** Bar height and handle width of every horizontal slider bar. */
    protected static final float BAR_HEIGHT = 7f;
    protected static final float HANDLE_WIDTH = 3f;
    /** Side of the ClickGUI checkmark box, shared by boolean settings and multi-select rows. */
    protected static final float CHECK_BOX_SIZE = 12f;

    protected float x;
    protected float y;
    protected float width;
    /** One settings row; tall enough to be an easy click target at the menu scale. */
    protected float height = 16;
    /** Track origin and length of a slider row, set by {@link #layoutTrack}. */
    protected float trackX;
    protected float trackW;

    public void setPosition(float x, float y, float width, float height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public float getHeight() {
        return height;
    }

    public boolean contains(float mx, float my) {
        return mx >= x && mx <= x + width && my >= y && my <= y + height;
    }

    /** The text field inside this widget that is capturing keys right now, if any. */
    public TextInput getCapturingText() {
        return this instanceof TextInput && ((TextInput) this).isTextCapturing() ? (TextInput) this : null;
    }

    /** Builds the row for a setting, so top-level and grouped settings share one mapping. */
    public static Widget forSetting(Setting setting) {
        if (setting instanceof SliderSetting) return new SliderWidget((SliderSetting) setting);
        if (setting instanceof RangeSetting) return new RangeWidget((RangeSetting) setting);
        if (setting instanceof BooleanSetting) return new BooleanWidget((BooleanSetting) setting);
        if (setting instanceof ModeSetting) return new ModeWidget((ModeSetting) setting);
        if (setting instanceof ColorSetting) return new ColorWidget((ColorSetting) setting);
        if (setting instanceof StringSetting) return new StringWidget((StringSetting) setting);
        if (setting instanceof SelectSetting) return new SelectWidget((SelectSetting) setting);
        if (setting instanceof KeySetting) return new KeyWidget((KeySetting) setting);
        if (setting instanceof ButtonSetting) return new ButtonWidget((ButtonSetting) setting);
        return null;
    }

    /**
     * Lays out a slider's track: the label's zone on the left, the value column on the right.
     * The value width passed in is the widest the text can get, so the bar keeps its length
     * while a value is dragged instead of resizing as the text gains a digit.
     */
    protected void layoutTrack(String label, float valueWidth, float minWidth) {
        trackX = x + RenderUtil.getGuiTextWidth(label) + 10;
        trackW = Math.max((x + width - 12 - valueWidth) - trackX, minWidth);
    }

    /**
     * Where a value sits along a track, clamped to it. Shared by the single and range sliders
     * so both map a setting onto the same pixels.
     */
    protected static float valueFraction(double value, double min, double max) {
        double range = max - min;
        double fraction = range == 0.0D ? 0.0D : (value - min) / range;
        if (Double.isNaN(fraction) || Double.isInfinite(fraction)) return 0f;
        return (float) Math.max(0.0D, Math.min(1.0D, fraction));
    }

    /**
     * Draws one slider bar: the dark track, the accent fill between its two value points and a
     * white handle inside each filled end. A single slider is this same bar with its low point
     * fixed at the track's start and no handle there, so both controls have one geometry.
     *
     * @param active the row is hovered or dragging, which swaps the accent for the marker
     */
    protected static void drawBar(float trackX, float trackW, float y, float height,
            float low, float high, boolean lowHandle, boolean active) {
        float trackEnd = trackX + trackW;
        float barY = y + height / 2f - BAR_HEIGHT / 2f;
        float start = Math.max(trackX, Math.min(low, trackEnd));
        float end = Math.max(start, Math.min(high, trackEnd));

        RenderUtil.drawRect(trackX, barY, trackW, BAR_HEIGHT, Theme.TRACK);
        // Less than a whole pixel of fill draws nothing, and the handles already cover it.
        if (end - start >= 1f) {
            RenderUtil.drawRect(start, barY, end - start, BAR_HEIGHT,
                    active ? MARKER : Theme.ACCENT);
        }
        if (lowHandle) drawHandle(start, barY, trackX, trackEnd, false);
        drawHandle(end, barY, trackX, trackEnd, true);
    }

    /** A ClickGUI checkbox: a dark or accent-tinted box, with an accent check when on. */
    protected static void drawClickGuiCheckBox(float x, float y, boolean checked) {
        RenderUtil.drawRect(x, y, CHECK_BOX_SIZE, CHECK_BOX_SIZE,
                checked ? Theme.accentField() : Theme.TOGGLE_OFF);
        if (checked) drawCheckmark(x, y, CHECK_BOX_SIZE, Theme.ACCENT);
    }

    /** A two-stroke pixel checkmark inside a square box of the given size. */
    protected static void drawCheckmark(float x, float y, float size, int color) {
        float unit = size / 15f;
        // Short leg down to the corner, long leg back up.
        for (int i = 0; i < 4; i++) {
            RenderUtil.drawRect(x + (3 + i) * unit, y + (8 + i) * unit,
                    2f * unit, 2f * unit, color);
        }
        for (int i = 0; i < 7; i++) {
            RenderUtil.drawRect(x + (6 + i) * unit, y + (11 - i) * unit,
                    2f * unit, 2f * unit, color);
        }
    }

    /** A handle covers the filled end it moves, clamped so it never spills off the track. */
    private static void drawHandle(float point, float barY, float trackX, float trackEnd,
            boolean atEnd) {
        float left = atEnd ? point - HANDLE_WIDTH : point;
        left = Math.max(trackX, Math.min(left, trackEnd - HANDLE_WIDTH));
        RenderUtil.drawRect(left, barY, HANDLE_WIDTH, BAR_HEIGHT, Theme.KNOB);
    }

    public abstract void draw(float mx, float my);

    public boolean onClick(float mx, float my, int button) {
        return false;
    }

    public float getPreferredWidth() {
        return 100;
    }
}