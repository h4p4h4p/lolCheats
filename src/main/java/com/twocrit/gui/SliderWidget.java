package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import net.minecraft.util.MathHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.math.BigDecimal;
import java.util.Locale;

public class SliderWidget extends Widget implements TextInput {

    private static final int MAX_CHARS = 32;

    private final SliderSetting setting;
    private boolean dragging;

    private boolean capturing;
    private final StringBuilder buffer = new StringBuilder();

    public SliderWidget(SliderSetting setting) {
        this.setting = setting;
    }

    public boolean isDragging() {
        return dragging;
    }

    @Override
    public void draw(float mx, float my) {
        if (ImGuiTheme.active()) {
            drawImGui(mx, my);
            return;
        }
        if (dragging) {
            if (!Mouse.isButtonDown(0)) {
                dragging = false;
                TwoCrit.scheduleSave();
            } else {
                update(mx);
            }
        }

        boolean hovered = contains(mx, my);
        computeTrack();
        String value = display();
        float valueX = x + width - 6 - RenderUtil.getGuiTextWidth(value);

        if (capturing) {
            RenderUtil.drawRect(valueX - 3, y + 1,
                    RenderUtil.getGuiTextWidth(value) + 6, height - 2, Theme.accentField());
        }

        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6, RenderUtil.guiTextY(y, height), hovered ? Theme.TEXT : Theme.TEXT_GRAY);

        // A single slider is the range slider with its low end pinned to the track start: the
        // fill runs from there to the value, and the value's handle caps the filled end.
        drawBar(trackX, trackW, y, height, trackX,
                trackX + trackW * valueFraction(setting.getValue(),
                        setting.getMin(), setting.getMax()),
                false, dragging || hovered);

