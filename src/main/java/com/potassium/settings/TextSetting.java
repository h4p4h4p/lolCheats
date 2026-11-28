package com.potassium.settings;

/**
 * A string that may contain newlines. The config file is line based, so a literal newline
 * would split one value into two keys; backslashes and newlines are escaped on write and
 * read back on load. It has no ClickGUI widget: the Notepad panel itself is the editor.
 */
public class TextSetting extends Setting {

    private String value;

    public TextSetting(String name, String value) {
        super(name);
        this.value = value == null ? "" : value;
        captureDefault();
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value == null ? "" : value;
    }

    @Override
    public String toConfigString() {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') out.append("\\\\");
            else if (c == '\n') out.append("\\n");
            else if (c != '\r') out.append(c);
        }
        return out.toString();
    }

    @Override
    public void fromConfigString(String text) {
        String source = text == null ? "" : text;
        StringBuilder out = new StringBuilder(source.length());
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '\\' && i + 1 < source.length()) {
                char next = source.charAt(i + 1);
                if (next == 'n') {
                    out.append('\n');
                    i++;
                    continue;
                }
                if (next == '\\') {
                    out.append('\\');
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        value = out.toString();
    }
}
