package com.twocrit.settings;

import com.twocrit.util.BindKeys;

/** A single key a module reads directly, such as Scaffold's tower key. */
public class KeySetting extends Setting {

    /** 0 means unbound, which for these keys means "fall back to the vanilla key". */
    public static final int NONE = 0;

    private int value;

    public KeySetting(String name, int value) {
        super(name);
        this.value = value;
    }

    public int getValue() {
        return value;
    }

    public void setValue(int value) {
        this.value = value;
    }

    public boolean isBound() {
        return BindKeys.isBound(value);
    }

    public String keyName() {
        return BindKeys.name(value);
    }

    @Override
    public String toConfigString() {
        return Integer.toString(value);
    }

    @Override
    public void fromConfigString(String s) {
        try {
            value = Integer.parseInt(s.trim());
        } catch (NumberFormatException ignored) {
            value = NONE;
        }
        if (value != NONE && !BindKeys.isBound(value)) value = NONE;
    }
}
