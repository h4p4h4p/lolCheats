package com.twocrit.util;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.Locale;

/**
 * Names, states and command tokens for keyboard keys and the mouse buttons a bind can use.
 *
 * <p>Minecraft stores mouse buttons as negative key codes: {@code -100 + button}. Button 0 is
 * the left button, 1 the right, 2 the wheel, and 3 and 4 are the two side buttons. Binds offer
 * only MB3, MB4 and MB5, so a mouse bind never duplicates the attack or use click.</p>
 */
public final class BindKeys {

    public static final int MB1 = -100;
    public static final int MB2 = -99;
    public static final int MB3 = -98;
    public static final int MB4 = -97;
    public static final int MB5 = -96;

    private BindKeys() {
    }

    public static boolean isMouse(int key) {
        return key >= MB1 && key <= MB5;
    }

    public static boolean isKeyboard(int key) {
        return key > 0 && key < 256;
    }

    /** The mouse buttons a bind may use: MB3, MB4 and MB5. */
    public static boolean isMouseBind(int key) {
        return key >= MB3 && key <= MB5;
    }

    public static boolean isBound(int key) {
        return isKeyboard(key) || isMouseBind(key);
    }

    public static boolean isDown(int key) {
        if (isMouse(key)) {
            int button = key + 100;
            return Mouse.isCreated() && button >= 0 && button < 8 && Mouse.isButtonDown(button);
        }
        return isKeyboard(key) && Keyboard.isCreated() && Keyboard.isKeyDown(key);
    }

    /** The name shown in the bind row, the Hotkeys list and the bind commands. */
    public static String name(int key) {
        if (isMouse(key)) return "MB" + (key + 101);
        if (!isKeyboard(key)) return "None";
        String name = Keyboard.getKeyName(key);
        return name == null || name.isEmpty() ? "Key " + key : name;
    }

    /** Reads MB3, MB4, MB5 (or Mouse3/4/5) and every keyboard name; -1 when invalid. */
    public static int parse(String token) {
        if (token == null) return -1;
        String text = token.trim().toUpperCase(Locale.ROOT);
        if (text.equals("MB3") || text.equals("MOUSE3") || text.equals("M3")) return MB3;
        if (text.equals("MB4") || text.equals("MOUSE4") || text.equals("M4")) return MB4;
        if (text.equals("MB5") || text.equals("MOUSE5") || text.equals("M5")) return MB5;
        int key = Keyboard.getKeyIndex(text);
        return key == Keyboard.KEY_NONE ? -1 : key;
    }
}
