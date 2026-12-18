package com.twocrit.gui;

import com.twocrit.alt.AltAccount;
import com.twocrit.alt.AltSession;
import com.twocrit.alt.AltStore;
import com.twocrit.alt.MsaAuth;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.List;

/**
 * Account list with offline and Microsoft accounts, opened from the main menu.
 *
 * <p>An offline account is a name and the same offline id a server gives it. A Microsoft
 * account signs in with the device-code flow: the menu shows a page and a short code, and the
 * login finishes in the background. The list is saved to {@code config/lolcheats-alts.json}.</p>
 */
public class AltManagerScreen extends GuiScreen {

    private static final int ROW_HEIGHT = 20;
    private static final int MAX_NAME = 16;
    private static final long DOUBLE_CLICK_MS = 260L;
    private static final int SUCCESS = 0xFF55FF55;

    private final GuiScreen parent;

    private final StringBuilder nameBuffer = new StringBuilder();
    private int nameCursor;
    private boolean nameFocused;

    private int selected = -1;
    private float scroll;
    private long lastClickAt;
    private int lastClickIndex = -1;

    private String message = "";
    private int messageColor = Theme.TEXT_GRAY;

    private boolean busy;
    private String status = "";
    private String msaUrl;
    private String msaCode;
    private MsaAuth.Task msaTask;

    public AltManagerScreen(GuiScreen parent) {
        this.parent = parent;
    }

    // ---------------------------------------------------------------- layout

    private float panelWidth() {
        return Math.min(340f, width - 20f);
    }

    private float panelHeight() {
        return Math.min(252f, height - 20f);
    }

    private float panelX() {
        return (width - panelWidth()) / 2f;
    }

    private float panelY() {
        return (height - panelHeight()) / 2f;
    }

    private float listX() {
        return panelX() + 10f;
    }

    private float listWidth() {
        return panelWidth() - 20f;
    }

    private float listTop() {
        return panelY() + 34f;
    }

    private float listBottom() {
        return panelY() + panelHeight() - 106f;
    }

    private float listHeight() {
        return Math.max(0f, listBottom() - listTop());
    }

    private float messageY() {
        return panelY() + panelHeight() - 104f;
    }

    private float codeY() {
        return messageY() + lineHeight();
    }

    private float fieldY() {
        return panelY() + panelHeight() - 74f;
    }

    private float fieldX() {
        return panelX() + 10f;
    }

    private float addWidth() {
        return 92f;
    }

    private float addX() {
        return panelX() + panelWidth() - 10f - addWidth();
    }

    private float fieldWidth() {
        return Math.max(40f, addX() - 6f - fieldX());
    }

    private float buttonY() {
        return panelY() + panelHeight() - 44f;
    }

    private float buttonWidth(int count) {
        return (panelWidth() - 20f - 6f * (count - 1)) / count;
    }

    private float buttonX(int index, int count) {
        return panelX() + 10f + index * (buttonWidth(count) + 6f);
    }

    private float closeX() {
        return panelX() + panelWidth() - 20f;
    }

    private float closeY() {
        return panelY() + 5f;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawGradientRect(0, 0, width, height, 0xD00A0C10, 0xF0040507);

        float px = panelX();
        float py = panelY();
        float pw = panelWidth();
        float ph = panelHeight();
        RenderUtil.drawRoundedRect(px, py, pw, ph, 4f, Theme.PANEL_BG);
        RenderUtil.drawRoundedRect(px, py, pw, 26f, 4f, Theme.HEADER_BG,
                true, true, false, false);
        RenderUtil.drawRect(px, py, pw, 1f, Theme.PANEL_BORDER);
        RenderUtil.drawRect(px, py + ph - 1f, pw, 1f, Theme.PANEL_BORDER);
        RenderUtil.drawRect(px, py, 1f, ph, Theme.PANEL_BORDER);
        RenderUtil.drawRect(px + pw - 1f, py, 1f, ph, Theme.PANEL_BORDER);

        draw("Alt Manager", px + 10f, py + (26f - lineHeight()) / 2f, Theme.TEXT);
        boolean closeHovered = in(mouseX, mouseY, closeX(), closeY(), 16f, 16f);
        draw("x", closeX() + 4f, py + (26f - lineHeight()) / 2f,
                closeHovered ? Theme.DANGER : Theme.TEXT_FAINT);

        drawAccounts(mouseX, mouseY);
        drawFooter(mouseX, mouseY);
    }