        RenderUtil.drawGuiString(value, valueX, RenderUtil.guiTextY(y, height), capturing ? MARKER : Theme.ACCENT);
        if (capturing && (System.currentTimeMillis() / 450L) % 2 == 0) {
            RenderUtil.drawRect(valueX + RenderUtil.getGuiTextWidth(value) + 1, RenderUtil.guiTextY(y, height), 1, RenderUtil.getGuiTextHeight(), MARKER);
        }
    }

    /** ImGui's SliderFloat: a sharp blue frame, a filled left part and a grab at the value. */
    private void drawImGui(float mx, float my) {
        if (dragging) {
            if (!Mouse.isButtonDown(0)) {
                dragging = false;
                TwoCrit.scheduleSave();
            } else {
                update(mx);
            }
        }

        boolean hovered = contains(mx, my);
        computeImGuiTrack();
        String value = display();

        RenderUtil.drawGuiString(NameFormat.setting(setting), x + 6,
                RenderUtil.guiTextY(y, height), ImGuiTheme.TEXT);

        RenderUtil.drawRect(trackX, y + 1f, trackW, height - 2f,
                ImGuiTheme.frameBg(hovered, dragging));
        float fill = trackW * valueFraction(setting.getValue(), setting.getMin(),
                setting.getMax());
        float grabWidth = 6f;
        float grab = Math.max(trackX + 1f, Math.min(trackX + fill - grabWidth / 2f,
                trackX + trackW - grabWidth - 1f));
        RenderUtil.drawRect(grab, y + 1f, grabWidth, height - 2f,
                dragging ? ImGuiTheme.SLIDER_GRAB_ACTIVE : ImGuiTheme.SLIDER_GRAB);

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
        return formatValue();
    }

    private String formatValue() {
        double value = setting.getValue();
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";

        if (value >= setting.getMin() && value <= setting.getMax() && isStepAligned(value)) {
            int decimals = setting.getStep() >= 1 ? 0 : (setting.getStep() >= 0.1 ? 1 : 2);
            return String.format(Locale.ROOT, "%." + decimals + "f", value);
        }

        // Manual values may be far outside the slider range or intentionally not aligned
        // to the slider step. Show the exact value rather than rounding it away.
        if (Math.abs(value) >= 1.0E9D || (value != 0.0D && Math.abs(value) < 1.0E-4D)) {
            return Double.toString(value);
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private boolean isStepAligned(double value) {
        if (setting.getStep() <= 0.0D) return false;
        double steps = value / setting.getStep();
        return Math.abs(steps - Math.rint(steps)) < 1.0E-9D;
    }

    private void computeTrack() {
        float valueWidth = Math.max(RenderUtil.getGuiTextWidth(formatMaxValue()),
                RenderUtil.getGuiTextWidth(display()));
        layoutTrack(NameFormat.setting(setting), valueWidth, 4);
    }

    private String formatMaxValue() {
        int decimals = setting.getStep() >= 1 ? 0 : (setting.getStep() >= 0.1 ? 1 : 2);
        return String.format(Locale.ROOT, "%." + decimals + "f", setting.getMax());
    }

    @Override
    public float getPreferredWidth() {
        float valueWidth = Math.max(RenderUtil.getGuiTextWidth(formatMaxValue()), RenderUtil.getGuiTextWidth(display()));
        return Math.max(110, RenderUtil.getGuiTextWidth(NameFormat.setting(setting)) + 10 + 48 + valueWidth + 10);
    }

    private boolean onTrack(float mx, float my) {
        float ty = y + height / 2f - 2f;
        return mx >= trackX - 4 && mx <= trackX + trackW + 4 && my >= ty - 4 && my <= ty + 8;
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (ImGuiTheme.active()) {
            computeImGuiTrack();
            boolean inside = mx >= trackX && mx <= trackX + trackW
                    && my >= y && my <= y + height;
            if (!inside) return false;
            String value = display();
            float valueWidth = RenderUtil.getGuiTextWidth(value);
            float valueX = trackX + (trackW - valueWidth) / 2f;
            boolean onValue = mx >= valueX - 2f && mx <= valueX + valueWidth + 2f;
            if (button == 1 || (button == 0 && onValue)) {
                capturing = true;
                dragging = false;
                buffer.setLength(0);
                return true;
            }
            if (button != 0) return false;
            if (capturing) return true;
            dragging = true;
            update(mx);
            return true;
        }
        if (button != 0) return false;
        if (hitsTextField(mx, my)) {
            capturing = true;
            dragging = false;
            buffer.setLength(0);
            return true;
        }
        computeTrack();
        if (!onTrack(mx, my)) return false;
        dragging = true;
        update(mx);
        return true;
    }

    private void update(float mx) {
        double frac = MathHelper.clamp_double((mx - trackX) / Math.max(trackW, 1f), 0, 1);
        double range = setting.getMax() - setting.getMin();
        double raw = setting.getMin() + frac * range;
        double snapped = Math.round(raw / setting.getStep()) * setting.getStep();
        setting.setValue(snapped);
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
        String shown = formatValue();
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

    /** Accepts ordinary decimals and scientific notation; the value itself is not clamped. */
    private boolean accepts(char c) {
        if (c >= '0' && c <= '9') return true;
        if ((c == '-' || c == '+') && buffer.length() == 0) return true;
        if (c == '.' && buffer.indexOf(".") < 0 && buffer.indexOf("e") < 0 && buffer.indexOf("E") < 0) return true;
        if ((c == 'e' || c == 'E') && buffer.length() > 0
                && buffer.indexOf("e") < 0 && buffer.indexOf("E") < 0) return true;
        if ((c == '-' || c == '+') && buffer.length() > 0) {
            char last = buffer.charAt(buffer.length() - 1);
            return last == 'e' || last == 'E';
        }
        return false;
    }

    @Override
    public void commitTextInput() {
        if (!capturing) return;
        capturing = false;
        if (buffer.length() > 0) {
            try {
                double parsed = Double.parseDouble(buffer.toString());
                setting.setValueExact(parsed);
            } catch (NumberFormatException ignored) {
            }
        }
        buffer.setLength(0);
        TwoCrit.scheduleSave();
    }

    @Override
    public void cancelTextInput() {
        capturing = false;
        buffer.setLength(0);
    }
}
