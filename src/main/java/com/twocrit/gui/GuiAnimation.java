package com.twocrit.gui;

import com.twocrit.module.HUD;
import net.minecraft.client.renderer.GlStateManager;

/**
 * Opening animation for the ClickGUI: fade alpha, scale and offset, plus the inverse mapping
 * that keeps hit-testing on the animated window. The mode and duration come from the HUD, so a
 * setting change restarts the animation on the next frame.
 */
final class GuiAnimation {

    private long openedAt;
    private String lastMode;
    private long lastDuration = -1L;

    private float alpha = 1f;
    private float scale = 1f;
    private float offsetX;
    private float offsetY;
    private float centerX;
    private float centerY;

    float alpha() {
        return alpha;
    }

    float scale() {
        return scale;
    }

    float offsetX() {
        return offsetX;
    }

    float offsetY() {
        return offsetY;
    }

    float centerX() {
        return centerX;
    }

    float centerY() {
        return centerY;
    }

    void prepare(float viewWidth, float viewHeight) {
        HUD hud = HUD.get();
        String mode = hud == null ? HUD.ANIMATION_NONE : hud.getAnimationMode();
        long duration = hud == null ? 0L : hud.getAnimationDuration();
        if (lastMode == null || !mode.equals(lastMode) || duration != lastDuration) {
            lastMode = mode;
            lastDuration = duration;
            openedAt = System.currentTimeMillis();
        }

        float linear = linear(duration);
        float progress = easeOutCubic(linear);
        centerX = viewWidth / 2f;
        centerY = viewHeight / 2f;
        alpha = HUD.ANIMATION_FADE.equals(mode) ? progress : 1f;
        scale = HUD.ANIMATION_SCALE.equals(mode)
                ? 0.93f + 0.07f * progress
                : HUD.ANIMATION_POP.equals(mode)
                ? 0.82f + 0.18f * backOut(linear) : 1f;
        offsetY = HUD.ANIMATION_SLIDE.equals(mode)
                ? (1f - progress) * 28f
                : HUD.ANIMATION_DROP.equals(mode)
                ? -(1f - progress) * 28f : 0f;
        offsetX = HUD.ANIMATION_SLIDE_RIGHT.equals(mode)
                ? (1f - progress) * 36f : 0f;
    }

    /** Linear position in the opening animation, clamped to its two ends. */
    private float linear(long duration) {
        if (openedAt == 0L || duration <= 0L) return 1f;
        float value = (System.currentTimeMillis() - openedAt) / (float) duration;
        return Math.max(0f, Math.min(1f, value));
    }

    /** Ease-out cubic, so the menu settles rather than stopping abruptly. */
    private static float easeOutCubic(float linear) {
        float remaining = 1f - linear;
        return 1f - remaining * remaining * remaining;
    }

    /** Back-out easing: overshoots slightly before settling, used by Pop. */
    private static float backOut(float linear) {
        float shifted = linear - 1f;
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        return 1f + c3 * shifted * shifted * shifted + c1 * shifted * shifted;
    }

    void applyTransform() {
        if (scale == 1f && offsetX == 0f && offsetY == 0f) return;
        GlStateManager.translate(centerX + offsetX, centerY + offsetY, 0f);
        GlStateManager.scale(scale, scale, 1f);
        GlStateManager.translate(-centerX, -centerY, 0f);
    }

    /** Inverse of the opening transform, so hit-testing follows the animated window. */
    float inverseX(float x) {
        if (scale == 1f && offsetX == 0f) return x;
        return centerX + (x - offsetX - centerX) / scale;
    }

    float inverseY(float y) {
        if (scale == 1f && offsetY == 0f) return y;
        return centerY + (y - offsetY - centerY) / scale;
    }

    /** A fresh open gets a fresh animation, even if the previous one finished. */
    void reset() {
        openedAt = 0L;
        lastMode = null;
        lastDuration = -1L;
    }
}
