package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.RangeSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import net.minecraft.util.MathHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.Locale;

/**
 * Two-handle slider for a {@link RangeSetting}. The knob nearest the click is the one that
 * drags, and the fill between them shows the range the setting covers. The value text is also
 * a text field: clicking it lets both ends be typed as "low-high", the way the single sliders
 * take a typed number.
 */
public class RangeWidget extends Widget implements TextInput {

    private static final int MAX_CHARS = 32;

    private final RangeSetting setting;
    private boolean draggingLow;
    private boolean draggingHigh;

    private boolean capturing;
    private final StringBuilder buffer = new StringBuilder();

    public RangeWidget(RangeSetting setting) {
        this.setting = setting;
    }

    @Override
    public void draw(float mx, float my) {
        if (ImGuiTheme.active()) {
            drawImGui(mx, my);
            return;
        }
        if (draggingLow || draggingHigh) {
            if (Mouse.isButtonDown(0)) {
                update(mx);
            } else {
                draggingLow = false;
                draggingHigh = false;
                TwoCrit.scheduleSave();
            }
        }

        boolean hovered = contains(mx, my);
        computeTrack();
        float lowX = knobX(setting.getLow());
        float highX = knobX(setting.getHigh());

        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6, RenderUtil.guiTextY(y, height), hovered ? Theme.TEXT : Theme.TEXT_GRAY);

        drawBar(trackX, trackW, y, height, lowX, highX, true,
                draggingLow || draggingHigh || hovered);

