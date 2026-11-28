package com.potassium.module;

import com.potassium.gui.Theme;
import com.potassium.settings.TextSetting;
import com.potassium.util.RenderUtil;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;

/**
 * A small floating notepad.
 *
 * <p>The text is typed in the ClickGUI, where the panel becomes a focused text box: click it
 * to start, Enter adds a line, Escape leaves. Everywhere else it is a read-only HUD element,
 * shown in game and in the chat HUD editor, and hidden behind any other screen. Typing is
 * deliberately not wired into chat, because those keys belong to the chat field.</p>
 */
public class Notepad extends Module {

    public static final int MAX_LENGTH = 512;

    private static final float PADDING = 3f;
    private static final float MAX_TEXT_WIDTH = 204f;
    private static final float MIN_PANEL_WIDTH = 70f;
    private static final long CARET_BLINK_MS = 450L;
    private static final String PLACEHOLDER = "Click to type...";

    private static Notepad instance;

    private final TextSetting textSetting = new TextSetting("Text", "");
    private boolean editing;

    public Notepad() {
        super("Notepad", Category.RENDER);
        settings.add(textSetting);
        instance = this;
    }

    public static Notepad instance() {
        return instance;
    }

    public String getText() {
        return textSetting.getValue();
    }

    public boolean isEditing() {
        return editing;
    }

    public void beginEditing() {
        editing = true;
    }

    public void stopEditing() {
        editing = false;
    }

    /** Handles one key while the ClickGUI has the panel focused. */
    public void onKey(char typedChar, int keyCode) {
        if (!editing) return;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            editing = false;
            return;
        }
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            append("\n");
            return;
        }
        if (keyCode == Keyboard.KEY_BACK) {
            String text = getText();
            if (!text.isEmpty()) textSetting.setValue(text.substring(0, text.length() - 1));
            return;
        }
        if (typedChar >= ' ' && typedChar != 127) {
            append(Character.toString(typedChar));
        }
    }

    private void append(String addition) {
        String text = getText();
        if (text.length() >= MAX_LENGTH) return;
        int room = MAX_LENGTH - text.length();
        textSetting.setValue(text + (addition.length() > room
                ? addition.substring(0, room) : addition));
    }

    /** Width of the panel at the text scale currently in use. */
    public float getPanelWidth() {
        float widest = RenderUtil.getGuiTextWidth(getText().isEmpty() ? PLACEHOLDER : "");
        for (String line : visualLines()) {
            widest = Math.max(widest, RenderUtil.getGuiTextWidth(line));
        }
        return Math.max(MIN_PANEL_WIDTH, widest + PADDING * 2f);
    }

    public float getPanelHeight() {
        float lineHeight = RenderUtil.getGuiTextHeight();
        return Math.max(lineHeight, visualLines().length * lineHeight) + PADDING * 2f;
    }

    /** Draws the panel; the same method serves the HUD and the ClickGUI copy. */
    public void render(float x, float y, boolean focused) {
        float width = getPanelWidth();
        float height = getPanelHeight();
        RenderUtil.drawRect(x, y, width, height, 0xE6101216);
        if (focused) {
            RenderUtil.drawRect(x, y, width, 1f, Theme.ACCENT);
            RenderUtil.drawRect(x, y + height - 1f, width, 1f, Theme.ACCENT);
            RenderUtil.drawRect(x, y, 1f, height, Theme.ACCENT);
            RenderUtil.drawRect(x + width - 1f, y, 1f, height, Theme.ACCENT);
        }

        String[] lines = visualLines();
        float lineHeight = RenderUtil.getGuiTextHeight();
        boolean empty = getText().isEmpty();
        for (int i = 0; i < lines.length; i++) {
            RenderUtil.drawGuiString(empty ? PLACEHOLDER : lines[i],
                    x + PADDING, y + PADDING + i * lineHeight,
                    empty ? Theme.TEXT_FAINT : Theme.TEXT);
        }

        if (focused && (System.currentTimeMillis() / CARET_BLINK_MS) % 2L == 0L) {
            String last = empty ? "" : lines[lines.length - 1];
            float caretX = x + PADDING + RenderUtil.getGuiTextWidth(last) + (empty ? 0f : 1f);
            float caretY = y + PADDING + (lines.length - 1) * lineHeight;
            RenderUtil.drawRect(caretX, caretY, 1f, lineHeight, Theme.TEXT);
        }
    }

    /**
     * Stored lines split into the rows actually drawn. A long line soft-wraps at the panel's
     * maximum width, preferring the last space before the cut.
     */
    private String[] visualLines() {
        String text = getText();
        String[] stored = text.isEmpty() ? new String[]{""} : text.split("\n", -1);
        float wrapWidth = MAX_TEXT_WIDTH - PADDING * 2f;
        List<String> out = new ArrayList<>();

        for (String line : stored) {
            String rest = line;
            while (rest.length() > 1 && RenderUtil.getGuiTextWidth(rest) > wrapWidth) {
                int cut = rest.length() - 1;
                while (cut > 1 && RenderUtil.getGuiTextWidth(rest.substring(0, cut)) > wrapWidth) {
                    cut--;
                }
                int space = rest.lastIndexOf(' ', cut);
                if (space > 0) cut = space;
                out.add(rest.substring(0, cut));
                rest = rest.substring(cut);
                if (rest.startsWith(" ")) rest = rest.substring(1);
            }
            out.add(rest);
        }
        return out.toArray(new String[0]);
    }

    @Override
    public String getTag() {
        return getText().isEmpty() ? null : Integer.toString(visualLines().length);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        editing = false;
    }
}
