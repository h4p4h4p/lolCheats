package com.twocrit.hud;

/** One draggable row of the HUD, positioned in scaled screen pixels. */
public abstract class HudElement {

    /** Bottom-right drag scaling limits, so an element cannot vanish or cover the screen. */
    private static final float MIN_SCALE = 0.5f;
    private static final float MAX_SCALE = 3.0f;

    protected int x;
    protected int y;
    private float scale = 1.0f;

    /** Stable key used to persist this element's position. */
    public abstract String getId();

    /** Label shown while editing the HUD. */
    public abstract String getDisplayName();

    public abstract int getWidth();

    public abstract int getHeight();

    public abstract boolean isVisible();

    /**
     * False when the element's own toggle hides it. HUD editing skips these too, so an
     * element that is switched off does not sit on the canvas as a ghost. Content-dependent
     * elements (armor and potions) are enabled by their dropdown selection alone, so they
     * can be positioned before they have anything to show.
     */
    public boolean isEnabled() {
        return true;
    }

    /** Draws at the given position instead of the stored one, so the editor can preview. */
    public abstract void render(int x, int y);

    /** True for elements that paint their own panel, so the HUD skips its generic plate. */
    public boolean drawsOwnBackground() {
        return false;
    }

    public int getX() {
        return x;
    }

    /** False for elements whose default position follows the screen edge. */
    public boolean hasStoredPosition() {
        return true;
    }

    public int getStoredX() {
        return x;
    }

    public int getStoredY() {
        return y;
    }

    public int getY() {
        return y;
    }

    public void setX(int x) {
        this.x = x;
    }

    public void setY(int y) {
        this.y = y;
    }

    public float getScale() {
        return scale;
    }

    public void setScale(float value) {
        if (Float.isNaN(value)) return;
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
    }

    /** Drawn width after the element scale. */
    public int getScaledWidth() {
        return Math.max(1, Math.round(getWidth() * scale));
    }

    /** Drawn height after the element scale. */
    public int getScaledHeight() {
        return Math.max(1, Math.round(getHeight() * scale));
    }

    /** Width used for hit testing, so an empty element can still be picked up. */
    public int getHitWidth() {
        return Math.max(12, getScaledWidth());
    }

    public int getHitHeight() {
        return Math.max(9, getScaledHeight());
    }
}
