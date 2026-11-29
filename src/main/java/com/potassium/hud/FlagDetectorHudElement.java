package com.potassium.hud;

import com.potassium.Potassium;
import com.potassium.module.FlagDetector;
import com.potassium.module.Module;
import com.potassium.util.RenderUtil;

/**
 * The FlagDetector counters as a HUD row.
 *
 * <p>The three counters used to be a centred, hard-coded overlay drawn by the module itself.
 * As an element they get the same plate as every other HUD row, a position the editor can drag
 * and the config remembers, and they disappear with the HUD instead of drawing on top of it.</p>
 */
public class FlagDetectorHudElement extends HudElement {

    private static final int ROW_GAP = 2;
    private static final int SETBACK_COLOR = 0xFF55FF55;
    private static final int ROTATION_COLOR = 0xFFFFD24A;
    private static final int COMBAT_COLOR = 0xFFFF5555;

    public FlagDetectorHudElement() {
        x = 2;
        y = 100;
    }

    @Override
    public String getId() {
        return "flagDetector";
    }

    @Override
    public String getDisplayName() {
        return "FlagDetector";
    }

    @Override
    public int getWidth() {
        FlagDetector detector = detector();
        if (detector == null) return 0;
        int width = RenderUtil.getGuiTextWidthInt(setbacks(detector));
        width = Math.max(width, RenderUtil.getGuiTextWidthInt(rotations(detector)));
        return Math.max(width, RenderUtil.getGuiTextWidthInt(combat(detector)));
    }

    @Override
    public int getHeight() {
        return RenderUtil.getGuiTextHeightInt() * 3 + ROW_GAP * 2;
    }

    @Override
    public boolean isVisible() {
        FlagDetector detector = detector();
        return detector != null && detector.isEnabled() && detector.isOverlayEnabled();
    }

    @Override
    public boolean isEnabled() {
        FlagDetector detector = detector();
        return detector != null && detector.isOverlayEnabled();
    }

    @Override
    public void render(int x, int y) {
        FlagDetector detector = detector();
        if (detector == null) return;

        int lineHeight = RenderUtil.getGuiTextHeightInt();
        RenderUtil.drawGuiStringShadow(setbacks(detector), x, y, SETBACK_COLOR);
        int lineY = y + lineHeight + ROW_GAP;
        RenderUtil.drawGuiStringShadow(rotations(detector), x, lineY, ROTATION_COLOR);
        lineY += lineHeight + ROW_GAP;
        RenderUtil.drawGuiStringShadow(combat(detector), x, lineY, COMBAT_COLOR);
    }

    private String setbacks(FlagDetector detector) {
        return "Setbacks: " + detector.getSetbackFlags();
    }

    private String rotations(FlagDetector detector) {
        return "Rotation Flags: " + detector.getRotationFlags();
    }

    private String combat(FlagDetector detector) {
        return "Combat Flags: " + detector.getCombatFlags();
    }

    private FlagDetector detector() {
        if (Potassium.INSTANCE == null || Potassium.INSTANCE.moduleManager == null) return null;
        Module module = Potassium.INSTANCE.moduleManager.getModule("FlagDetector");
        return module instanceof FlagDetector ? (FlagDetector) module : null;
    }
}
