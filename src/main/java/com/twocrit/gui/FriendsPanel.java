package com.twocrit.gui;

import com.twocrit.module.Category;
import com.twocrit.util.Friends;
import com.twocrit.util.RenderUtil;
import org.lwjgl.input.Mouse;

import java.util.List;

/**
 * The Friends category: a pinned add field and the current friend list, with a remove
 * button on every row. It is a Panel rather than a module so the category stays useful
 * with every module off; {@link Friends} remains the single source of truth, so changes
 * here are seen immediately by KillAura, AimAssist and the rest.
 */
public class FriendsPanel extends Panel {

    private static final float PAD = 4f;
    private static final float FIELD_HEIGHT = 14f;
    private static final float ROW_HEIGHT = 14f;
    private static final float ADD_WIDTH = 16f;
    private static final float SCROLLBAR_WIDTH = 3f;

    private final AddField addField = new AddField();
    private String addBuffer = "";
    private int addCursor;
    private boolean addCapturing;

    private float friendsScroll;
    private boolean draggingScrollbar;
    private float scrollGrab;

    public FriendsPanel(Category category, ClickGUI gui) {
        super(category, gui);
    }

    /** The friend list has its own empty hint, so the module hint must not cover it. */
    @Override
    public boolean showsEmptyState() {
        return false;
    }

    private float listContentHeight() {
        int count = Friends.getNames().size();
        return count == 0 ? ROW_HEIGHT : count * ROW_HEIGHT;
    }

    private float contentHeight() {
        return PAD + FIELD_HEIGHT + PAD + listContentHeight() + PAD;
    }

    private float bodyViewHeight() {
        return Math.min(contentHeight(), Math.max(0f, getGui().getMaxPanelHeight()));
    }

    @Override
    public float getHeight() {
        return bodyViewHeight();
    }

    private float bodyTop() {
        return getY();
    }

    private float fieldX() {
        return getX() + PAD;
    }

    private float fieldY() {
        return bodyTop() + PAD;
    }

    private float fieldWidth() {
        return Math.max(24f, getWidth() - PAD * 2f - ADD_WIDTH - 4f);
    }

    private float plusX() {
        return getX() + getWidth() - PAD - ADD_WIDTH;
    }

    private float listTop() {
        return fieldY() + FIELD_HEIGHT + PAD;
    }

    private float listViewHeight() {
        return Math.max(0f, bodyViewHeight() - PAD * 3f - FIELD_HEIGHT);
    }

    private float maxScroll() {
        return Math.max(0f, listContentHeight() - listViewHeight());
    }

    private float clampScroll(float value) {
        return Math.max(0f, Math.min(value, maxScroll()));
    }

    @Override
    public void draw(float mx, float my) {
        if (draggingScrollbar) updateScrollbarDrag(my);
        friendsScroll = clampScroll(friendsScroll);

        float bodyHeight = bodyViewHeight();
        if (bodyHeight <= 0f) return;
        float width = getWidth();
        RenderUtil.drawRect(getX(), bodyTop(), width, bodyHeight, Theme.BODY_BG);

        drawAddField(mx, my);

        float top = listTop();
        float listHeight = listViewHeight();
        if (listHeight <= 0f) return;
        RenderUtil.enableScissor(getX(), top, width, listHeight,
                ClickGUI.pixelsPerUnit());
        try {
            drawFriendRows(mx, my, top, listHeight);
        } finally {
            RenderUtil.disableScissor();
        }
        if (maxScroll() > 0f) drawScrollbar(top, listHeight);
    }

    private void drawAddField(float mx, float my) {
        float x = fieldX();
        float y = fieldY();
        float w = fieldWidth();
        float h = FIELD_HEIGHT;
        int border = addCapturing ? Theme.ACCENT : Theme.PANEL_BORDER;
        RenderUtil.drawRect(x, y, w, h, Theme.FIELD_BG);
        RenderUtil.drawRect(x, y, w, 1, border);
        RenderUtil.drawRect(x, y + h - 1, w, 1, border);
        RenderUtil.drawRect(x, y, 1, h, border);
        RenderUtil.drawRect(x + w - 1, y, 1, h, border);

        String text = addBuffer.isEmpty() ? "Add friend..." : addBuffer;
        int color = addBuffer.isEmpty() ? Theme.TEXT_FAINT : Theme.TEXT;
        float textX = x + 4f;
        float textY = RenderUtil.guiTextY(y, h);
        RenderUtil.enableScissor(x + 2f, y, w - 4f, h, ClickGUI.pixelsPerUnit());
        try {
            RenderUtil.drawGuiString(text, textX, textY, color);
            if (addCapturing && (System.currentTimeMillis() / 450L) % 2L == 0L) {
                float cursorX = textX + RenderUtil.getGuiTextWidth(
                        addBuffer.substring(0, Math.min(addCursor, addBuffer.length())));
                RenderUtil.drawRect(cursorX, textY, 1, RenderUtil.getGuiTextHeight(), Theme.TEXT);
            }
        } finally {
            RenderUtil.disableScissor();
        }

        float plusButtonX = plusX();
        boolean plusHovered = mx >= plusButtonX && mx <= plusButtonX + ADD_WIDTH
                && my >= y && my <= y + h;
        RenderUtil.drawRect(plusButtonX, y, ADD_WIDTH, h,
                plusHovered ? Theme.ACCENT : Theme.TOGGLE_OFF);
        String plus = "+";
        RenderUtil.drawGuiString(plus,
                plusButtonX + ADD_WIDTH / 2f - RenderUtil.getGuiTextWidth(plus) / 2f,
                RenderUtil.guiTextY(y, h),
                plusHovered ? Theme.TEXT : Theme.TEXT_GRAY);
    }

