package com.twocrit.alt;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.Minecraft;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;

/**
 * Microsoft device-code login for Minecraft: Microsoft OAuth, Xbox Live, XSTS, Minecraft.
 *
 * <p>The whole chain runs on a background thread and every callback is posted back to the
 * client thread, so the menu never freezes on a network call. The user opens the shown page,
 * types the shown code, and the task finishes on its own.</p>
 */
public final class MsaAuth {

    /**
     * Public client id for the device-code flow, taken from the open-source Minecraft Alt
     * Manager. It is not a secret, and it is the only part to replace if Microsoft stops
     * accepting it. The Minecraft API requires an approved application, so a self-made id
     * needs review before it can log in to the game.
     */
    public static final String CLIENT_ID = "e3c9f9be-7cde-49c9-887a-20cc3f3fa10c";

    private static final String DEVICE_CODE_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String TOKEN_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String XBL_URL = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MC_LOGIN_URL =
            "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String MC_PROFILE_URL =
            "https://api.minecraftservices.com/minecraft/profile";
    private static final String SCOPE = "XboxLive.signin offline_access";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** Results arrive on the client thread. */
    public interface Listener {

        /** The page to open and the code to enter; the login is now waiting. */
        void onCode(String url, String code);

        void onStatus(String status);

        void onSuccess(String name, String uuid, String accessToken, String refreshToken);

        void onError(String message);
    }

    /** Handle for one login attempt, so closing the menu stops its polling. */
    public static final class Task {

        private volatile boolean cancelled;

        public void cancel() {
            cancelled = true;
        }

        public boolean isCancelled() {
            return cancelled;
        }
    }

    private static final class Tokens {

        private final String access;
        private final String refresh;

        private Tokens(String access, String refresh) {
            this.access = access;
            this.refresh = refresh;
        }
    }

    private static final class HttpResult {

        private final int status;
        private final String body;

        private HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private MsaAuth() {
    }

    /** Starts a new sign-in and shows a fresh device code. */
    public static Task login(Listener listener) {
        Task task = new Task();
        start(task, listener, null);
        return task;
    }

    /** Logs a saved Microsoft account back in without asking for the password again. */
    public static Task refresh(String refreshToken, Listener listener) {
        Task task = new Task();
        start(task, listener, refreshToken);
        return task;
    }

