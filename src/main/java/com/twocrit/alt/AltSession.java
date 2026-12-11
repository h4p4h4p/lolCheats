package com.twocrit.alt;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Switches the running Minecraft session. 1.8.9 keeps the session in a private field with no
 * setter, so the field is replaced by reflection. Both the development name and the release
 * name are tried, which covers a deobfuscated client and the obfuscated game.
 */
public final class AltSession {

    private static final String[] SESSION_FIELDS = {"session", "field_71449_j"};

    private AltSession() {
    }

    public static boolean applyOffline(String name) {
        return apply(name, AltAccount.offlineUuid(name), "0", "legacy");
    }

    public static boolean applyOnline(String name, String uuid, String token) {
        return apply(name, uuid, token, "mojang");
    }

    private static boolean apply(String name, String uuid, String token, String type) {
        Session session = new Session(name, uuid, token, type);
        Minecraft mc = Minecraft.getMinecraft();
        for (String fieldName : SESSION_FIELDS) {
            Field field;
            try {
                field = Minecraft.class.getDeclaredField(fieldName);
            } catch (NoSuchFieldException e) {
                continue;
            }
            try {
                field.setAccessible(true);
                if (Modifier.isFinal(field.getModifiers())) {
                    Field modifiers = Field.class.getDeclaredField("modifiers");
                    modifiers.setAccessible(true);
                    modifiers.setInt(field, field.getModifiers() & ~Modifier.FINAL);
                }
                field.set(mc, session);
                return true;
            } catch (Exception ignored) {
                // Try the other name before giving up.
            }
        }
        return false;
    }
}