    private void drawAccounts(int mx, int my) {
        float x = listX();
        float top = listTop();
        float w = listWidth();
        float h = listHeight();
        if (h <= 0f) return;

        RenderUtil.drawRect(x, top, w, h, Theme.BODY_BG);
        List<AltAccount> accounts = AltStore.getAccounts();
        if (accounts.isEmpty()) {
            String hint = "No accounts yet";
            draw(hint, x + (w - width(hint)) / 2f, top + (h - lineHeight()) / 2f,
                    Theme.TEXT_FAINT);
            return;
        }

        scroll = clampScroll(scroll);
        RenderUtil.enableScissor(x, top, w, h);
        try {
            for (int i = 0; i < accounts.size(); i++) {
                float rowY = top - scroll + i * ROW_HEIGHT;
                if (rowY + ROW_HEIGHT < top || rowY > top + h) continue;
                AltAccount account = accounts.get(i);
                boolean selectedRow = i == selected;
                boolean hovered = in(mx, my, x, rowY, w, ROW_HEIGHT);
                if (selectedRow) {
                    RenderUtil.drawRect(x, rowY, w, ROW_HEIGHT - 1f, Theme.MODULE_HOVER);
                    RenderUtil.drawRect(x, rowY, 2f, ROW_HEIGHT - 1f, Theme.ACCENT);
                } else if (hovered) {
                    RenderUtil.drawRect(x, rowY, w, ROW_HEIGHT - 1f, Theme.HOVER);
                }

                boolean current = AltStore.isCurrent(account);
                String tag = (current ? "* " : "") + account.getTypeLabel();
                float tagWidth = width(tag);
                float nameMax = Math.max(0f, w - 12f - tagWidth - 8f);
                float textY = rowY + (ROW_HEIGHT - lineHeight()) / 2f;
                draw(fit(account.getName(), nameMax), x + 8f, textY,
                        current ? Theme.ACCENT : (selectedRow ? Theme.TEXT : Theme.TEXT_DIM));
                draw(tag, x + w - 8f - tagWidth, textY,
                        current ? Theme.ACCENT : Theme.TEXT_FAINT);

                if (i < accounts.size() - 1) {
                    RenderUtil.drawRect(x + 6f, rowY + ROW_HEIGHT - 1f, w - 12f, 1f,
                            Theme.SEPARATOR);
                }
            }
        } finally {
            RenderUtil.disableScissor();
        }

        if (maxScroll() > 0f) {
            float trackX = panelX() + panelWidth() - 7f;
            float thumbHeight = Math.max(14f,
                    h * h / Math.max(1f, accounts.size() * ROW_HEIGHT));
            float t = scroll / maxScroll();
            RenderUtil.drawRect(trackX, top + t * (h - thumbHeight), 2f, thumbHeight,
                    Theme.accentScroll());
        }
    }

