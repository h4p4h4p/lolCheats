package com.twocrit.settings;

public class StringSetting extends Setting {

    private String value;
    private String placeholder;
    private boolean preserveWhitespace;

    public StringSetting(String name, String value) {
        super(name);
        this.value = value;
    }

    /** Keeps an existing config key when the row is renamed. */
    public StringSetting(String name, String configKey, String value) {
        super(name, configKey);
        this.value = value;
    }

    /** Faint hint drawn in the text field while the value is empty; never saved. */
    public StringSetting withPlaceholder(String placeholder) {
        this.placeholder = placeholder;
        return this;
    }

    public String getPlaceholder() {
        return placeholder;
    }

    /**
     * Keep leading, trailing and internal spaces when the config is written and read again.
     * The config loader trims every value, so a plain separator such as {@code " - "} would
     * otherwise load as {@code "-"}. Spaces are stored as {@code \\s}, which is not trimmed.
     */
    public StringSetting withPreservedWhitespace() {
        this.preserveWhitespace = true;
        return this;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    @Override
    public String toConfigString() {
        if (value == null) return "";
        if (!preserveWhitespace) return value;
        return encodeWhitespace(value);
    }

    @Override
    public void fromConfigString(String s) {
        value = preserveWhitespace ? decodeWhitespace(s) : s;
    }

    private static String encodeWhitespace(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') out.append("\\\\");
            else if (c == ' ') out.append("\\s");
            else out.append(c);
        }
        return out.toString();
    }

    private static String decodeWhitespace(String text) {
        if (text == null) return null;
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                if (next == 's') {
                    out.append(' ');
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
        return out.toString();
    }
}