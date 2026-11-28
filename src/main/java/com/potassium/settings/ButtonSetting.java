package com.potassium.settings;

/**
 * A settings row that runs an action instead of holding a value.
 *
 * <p>It is a {@link Setting} so it sorts into the module's settings list like every other row:
 * the ClickGUI builds a {@code ButtonWidget} for it, and the config writer simply stores an
 * empty value. Clicking the row performs the action once; there is nothing to persist.</p>
 */
public class ButtonSetting extends Setting {

    private final Runnable action;

    public ButtonSetting(String name, Runnable action) {
        super(name);
        this.action = action;
        captureDefault();
    }

    /** Runs the row's action. */
    public void run() {
        if (action != null) action.run();
    }

    @Override
    public String toConfigString() {
        return "";
    }

    @Override
    public void fromConfigString(String value) {
        // An action has no state, so a saved empty value changes nothing.
    }
}