        String value = display();
        float valueX = x + width - 6 - RenderUtil.getGuiTextWidth(value);
        if (capturing) {
            RenderUtil.drawRect(valueX - 3, y + 1,
                    RenderUtil.getGuiTextWidth(value) + 6, height - 2, Theme.accentField());
        }
        RenderUtil.drawGuiString(value, valueX, RenderUtil.guiTextY(y, height), capturing ? MARKER : Theme.ACCENT);
        if (capturing && (System.currentTimeMillis() / 450L) % 2 == 0) {
            RenderUtil.drawRect(valueX + RenderUtil.getGuiTextWidth(value) + 1, RenderUtil.guiTextY(y, height), 1,
                    RenderUtil.getGuiTextHeight(), MARKER);
        }
    }

    /** ImGui's DragFloatRange2: one sharp frame, a fill between the two grabs. */
    private void drawImGui(float mx, float my) {
        if (draggingLow || draggingHigh) {
            if (Mouse.isButtonDown(0)) {
                update(mx);
            } else {
                draggingLow = false;
                draggingHigh = false;
                TwoCrit.scheduleSave();
            }
        }

        boolean hovered = contains(mx, my);
        computeImGuiTrack();
        float lowX = knobX(setting.getLow());
        float highX = knobX(setting.getHigh());

        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6,
                RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);
        RenderUtil.drawRect(trackX, y + 1f, trackW, height - 2f,
                ImGuiTheme.frameBg(hovered, draggingLow || draggingHigh));
        float fillStart = Math.min(lowX, highX);
        float fillWidth = Math.abs(highX - lowX);
        if (fillWidth >= 1f) {
            RenderUtil.drawRect(fillStart, y + 1f, fillWidth, height - 2f,
                    ImGuiTheme.SLIDER_GRAB);
        }
        RenderUtil.drawRect(Math.max(trackX, lowX - 2f), y + 1f, 4f, height - 2f,
                ImGuiTheme.SLIDER_GRAB_ACTIVE);
        RenderUtil.drawRect(Math.min(highX - 2f, trackX + trackW - 4f), y + 1f, 4f,
                height - 2f, ImGuiTheme.SLIDER_GRAB_ACTIVE);

        String value = display();
        float valueWidth = RenderUtil.getGuiTextWidth(value);
        float valueX = trackX + (trackW - valueWidth) / 2f;
        RenderUtil.drawGuiString(value, valueX, RenderUtil.guiTextY(y, height),
                ImGuiTheme.TEXT);
        if (capturing && (System.currentTimeMillis() / 450L) % 2 == 0) {
            RenderUtil.drawRect(valueX + valueWidth + 1f, RenderUtil.guiTextY(y, height),
                    1f, RenderUtil.getGuiTextHeight(), ImGuiTheme.TEXT);
        }
    }

    private void computeImGuiTrack() {
        trackX = x + 6f + RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 8f;
        trackW = Math.max(24f, x + width - 6f - trackX);
    }

    private String display() {
        if (capturing) return buffer.length() == 0 ? "..." : buffer.toString();
        return format(setting.getLow()) + "-" + format(setting.getHigh());
    }

    private String format(double value) {
        if (setting.getStep() >= 1.0D) return String.format(Locale.ROOT, "%.0f", value);
        int decimals = setting.getStep() >= 0.1D ? 1 : 2;
        return String.format(Locale.ROOT, "%." + decimals + "f", value);
    }

    private float knobX(double value) {
        return trackX + trackW * valueFraction(value, setting.getMin(), setting.getMax());
    }

    private void computeTrack() {
        // Reserve the widest the pair can be; the current text may be narrower, and sizing the
        // track from it made the bar shrink and the handle jump as a dragged value gained a
        // digit. A typed value beyond the range still takes its own width into account.
        String widest = format(setting.getMin()) + "-" + format(setting.getMax());
        float valueWidth = Math.max(RenderUtil.getGuiTextWidth(widest),
                RenderUtil.getGuiTextWidth(display()));
        layoutTrack(NameFormat.setting(setting), valueWidth, 12);
    }

    @Override
    public float getPreferredWidth() {
        float valueWidth = RenderUtil.getGuiTextWidth(display());
        return Math.max(110, RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 10 + 56 + valueWidth + 10);
    }

    private boolean onTrack(float mx, float my) {
        float ty = y + height / 2f - 2f;
        return mx >= trackX - 5 && mx <= trackX + trackW + 5 && my >= ty - 5 && my <= ty + 9;
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (ImGuiTheme.active()) {
            computeImGuiTrack();
            boolean inside = mx >= trackX && mx <= trackX + trackW
                    && my >= y && my <= y + height;
            if (!inside) return false;
            String shown = display();
            float shownWidth = RenderUtil.getGuiTextWidth(shown);
            float shownX = trackX + (trackW - shownWidth) / 2f;
            boolean onValue = mx >= shownX - 2f && mx <= shownX + shownWidth + 2f;
            if (button == 1 || (button == 0 && onValue)) {
                capturing = true;
                draggingLow = false;
                draggingHigh = false;
                buffer.setLength(0);
                return true;
            }
            if (button != 0) return false;
            if (capturing) return true;
            float lowX = knobX(setting.getLow());
            float highX = knobX(setting.getHigh());
            if (Math.abs(highX - lowX) <= 1.0f) {
                boolean upper = mx >= lowX;
                draggingLow = !upper;
                draggingHigh = upper;
            } else {
                boolean lowSide = Math.abs(mx - lowX) <= Math.abs(mx - highX);
                draggingLow = lowSide;
                draggingHigh = !lowSide;
            }
            update(mx);
            return true;
        }
        if (button != 0) return false;
        computeTrack();
        if (hitsTextField(mx, my)) {
            if (!capturing) {
                capturing = true;
                buffer.setLength(0);
            }
            draggingLow = false;
            draggingHigh = false;
            return true;
        }
        if (!onTrack(mx, my)) return false;

        float lowX = knobX(setting.getLow());
        float highX = knobX(setting.getHigh());
        if (Math.abs(highX - lowX) <= 1.0f) {
            // A closed range like Delay's 0-0 puts both handles on one pixel, where the nearest
            // handle cannot be told apart and always answers "low". The low end is clamped by
            // the high one, so that drag would do nothing at all. The side of the click decides
            // instead: right opens the upper end, left opens the lower one.
            boolean upper = mx >= lowX;
            draggingLow = !upper;
            draggingHigh = upper;
        } else {
            boolean lowSide = Math.abs(mx - lowX) <= Math.abs(mx - highX);
            draggingLow = lowSide;
            draggingHigh = !lowSide;
        }
        update(mx);
        return true;
    }

    private void update(float mx) {
        if (setting.getStep() <= 0.0D) return;
        double frac = MathHelper.clamp_double((mx - trackX) / Math.max(trackW, 1f), 0, 1);
        double raw = setting.getMin() + frac * (setting.getMax() - setting.getMin());
        double snapped = Math.round(raw / setting.getStep()) * setting.getStep();
        if (draggingLow) setting.setLow(snapped);
        else if (draggingHigh) setting.setHigh(snapped);
    }

    @Override
    public boolean isTextCapturing() {
        return capturing;
    }

    @Override
    public boolean hitsTextField(float mx, float my) {
        if (ImGuiTheme.active()) {
            computeImGuiTrack();
            return mx >= trackX && mx <= trackX + trackW
                    && my >= y && my <= y + height;
        }
        String shown = format(setting.getLow()) + "-" + format(setting.getHigh());
        float vw = RenderUtil.getGuiTextWidth(shown);
        float vx = x + width - 6 - vw;
        return mx >= vx - 3 && mx <= x + width - 3 && my >= y && my <= y + height;
    }

    @Override
    public boolean onTextKey(char typedChar, int keyCode) {
        if (!capturing) return false;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            cancelTextInput();
            return true;
        }
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            commitTextInput();
            return true;
        }
        if (keyCode == Keyboard.KEY_BACK) {
            if (buffer.length() > 0) buffer.setLength(buffer.length() - 1);
            return true;
        }
        if (accepts(typedChar) && buffer.length() < MAX_CHARS) {
            buffer.append(typedChar);
        }
        return true;
    }

    /** Digits, one decimal point per end and the single dash that separates the two ends. */
    private boolean accepts(char c) {
        if (c >= '0' && c <= '9') return true;
        if (c == '-') return buffer.indexOf("-") < 0 && buffer.length() > 0;
        if (c == '.') {
            int lastDash = buffer.lastIndexOf("-");
            return buffer.substring(lastDash + 1).indexOf(".") < 0;
        }
        return false;
    }

    @Override
    public void commitTextInput() {
        if (!capturing) return;
        capturing = false;
        String text = buffer.toString();
        buffer.setLength(0);
        if (text.isEmpty()) return;
        int split = text.indexOf('-');
        try {
            if (split < 0) {
                double value = Double.parseDouble(text);
                setting.applyTyped(value, value);
            } else {
                setting.applyTyped(Double.parseDouble(text.substring(0, split)),
                        Double.parseDouble(text.substring(split + 1)));
            }
        } catch (NumberFormatException ignored) {
        }
        TwoCrit.scheduleSave();
    }

    @Override
    public void cancelTextInput() {
        capturing = false;
        buffer.setLength(0);
    }
}