    private void drawFriendRows(float mx, float my, float top, float listHeight) {
        List<String> names = Friends.getNames();
        if (names.isEmpty()) {
            RenderUtil.drawGuiString("No friends yet", getX() + PAD + 4f,
                    RenderUtil.guiTextY(top + 1f, ROW_HEIGHT), Theme.TEXT_FAINT);
            return;
        }

        float width = getWidth();
        float scrollbarInset = maxScroll() > 0f ? SCROLLBAR_WIDTH + 3f : 0f;
        float removeX = getX() + width - PAD - scrollbarInset
                - RenderUtil.getGuiTextWidth("x");
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            float rowY = top - friendsScroll + i * ROW_HEIGHT;
            if (rowY + ROW_HEIGHT <= top || rowY >= top + listHeight) continue;

            boolean hovered = mx >= getX() + PAD && mx <= getX() + width - PAD
                    && my >= rowY && my <= rowY + ROW_HEIGHT;
            if (hovered) {
                RenderUtil.drawRect(getX() + PAD, rowY, width - PAD * 2f,
                        ROW_HEIGHT - 1f, Theme.HOVER);
            }

            float nameX = getX() + PAD + 4f;
            float maxNameWidth = Math.max(0f, removeX - 4f - nameX);
            RenderUtil.drawGuiString(fit(name, maxNameWidth), nameX,
                    RenderUtil.guiTextY(rowY, ROW_HEIGHT),
                    hovered ? Theme.TEXT : Theme.TEXT_GRAY);

            boolean removeHovered = mx >= removeX - 4f && mx <= removeX + 10f
                    && my >= rowY && my <= rowY + ROW_HEIGHT;
            RenderUtil.drawGuiString("x", removeX,
                    RenderUtil.guiTextY(rowY, ROW_HEIGHT),
                    removeHovered ? Theme.DANGER : Theme.TEXT_FAINT);

            if (i < names.size() - 1) {
                RenderUtil.drawRect(getX() + PAD, rowY + ROW_HEIGHT - 1f,
                        width - PAD * 2f, 1, Theme.SEPARATOR);
            }
        }
    }

    private void drawScrollbar(float top, float listHeight) {
        float trackX = getX() + getWidth() - SCROLLBAR_WIDTH - 2f;
        RenderUtil.drawRect(trackX, top, SCROLLBAR_WIDTH, listHeight, Theme.SCROLL_TRACK);
        float content = listContentHeight();
        float thumbHeight = Math.max(18f, listHeight * (listHeight / content));
        float t = maxScroll() <= 0f ? 0f : friendsScroll / maxScroll();
        float thumbY = top + t * (listHeight - thumbHeight);
        RenderUtil.drawRect(trackX, thumbY, SCROLLBAR_WIDTH, thumbHeight,
                Theme.accentScroll());
    }

    private void updateScrollbarDrag(float my) {
        if (!Mouse.isButtonDown(0)) {
            draggingScrollbar = false;
            return;
        }
        float listHeight = listViewHeight();
        float thumbHeight = Math.max(18f,
                listHeight * (listHeight / Math.max(1f, listContentHeight())));
        float usable = Math.max(1f, listHeight - thumbHeight);
        friendsScroll = clampScroll((my - scrollGrab - listTop()) / usable * maxScroll());
    }

    @Override
    public void scrollBy(float amount) {
        if (amount != 0f) Popups.close();
        friendsScroll = clampScroll(friendsScroll + amount);
    }

    @Override
    public void stopScrollbarDrag() {
        super.stopScrollbarDrag();
        draggingScrollbar = false;
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        if (my < getY() || my > getY() + getHeight()) return false;

        float top = listTop();
        float listHeight = listViewHeight();
        boolean onScrollbar = maxScroll() > 0f
                && mx >= getX() + getWidth() - SCROLLBAR_WIDTH - 4f
                && my >= top && my <= top + listHeight;
        if (onScrollbar) {
            if (button == 0) {
                float content = Math.max(1f, listContentHeight());
                float thumbHeight = Math.max(18f, listHeight * (listHeight / content));
                float t = Math.max(0f, Math.min(1f,
                        (my - top) / Math.max(1f, listHeight)));
                friendsScroll = clampScroll(t * maxScroll());
                draggingScrollbar = true;
                scrollGrab = my - (top + t * (listHeight - thumbHeight));
            }
            return true;
        }

        if (button == 0 && addField.hitsTextField(mx, my)) {
            return addField.onClick(mx, my, button);
        }

        float plusButtonX = plusX();
        if (button == 0 && mx >= plusButtonX && mx <= plusButtonX + ADD_WIDTH
                && my >= fieldY() && my <= fieldY() + FIELD_HEIGHT) {
            submitAdd(true);
            return true;
        }

        if (mx < getX() + PAD || mx > getX() + getWidth() - PAD
                || my < top || my > top + listHeight) {
            return false;
        }
        int index = (int) ((my - top + friendsScroll) / ROW_HEIGHT);
        List<String> names = Friends.getNames();
        if (index < 0 || index >= names.size()) return false;
        float rowY = top - friendsScroll + index * ROW_HEIGHT;
        float scrollbarInset = maxScroll() > 0f ? SCROLLBAR_WIDTH + 3f : 0f;
        float removeX = getX() + getWidth() - PAD - scrollbarInset
                - RenderUtil.getGuiTextWidth("x");
        if (mx >= removeX - 4f && mx <= removeX + 10f
                && my >= rowY && my <= rowY + ROW_HEIGHT) {
            if (Friends.remove(names.get(index))) getGui().invalidateLayout();
            return true;
        }
        return false;
    }

    @Override
    public TextInput getCapturingText() {
        return addField.isTextCapturing() ? addField : null;
    }

    private void submitAdd(boolean keepFocus) {
        String name = addBuffer.trim();
        if (Friends.isValidName(name) && Friends.add(name)) {
            getGui().invalidateLayout();
        }
        addBuffer = "";
        addCursor = 0;
        if (!keepFocus) addCapturing = false;
    }

    private String fit(String text, float maxWidth) {
        if (maxWidth <= 0f) return "";
        if (RenderUtil.getGuiTextWidth(text) <= maxWidth) return text;
        for (int end = text.length() - 1; end > 0; end--) {
            String candidate = text.substring(0, end);
            if (RenderUtil.getGuiTextWidth(candidate) <= maxWidth) return candidate;
        }
        return "";
    }

    /** Text field that feeds the list; Enter and + add, Escape clears. */
    private final class AddField implements TextInput {

        @Override
        public boolean isTextCapturing() {
            return addCapturing;
        }

        @Override
        public boolean hitsTextField(float mx, float my) {
            return mx >= fieldX() && mx <= fieldX() + fieldWidth()
                    && my >= fieldY() && my <= fieldY() + FIELD_HEIGHT;
        }

        @Override
        public boolean onTextKey(char typedChar, int keyCode) {
            if (!addCapturing) return false;
            if (keyCode == 14) {
                if (addCursor > 0) {
                    addBuffer = addBuffer.substring(0, addCursor - 1)
                            + addBuffer.substring(addCursor);
                    addCursor--;
                }
                return true;
            }
            if (keyCode == 211) {
                if (addCursor < addBuffer.length()) {
                    addBuffer = addBuffer.substring(0, addCursor)
                            + addBuffer.substring(addCursor + 1);
                }
                return true;
            }
            if (keyCode == 203) {
                addCursor = Math.max(0, addCursor - 1);
                return true;
            }
            if (keyCode == 205) {
                addCursor = Math.min(addBuffer.length(), addCursor + 1);
                return true;
            }
            if (keyCode == 28 || keyCode == 156) {
                submitAdd(true);
                return true;
            }
            if (keyCode == 1) {
                cancelTextInput();
                return true;
            }
            boolean nameChar = (typedChar >= 'a' && typedChar <= 'z')
                    || (typedChar >= 'A' && typedChar <= 'Z')
                    || (typedChar >= '0' && typedChar <= '9')
                    || typedChar == '_';
            if (nameChar && addBuffer.length() < 16) {
                addBuffer = addBuffer.substring(0, addCursor) + typedChar
                        + addBuffer.substring(addCursor);
                addCursor++;
            }
            // A focused field owns every key, so shortcuts cannot fire while typing.
            return true;
        }

        @Override
        public boolean onClick(float mx, float my, int button) {
            if (button != 0 || !hitsTextField(mx, my)) return false;
            addCapturing = true;
            addCursor = addBuffer.length();
            return true;
        }

        @Override
        public void commitTextInput() {
            submitAdd(false);
        }

        @Override
        public void cancelTextInput() {
            addBuffer = "";
            addCursor = 0;
            addCapturing = false;
        }
    }
}