    private static void start(final Task task, final Listener listener, final String savedRefresh) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Tokens tokens = savedRefresh == null || savedRefresh.isEmpty()
                            ? newLogin(task, listener) : refreshLogin(task, listener, savedRefresh);
                    if (tokens == null || task.isCancelled()) return;
                    complete(task, listener, tokens);
                } catch (IOException e) {
                    fail(task, listener, "Could not reach Microsoft. Check your connection.");
                } catch (RuntimeException e) {
                    fail(task, listener, "Microsoft login failed. Try again.");
                }
            }
        }, "lolCheats MSA login");
        thread.setDaemon(true);
        thread.start();
    }

    private static Tokens newLogin(Task task, Listener listener) throws IOException {
        HttpResult result = postForm(DEVICE_CODE_URL,
                "client_id=" + encode(CLIENT_ID) + "&scope=" + encode(SCOPE));
        JsonObject code = parse(result.body);
        String deviceCode = string(code, "device_code", null);
        if (result.status != 200 || deviceCode == null) {
            fail(task, listener, "Microsoft did not return a login code. Try again later.");
            return null;
        }
        final String url = string(code, "verification_uri",
                string(code, "verification_url", "https://microsoft.com/link"));
        final String userCode = string(code, "user_code", "");
        post(task, new Runnable() {
            @Override
            public void run() {
                listener.onCode(url, userCode);
            }
        });

        int interval = Math.max(1, integer(code, "interval", 5));
        long deadline = System.currentTimeMillis()
                + Math.max(60, integer(code, "expires_in", 900)) * 1000L;
        while (!task.isCancelled() && System.currentTimeMillis() < deadline) {
            sleep(interval * 1000L);
            if (task.isCancelled()) return null;

            HttpResult token = postForm(TOKEN_URL,
                    "grant_type=" + encode("urn:ietf:params:oauth:grant-type:device_code")
                            + "&client_id=" + encode(CLIENT_ID)
                            + "&device_code=" + encode(deviceCode));
            JsonObject json = parse(token.body);
            if (token.status == 200) {
                return new Tokens(string(json, "access_token", ""),
                        string(json, "refresh_token", ""));
            }
            String error = string(json, "error", "");
            if ("authorization_pending".equals(error)) continue;
            if ("slow_down".equals(error)) {
                interval += 5;
                continue;
            }
            if ("authorization_declined".equals(error) || "access_denied".equals(error)) {
                fail(task, listener, "The Microsoft sign-in was declined.");
            } else if ("expired_token".equals(error)) {
                fail(task, listener, "The Microsoft code expired. Add the account again.");
            } else {
                fail(task, listener, "Microsoft sign-in failed: "
                        + string(json, "error_description", error));
            }
            return null;
        }
        if (!task.isCancelled()) {
            fail(task, listener, "The Microsoft sign-in timed out. Try again.");
        }
        return null;
    }

    private static Tokens refreshLogin(Task task, Listener listener, String refreshToken)
            throws IOException {
        HttpResult result = postForm(TOKEN_URL, "grant_type=refresh_token"
                + "&client_id=" + encode(CLIENT_ID)
                + "&refresh_token=" + encode(refreshToken)
                + "&scope=" + encode(SCOPE));
        JsonObject json = parse(result.body);
        if (result.status != 200 || string(json, "access_token", null) == null) {
            fail(task, listener, "This Microsoft login expired. Add the account again.");
            return null;
        }
        String newRefresh = string(json, "refresh_token", refreshToken);
        return new Tokens(string(json, "access_token", ""), newRefresh);
    }

    /** Exchanges the Microsoft token for a Minecraft token and reads the profile. */
    private static void complete(Task task, Listener listener, Tokens tokens) throws IOException {
        postStatus(task, listener, "Getting Xbox Live token...");
        JsonObject xblBody = new JsonObject();
        JsonObject xblProperties = new JsonObject();
        xblProperties.addProperty("AuthMethod", "RPS");
        xblProperties.addProperty("SiteName", "user.auth.xboxlive.com");
        xblProperties.addProperty("RpsTicket", "d=" + tokens.access);
        xblBody.add("Properties", xblProperties);
        xblBody.addProperty("RelyingParty", "http://auth.xboxlive.com");
        xblBody.addProperty("TokenType", "JWT");

        HttpResult xblResult = postJson(XBL_URL, xblBody.toString(), null);
        JsonObject xbl = parse(xblResult.body);
        String xblToken = string(xbl, "Token", null);
        if (xblResult.status != 200 || xblToken == null) {
            fail(task, listener, "Xbox Live did not accept the Microsoft token.");
            return;
        }
        String userHash = userHash(xbl);
        if (task.isCancelled()) return;

        postStatus(task, listener, "Logging into Xbox Live...");
        JsonObject xstsBody = new JsonObject();
        JsonObject xstsProperties = new JsonObject();
        xstsProperties.addProperty("SandboxId", "RETAIL");
        JsonArray userTokens = new JsonArray();
        userTokens.add(new JsonPrimitive(xblToken));
        xstsProperties.add("UserTokens", userTokens);
        xstsBody.add("Properties", xstsProperties);
        xstsBody.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        xstsBody.addProperty("TokenType", "JWT");

        HttpResult xstsResult = postJson(XSTS_URL, xstsBody.toString(), null);
        JsonObject xsts = parse(xstsResult.body);
        String xstsToken = string(xsts, "Token", null);
        if (xstsResult.status != 200 || xstsToken == null) {
            fail(task, listener, xstsError(string(xsts, "XErr", "")));
            return;
        }
        String xstsHash = userHash(xsts);
        if (xstsHash != null) userHash = xstsHash;
        if (task.isCancelled()) return;

        postStatus(task, listener, "Getting Minecraft token...");
        JsonObject loginBody = new JsonObject();
        loginBody.addProperty("identityToken", "XBL3.0 x=" + userHash + ";" + xstsToken);
        HttpResult loginResult = postJson(MC_LOGIN_URL, loginBody.toString(), null);
        JsonObject login = parse(loginResult.body);
        String minecraftToken = string(login, "access_token", null);
        if (loginResult.status != 200 || minecraftToken == null) {
            fail(task, listener, loginResult.status == 403
                    ? "Microsoft rejected the Minecraft login. This app may not be approved."
                    : "Could not get a Minecraft token for this account.");
            return;
        }
        if (task.isCancelled()) return;

        postStatus(task, listener, "Loading your profile...");
        HttpResult profileResult = get(MC_PROFILE_URL, minecraftToken);
        JsonObject profile = parse(profileResult.body);
        String name = string(profile, "name", null);
        String uuid = string(profile, "id", null);
        if (profileResult.status != 200 || name == null || uuid == null) {
            fail(task, listener, "This account does not own Minecraft Java Edition.");
            return;
        }

        final String finalName = name;
        final String finalUuid = uuid;
        final String finalToken = minecraftToken;
        final String finalRefresh = tokens.refresh;
        post(task, new Runnable() {
            @Override
            public void run() {
                listener.onSuccess(finalName, finalUuid, finalToken, finalRefresh);
            }
        });
    }

    private static String userHash(JsonObject response) {
        if (response == null) return null;
        JsonObject claims = response.has("DisplayClaims")
                ? response.getAsJsonObject("DisplayClaims") : null;
        if (claims == null || !claims.has("xui")) return null;
        JsonArray xui = claims.getAsJsonArray("xui");
        if (xui.size() == 0 || !xui.get(0).isJsonObject()) return null;
        return string(xui.get(0).getAsJsonObject(), "uhs", null);
    }

    private static String xstsError(String code) {
        if ("2148916233".equals(code)) {
            return "This Microsoft account has no Xbox profile. Sign in at xbox.com first.";
        }
        if ("2148916235".equals(code)) {
            return "Xbox Live is not available in this account's country.";
        }
        if ("2148916238".equals(code)) {
            return "This is a child account. An adult must add it to a Microsoft family.";
        }
        if ("2148916227".equals(code)) {
            return "This account is banned from Xbox Live.";
        }
        return "Xbox Live refused the login" + (code.isEmpty() ? "." : " (" + code + ").");
    }

    private static HttpResult postForm(String url, String body) throws IOException {
        return send(url, body, "application/x-www-form-urlencoded", null);
    }

    private static HttpResult postJson(String url, String body, String bearer) throws IOException {
        return send(url, body, "application/json", bearer);
    }

    private static HttpResult get(String url, String bearer) throws IOException {
        return send(url, null, null, bearer);
    }

    private static HttpResult send(String url, String body, String contentType, String bearer)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setRequestMethod(body == null ? "GET" : "POST");
        connection.setRequestProperty("Accept", "application/json");
        if (contentType != null) connection.setRequestProperty("Content-Type", contentType);
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null) {
            byte[] bytes = body.getBytes(UTF8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            OutputStream out = connection.getOutputStream();
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
        }

        int status = connection.getResponseCode();
        InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        String text = in == null ? "" : read(in);
        connection.disconnect();
        return new HttpResult(status, text);
    }

    private static String read(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), UTF8);
        } finally {
            in.close();
        }
    }

    private static JsonObject parse(String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            JsonElement element = new JsonParser().parse(text);
            return element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(JsonObject object, String key, String fallback) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return fallback;
        try {
            return object.get(key).getAsString();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int integer(JsonObject object, String key, int fallback) {
        if (object == null || !object.has(key)) return fallback;
        try {
            return object.get(key).getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return value;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void postStatus(final Task task, final Listener listener, final String status) {
        post(task, new Runnable() {
            @Override
            public void run() {
                listener.onStatus(status);
            }
        });
    }

    private static void fail(final Task task, final Listener listener, final String message) {
        post(task, new Runnable() {
            @Override
            public void run() {
                listener.onError(message);
            }
        });
    }

    /** Runs on the client thread, and only while the login has not been cancelled. */
    private static void post(final Task task, final Runnable runnable) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) return;
        mc.addScheduledTask(new Runnable() {
            @Override
            public void run() {
                if (!task.isCancelled()) runnable.run();
            }
        });
    }
}
