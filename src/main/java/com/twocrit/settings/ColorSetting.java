package com.twocrit.settings;

public class ColorSetting extends Setting {

    private int value;

    public ColorSetting(String name, int value) {
        super(name);
        this.value = value;
    }

    public int getValue() {
        return value;
    }

    public void setValue(int value) {
        this.value = value;
    }

    /** AARRGGBB. Older six-digit RGB values still load, with an opaque alpha. */
    @Override
    public String toConfigString() {
        return String.format("%08X", value);
    }

    @Override
    public void fromConfigString(String s) {
        if (s == null) return;
        String hex = s.trim();
        if (hex.isEmpty()) return;
        try {
            long parsed = Long.parseLong(hex, 16);
            if (hex.length() <= 6) {
                value = 0xFF000000 | (int) (parsed & 0xFFFFFFL);
            } else {
                value = (int) parsed;
            }
        } catch (NumberFormatException ignored) {
        }
    }
}
