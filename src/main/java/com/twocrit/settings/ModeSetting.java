package com.twocrit.settings;

public class ModeSetting extends Setting {

    /** Nothing picked yet. The widget shows {@link #UNSET_LABEL} and getValue() returns null. */
    public static final int UNSET = -1;
    public static final String UNSET_LABEL = "...";

    private final String[] options;
    private int index;

    public ModeSetting(String name, String[] options, int defaultIndex) {
        this(name, name, options, defaultIndex);
    }

    public ModeSetting(String name, String configKey, String[] options, int defaultIndex) {
        super(name, configKey);
        this.options = options;
        this.index = normalise(defaultIndex, options.length);
    }

    public String[] getOptions() {
        return options;
    }

    public int getIndex() {
        return index;
    }

    public boolean isUnset() {
        return index < 0;
    }

    /** The selected mode, or null when nothing has been picked. */
    public String getValue() {
        return isUnset() ? null : options[index];
    }

    /** What the widget puts on screen, so callers never have to special-case the unset state. */
    public String getDisplayValue() {
        return isUnset() ? UNSET_LABEL : options[index];
    }

    public void setIndex(int index) {
        this.index = normalise(index, options.length);
    }

    private static int normalise(int index, int length) {
        if (index < 0) return UNSET;
        return Math.min(index, length - 1);
    }

    /**
     * The option's name, not its index. A saved index silently becomes a different mode the
     * moment an entry is inserted or removed; a name survives both, and an unknown name is left
     * unset instead of clamping to some unrelated mode.
     */
    @Override
    public String toConfigString() {
        return isUnset() ? Integer.toString(UNSET) : options[index];
    }

    @Override
    public void fromConfigString(String s) {
        if (s == null) return;
        String raw = s.trim();
        for (int i = 0; i < options.length; i++) {
            if (options[i].equals(raw)) {
                index = i;
                return;
            }
        }
        // Configs written before names were stored hold the index; keep those working.
        try {
            setIndex(Integer.parseInt(raw));
        } catch (NumberFormatException ignored) {
        }
    }
}