    private void drawFooter(int mx, int my) {
        float px = panelX();
        if (msaCode != null) {
            drawClipped("Open " + msaUrl, px + 10f, messageY(), panelWidth() - 20f,
                    Theme.TEXT_DIM);
            drawClipped("Code: " + msaCode + "  (click to copy)", px + 10f, codeY(),
                    panelWidth() - 20f, Theme.ACCENT);
        } else {
            String text = busy ? status : message;
            if (text != null && !text.isEmpty()) {
                drawClipped(text, px + 10f, messageY(), panelWidth() - 20f,
                        busy ? Theme.TEXT_DIM : messageColor);
            }
        }

        // Offline name field.
        boolean fieldFocused = nameFocused;
        RenderUtil.drawRect(fieldX(), fieldY(), fieldWidth(), 18f,
                fieldFocused ? Theme.SEARCH_BG_FOCUS : Theme.SEARCH_BG);
        int fieldBorder = fieldFocused ? Theme.ACCENT : Theme.PANEL_BORDER;
        RenderUtil.drawRect(fieldX(), fieldY(), fieldWidth(), 1f, fieldBorder);
        RenderUtil.drawRect(fieldX(), fieldY() + 17f, fieldWidth(), 1f, fieldBorder);
        RenderUtil.drawRect(fieldX(), fieldY(), 1f, 18f, fieldBorder);
        RenderUtil.drawRect(fieldX() + fieldWidth() - 1f, fieldY(), 1f, 18f, fieldBorder);

        boolean empty = nameBuffer.length() == 0;
        String shown = empty && !fieldFocused ? "Username" : nameBuffer.toString();
        int color = empty && !fieldFocused ? Theme.TEXT_FAINT : Theme.TEXT;
        RenderUtil.enableScissor(fieldX() + 4f, fieldY() + 1f, fieldWidth() - 8f, 16f);
        try {
            draw(shown, fieldX() + 5f, fieldY() + (18f - lineHeight()) / 2f, color);
            if (fieldFocused && (System.currentTimeMillis() / 450L) % 2L == 0L) {
                float cursorX = fieldX() + 5f + width(nameBuffer.substring(0,
                        Math.min(nameCursor, nameBuffer.length())));
                RenderUtil.drawRect(cursorX, fieldY() + 4f, 1f, lineHeight(), Theme.TEXT);
            }
        } finally {
            RenderUtil.disableScissor();
        }

        boolean addHovered = in(mx, my, addX(), fieldY(), addWidth(), 18f);
        drawButton(addX(), fieldY(), addWidth(), 18f, "Add Offline",
                addHovered && !busy, !busy);

        float by = buttonY();
        float bh = 20f;
        if (busy) {
            float bw = buttonWidth(2);
            drawButton(buttonX(0, 2), by, bw, bh, "Open Link",
                    in(mx, my, buttonX(0, 2), by, bw, bh) && msaUrl != null, msaUrl != null);
            drawButton(buttonX(1, 2), by, bw, bh, "Cancel",
                    in(mx, my, buttonX(1, 2), by, bw, bh), true);
            return;
        }

        float bw = buttonWidth(3);
        drawButton(buttonX(0, 3), by, bw, bh, "Login",
                in(mx, my, buttonX(0, 3), by, bw, bh) && selected >= 0, selected >= 0);
        drawButton(buttonX(1, 3), by, bw, bh, "Add Microsoft",
                in(mx, my, buttonX(1, 3), by, bw, bh), true);
        drawButton(buttonX(2, 3), by, bw, bh, "Delete",
                in(mx, my, buttonX(2, 3), by, bw, bh) && selected >= 0, selected >= 0);
    }

    private void drawButton(float x, float y, float w, float h, String label,
                            boolean hovered, boolean enabled) {
        int background = !enabled ? 0x22000000
                : (hovered ? Theme.accentField() : Theme.FIELD_BG);
        int border = !enabled ? Theme.PANEL_BORDER : (hovered ? Theme.ACCENT : Theme.PANEL_BORDER);
        RenderUtil.drawRoundedRect(x, y, w, h, 3f, background);
        RenderUtil.drawRect(x + 3f, y, w - 6f, 1f, border);
        RenderUtil.drawRect(x + 3f, y + h - 1f, w - 6f, 1f, border);
        RenderUtil.drawRect(x, y + 3f, 1f, h - 6f, border);
        RenderUtil.drawRect(x + w - 1f, y + 3f, 1f, h - 6f, border);
        int color = !enabled ? Theme.TEXT_FAINT : (hovered ? Theme.TEXT : Theme.TEXT_DIM);
        draw(label, x + (w - width(label)) / 2f, y + (h - lineHeight()) / 2f, color);
    }

    private void drawClipped(String text, float x, float y, float maxWidth, int color) {
        RenderUtil.enableScissor(x, y, maxWidth, lineHeight() + 1f);
        try {
            draw(fit(text, maxWidth), x, y, color);
        } finally {
            RenderUtil.disableScissor();
        }
    }

