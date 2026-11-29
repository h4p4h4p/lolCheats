package com.potassium.settings;

public abstract class Setting {

    private final String name;
    private final String configKey;
    private String defaultConfig = "";
    private String group;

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

    /** Call at the end of the subclass constructor so right-click reset has something to restore. */
    protected void captureDefault() {
        defaultConfig = toConfigString();
    }

    public boolean isDefault() {
        return defaultConfig.equals(toConfigString());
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

    public abstract String toConfigString();

    public abstract void fromConfigString(String value);
}
