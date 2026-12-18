package com.twocrit.alt;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Saved accounts, one plain JSON file beside the client config, shared by every profile.
 *
 * <p>The file holds the Microsoft refresh token, which is a password-like value. It is only
 * written to the local config folder and is never sent anywhere except Microsoft's token
 * endpoint. Offline accounts need no secret.</p>
 */
public final class AltStore {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final List<AltAccount> ACCOUNTS = new ArrayList<>();

    private AltStore() {
    }

    private static File file() {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/lolcheats-alts.json");
    }

    private static File legacyFile() {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/twocrit-alts.json");
    }

    public static void load() {
        ACCOUNTS.clear();
        File file = file();
        if (!file.exists()) {
            File legacy = legacyFile();
            if (legacy.exists()) file = legacy;
        }
        if (!file.exists()) return;
        try {
            String text = new String(Files.readAllBytes(file.toPath()), UTF8);
            JsonElement rootElement = new JsonParser().parse(text);
            if (!rootElement.isJsonObject()) return;
            JsonElement accounts = rootElement.getAsJsonObject().get("accounts");
            if (accounts == null || !accounts.isJsonArray()) return;
            for (JsonElement entry : accounts.getAsJsonArray()) {
                if (!entry.isJsonObject()) continue;
                JsonObject object = entry.getAsJsonObject();
                String name = string(object, "name", "");
                if (!isValidName(name)) continue;
                if (AltAccount.TYPE_MSA.equals(string(object, "type", ""))) {
                    ACCOUNTS.add(AltAccount.microsoft(name, string(object, "uuid", ""),
                            string(object, "refreshToken", "")));
                } else {
                    ACCOUNTS.add(AltAccount.offline(name));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // A damaged file leaves the list empty; it is replaced on the next save.
        }
    }

    public static void save() {
        JsonArray array = new JsonArray();
        for (AltAccount account : ACCOUNTS) {
            JsonObject object = new JsonObject();
            object.addProperty("type", account.getType());
            object.addProperty("name", account.getName());
            object.addProperty("uuid", account.getUuid());
            if (account.getRefreshToken() != null) {
                object.addProperty("refreshToken", account.getRefreshToken());
            }
            array.add(object);
        }
        JsonObject root = new JsonObject();
        root.add("accounts", array);
        File file = file();
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            Files.write(file.toPath(), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(root).getBytes(UTF8));
        } catch (IOException ignored) {
        }
    }

    public static List<AltAccount> getAccounts() {
        return ACCOUNTS;
    }

    public static void add(AltAccount account) {
        ACCOUNTS.add(account);
        save();
    }

    public static void remove(AltAccount account) {
        if (ACCOUNTS.remove(account)) save();
    }

    /** Offline names are unique per server, so the same name is never added twice. */
    public static boolean hasOfflineName(String name) {
        for (AltAccount account : ACCOUNTS) {
            if (!account.isMicrosoft()
                    && account.getName().equalsIgnoreCase(name.trim())) return true;
        }
        return false;
    }

    public static boolean isValidName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || trimmed.length() > 16) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_';
            if (!allowed) return false;
        }
        return true;
    }

    private static String string(JsonObject object, String key, String fallback) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return fallback;
        try {
            return object.get(key).getAsString();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** True when the saved name is the name of the session in use now. */
    public static boolean isCurrent(AltAccount account) {
        return account != null && Minecraft.getMinecraft().getSession().getUsername()
                .equalsIgnoreCase(account.getName());
    }
}