    // ---------------------------------------------------------------- clicks

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton != 0) {
            super.mouseClicked(mouseX, mouseY, mouseButton);
            return;
        }

        if (in(mouseX, mouseY, closeX(), closeY(), 16f, 16f)) {
            close();
            return;
        }

        if (msaCode != null && in(mouseX, mouseY, panelX() + 10f, codeY(),
                panelWidth() - 20f, lineHeight())) {
            setClipboardString(msaCode);
            setMessage("Code copied.", Theme.TEXT_GRAY);
            return;
        }

        if (in(mouseX, mouseY, fieldX(), fieldY(), fieldWidth(), 18f)) {
            nameFocused = true;
            nameCursor = nameBuffer.length();
            return;
        }
        nameFocused = false;

        int row = rowAt(mouseX, mouseY);
        if (row >= 0) {
            selected = row;
            long now = System.currentTimeMillis();
            if (row == lastClickIndex && now - lastClickAt <= DOUBLE_CLICK_MS) {
                lastClickIndex = -1;
                loginSelected();
            } else {
                lastClickIndex = row;
            }
            lastClickAt = now;
            return;
        }

        if (in(mouseX, mouseY, addX(), fieldY(), addWidth(), 18f)) {
            if (!busy) addOffline();
            return;
        }

        float by = buttonY();
        float bh = 20f;
        if (busy) {
            float bw = buttonWidth(2);
            if (in(mouseX, mouseY, buttonX(0, 2), by, bw, bh)) {
                openLink();
                return;
            }
            if (in(mouseX, mouseY, buttonX(1, 2), by, bw, bh)) {
                cancelMsa();
                return;
            }
            return;
        }

        float bw = buttonWidth(3);
        if (in(mouseX, mouseY, buttonX(0, 3), by, bw, bh)) {
            loginSelected();
        } else if (in(mouseX, mouseY, buttonX(1, 3), by, bw, bh)) {
            addMicrosoft();
        } else if (in(mouseX, mouseY, buttonX(2, 3), by, bw, bh)) {
            deleteSelected();
        }
    }

    private int rowAt(float mx, float my) {
        if (mx < listX() || mx > listX() + listWidth()
                || my < listTop() || my > listBottom()) return -1;
        int index = (int) ((my - listTop() + scroll) / ROW_HEIGHT);
        return index >= 0 && index < AltStore.getAccounts().size() ? index : -1;
    }

    // ---------------------------------------------------------------- actions

    private void addOffline() {
        String name = nameBuffer.toString().trim();
        if (!AltStore.isValidName(name)) {
            setMessage("Use 1 to 16 letters, digits or underscores.", Theme.DANGER);
            return;
        }
        if (AltStore.hasOfflineName(name)) {
            setMessage("That offline name is already in the list.", Theme.DANGER);
            return;
        }
        AltAccount account = AltAccount.offline(name);
        AltStore.add(account);
        selected = AltStore.getAccounts().indexOf(account);
        nameBuffer.setLength(0);
        nameCursor = 0;
        nameFocused = false;
        setMessage("Added " + name + ". Press Login to use it.", Theme.TEXT_GRAY);
    }

    private void loginSelected() {
        AltAccount account = selectedAccount();
        if (account == null) {
            setMessage("Select an account first.", Theme.DANGER);
            return;
        }
        if (busy) return;

        if (!account.isMicrosoft()) {
            if (AltSession.applyOffline(account.getName())) {
                setMessage("Logged in as " + account.getName() + ".", SUCCESS);
            } else {
                setMessage("Could not change the session.", Theme.DANGER);
            }
            return;
        }

        if (account.getRefreshToken() == null || account.getRefreshToken().isEmpty()) {
            setMessage("This account has no Microsoft token. Add it again.", Theme.DANGER);
            return;
        }
        busy = true;
        status = "Logging in to Microsoft...";
        message = "";
        msaUrl = null;
        msaCode = null;
        msaTask = MsaAuth.refresh(account.getRefreshToken(), msaListener(account, false));
    }

    private void addMicrosoft() {
        if (busy) return;
        busy = true;
        status = "Contacting Microsoft...";
        message = "";
        msaUrl = null;
        msaCode = null;
        msaTask = MsaAuth.login(msaListener(AltAccount.microsoft("", "", ""), true));
    }

    private void deleteSelected() {
        AltAccount account = selectedAccount();
        if (account == null) {
            setMessage("Select an account first.", Theme.DANGER);
            return;
        }
        AltStore.remove(account);
        List<AltAccount> accounts = AltStore.getAccounts();
        selected = accounts.isEmpty() ? -1 : Math.min(selected, accounts.size() - 1);
        setMessage("Removed " + account.getName() + ".", Theme.TEXT_GRAY);
    }

    private void cancelMsa() {
        if (msaTask != null) msaTask.cancel();
        msaTask = null;
        busy = false;
        status = "";
        msaUrl = null;
        msaCode = null;
        setMessage("Microsoft login cancelled.", Theme.TEXT_GRAY);
    }

    private void finishMsa() {
        msaTask = null;
        busy = false;
        status = "";
        msaUrl = null;
        msaCode = null;
    }

    private MsaAuth.Listener msaListener(final AltAccount account, final boolean addToList) {
        return new MsaAuth.Listener() {
            @Override
            public void onCode(String url, String code) {
                if (mc.currentScreen != AltManagerScreen.this) return;
                msaUrl = url;
                msaCode = code;
                status = "Waiting for the Microsoft sign-in...";
            }

            @Override
            public void onStatus(String text) {
                if (mc.currentScreen != AltManagerScreen.this) return;
                status = text;
            }

            @Override
            public void onSuccess(String name, String uuid, String accessToken,
                                  String refreshToken) {
                if (mc.currentScreen != AltManagerScreen.this) return;
                finishMsa();
                account.setIdentity(name, uuid);
                account.setRefreshToken(refreshToken);
                if (addToList && !AltStore.getAccounts().contains(account)) {
                    AltStore.add(account);
                } else {
                    AltStore.save();
                }
                selected = AltStore.getAccounts().indexOf(account);
                if (AltSession.applyOnline(name, uuid, accessToken)) {
                    setMessage("Logged in as " + name + ".", SUCCESS);
                } else {
                    setMessage("Could not change the session.", Theme.DANGER);
                }
            }

            @Override
            public void onError(String text) {
                if (mc.currentScreen != AltManagerScreen.this) return;
                finishMsa();
                setMessage(text, Theme.DANGER);
            }
        };
    }

    private void openLink() {
        if (msaUrl == null) return;
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(new URI(msaUrl));
                return;
            }
        } catch (Exception ignored) {
        }
        setMessage("Open " + msaUrl + " in your browser.", Theme.TEXT_GRAY);
    }

    private AltAccount selectedAccount() {
        List<AltAccount> accounts = AltStore.getAccounts();
        return selected >= 0 && selected < accounts.size() ? accounts.get(selected) : null;
    }

    // ---------------------------------------------------------------- input

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }
        if (nameFocused) {
            if (keyCode == Keyboard.KEY_TAB) {
                nameFocused = false;
                return;
            }
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                addOffline();
                return;
            }
            handleNameKey(typedChar, keyCode);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void handleNameKey(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_BACK) {
            if (nameCursor > 0) {
                nameBuffer.deleteCharAt(nameCursor - 1);
                nameCursor--;
            }
            return;
        }
        if (keyCode == Keyboard.KEY_DELETE) {
            if (nameCursor < nameBuffer.length()) nameBuffer.deleteCharAt(nameCursor);
            return;
        }
        if (keyCode == Keyboard.KEY_LEFT) {
            if (nameCursor > 0) nameCursor--;
            return;
        }
        if (keyCode == Keyboard.KEY_RIGHT) {
            if (nameCursor < nameBuffer.length()) nameCursor++;
            return;
        }
        if (keyCode == Keyboard.KEY_HOME) {
            nameCursor = 0;
            return;
        }
        if (keyCode == Keyboard.KEY_END) {
            nameCursor = nameBuffer.length();
            return;
        }
        if (typedChar < ' ' || typedChar == 127 || nameBuffer.length() >= MAX_NAME) return;
        boolean allowed = (typedChar >= 'a' && typedChar <= 'z')
                || (typedChar >= 'A' && typedChar <= 'Z')
                || (typedChar >= '0' && typedChar <= '9') || typedChar == '_';
        if (allowed) {
            nameBuffer.insert(nameCursor, typedChar);
            nameCursor++;
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;

        ScaledResolution resolution = new ScaledResolution(mc);
        int mx = Mouse.getEventX() * resolution.getScaledWidth() / mc.displayWidth;
        int my = resolution.getScaledHeight()
                - Mouse.getEventY() * resolution.getScaledHeight() / mc.displayHeight - 1;
        if (mx < listX() || mx > listX() + listWidth()
                || my < listTop() || my > listBottom()) return;

        scroll = clampScroll(scroll - wheel / 120f * ROW_HEIGHT);
    }

    @Override
    public void onGuiClosed() {
        if (msaTask != null) msaTask.cancel();
        msaTask = null;
        super.onGuiClosed();
    }

    private void close() {
        if (msaTask != null) msaTask.cancel();
        msaTask = null;
        mc.displayGuiScreen(parent);
    }

    private void setMessage(String text, int color) {
        message = text == null ? "" : text;
        messageColor = color;
    }

    // ---------------------------------------------------------------- helpers

    private float maxScroll() {
        return Math.max(0f, AltStore.getAccounts().size() * ROW_HEIGHT - listHeight());
    }

    private float clampScroll(float value) {
        return Math.max(0f, Math.min(value, maxScroll()));
    }

    private String fit(String text, float maxWidth) {
        if (text == null) return "";
        if (width(text) <= maxWidth) return text;
        for (int end = text.length() - 1; end > 0; end--) {
            String candidate = text.substring(0, end);
            if (width(candidate) <= maxWidth) return candidate;
        }
        return "";
    }

    private static void draw(String text, float x, float y, int color) {
        GuiFont.drawString(text, x, y, color, false, 1.0F);
    }

    private static float width(String text) {
        return GuiFont.width(text, false, 1.0F);
    }

    private static float lineHeight() {
        return GuiFont.height(1.0F);
    }

    private static boolean in(float mx, float my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
