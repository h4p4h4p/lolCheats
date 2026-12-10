package com.twocrit.settings;

public abstract class Setting {

    private final String name;
    private final String configKey;
    private String group;
    private boolean layoutAffecting;

    protected Setting(String name) {
        this(name, name);
    }

    /**
     * @param configKey the key used in the config file. Mode trees reuse display names such as
     *                  "FallDistance", so the key carries the mode prefix instead.
     */
    protected Setting(String name, String configKey) {
        this.name = name;
        this.configKey = configKey;
    }

    public String getName() {
        return name;
    }

    public String getConfigKey() {
        return configKey;
    }

    /**
     * Title of the dropdown this setting belongs under, or null for a top-level row. Settings
     * sharing a title and declared next to each other are collected into one dropdown.
     */
    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    /** True when changing this setting can change GUI text widths and must reflow panels. */
    public boolean isLayoutAffecting() {
        return layoutAffecting;
    }

    public void setLayoutAffecting(boolean layoutAffecting) {
        this.layoutAffecting = layoutAffecting;
    }

    public abstract String toConfigString();

    public abstract void fromConfigString(String value);
}
