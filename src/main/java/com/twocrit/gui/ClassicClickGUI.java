package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.util.GuiFont;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The column menu: one plate per category plus the shared Targets rows. This is the "ClickGUI"
 * GUI style. The flat list style lives in {@link ImGuiClickGUI}.
 *
 * <p>Every plate can be dragged by its header. The wheel scrolls the plate under the cursor;
 * with Shift held it moves the whole row, so columns pushed off a narrow screen can be brought
 * back.</p>
 */
public class ClassicClickGUI extends GuiScreen {

    private static final float COLUMN_W = 176f;
    private static final float HEADER_H = 16f;
    private static final float GAP = 5f;
    private static final float TOP = 26f;
    private static final float BOTTOM = 8f;
    /** Gap between Friends and the Targets plate that sits under it. */
    private static final float STACK_GAP = 9f;

    private final Minecraft mc = Minecraft.getMinecraft();
    /** Widget host for the category panels and their scroll state. */
    private final MenuHost host = new MenuHost();
    private final List<Column> columns = new ArrayList<>();
    private final GuiAnimation animation = new GuiAnimation();

    private boolean placed;
    /** True once the user drags Targets, which then keeps its own place. */
    private boolean targetsMoved;
    private Column dragging;
    private float dragOffsetX;
    private float dragOffsetY;

    public ClassicClickGUI() {
        for (Panel panel : host.getPanels()) {
            columns.add(new Column(panel));
        }
        columns.add(new Column(new TargetsPanel(host)));
    }

    private static final class Column {
        final GuiSection section;
        float x;
        float y;

        Column(GuiSection section) {
            this.section = section;
        }
    }

    private float viewWidth() {
        return mc.displayWidth / GuiMetrics.pixelsPerUnit();
    }

    private float viewHeight() {
        return mc.displayHeight / GuiMetrics.pixelsPerUnit();
    }

    private float bodyHeight() {
        return Math.max(40f, viewHeight() - TOP - BOTTOM - HEADER_H);
    }

    private float columnHeight(Column column) {
        if (column.section instanceof Panel) return ((Panel) column.section).getHeight();
        if (column.section instanceof TargetsPanel) return ((TargetsPanel) column.section).getHeight();
        return bodyHeight();
    }

    private void layout() {
        host.setMaxPanelHeight(bodyHeight());
        if (!placed) {
            placed = true;
            float x = 8f;
            for (Column column : columns) {
                column.x = x;
                column.y = TOP;
                x += COLUMN_W + GAP;
            }
        }
        stackTargets();
        for (Column column : columns) {
            column.section.setForcedWidth(COLUMN_W);
            column.section.setPosition(column.x, column.y + HEADER_H);
        }
    }

    @Override
    public void initGui() {
        layout();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);

        float ppu = GuiMetrics.pixelsPerUnit();
        float viewW = viewWidth();
        float viewH = viewHeight();
        animation.prepare(viewW, viewH);

        ScaledResolution sr = new ScaledResolution(mc);
        int scaleFactor = sr.getScaleFactor();
        int mx = Math.round(animation.inverseX(mouseX * scaleFactor / ppu));
        int my = Math.round(animation.inverseY(mouseY * scaleFactor / ppu));

        GlStateManager.pushMatrix();
        GlStateManager.scale(ppu / scaleFactor, ppu / scaleFactor, 1.0F);
        try {
            RenderUtil.setUiAlpha(animation.alpha());
            RenderUtil.drawRect(0, 0, viewW, viewH, getDimColor());

            GlStateManager.pushMatrix();
            animation.applyTransform();
            RenderUtil.setUiTransform(animation.centerX(), animation.centerY(),
                    animation.scale(), animation.offsetX(), animation.offsetY());
            try {
                GuiFont.beginBatch();
                try {
                    layout();
                    drawTitle();
                    for (Column column : columns) drawColumn(column, mx, my);

                    float previousTextScale = RenderUtil.getGuiTextScale();
                    RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
                    try {
                        Popups.draw(mx, my, viewH - 4f);
                    } finally {
                        RenderUtil.setGuiTextScale(previousTextScale);
                    }
                } finally {
                    GuiFont.endBatch();
                }
            } finally {
                RenderUtil.clearUiTransform();
                GlStateManager.popMatrix();
            }
        } finally {
            RenderUtil.resetUiAlpha();
            GlStateManager.popMatrix();
        }
    }

    private void drawTitle() {
        float textX = 8f;
        ResourceLocation logo = GuiIcons.logoIcon();
        if (logo != null) {
            float iconSize = 12f;
            RenderUtil.drawTexture(logo, textX,
                    7f + (RenderUtil.getGuiTextHeight() - iconSize) * 0.5f,
                    iconSize, iconSize, Theme.ACCENT);
            textX += iconSize + 5f;
        }
        RenderUtil.drawGuiStringBold(TwoCrit.NAME, textX, 7f, Theme.ACCENT);
        String hint = "Drag a header to move it. Shift+Wheel moves the row.";
        float x = Math.max(92f, viewWidth() - 8f - RenderUtil.getGuiTextWidth(hint));
        RenderUtil.drawGuiString(hint, x, 7f, Theme.TEXT_FAINT);
    }

    /**
     * Puts Targets under Friends: the social plate is short, so the target filters fill the
     * space below it instead of running off the right edge as an eighth plate in the row. The
     * plate follows the Friends height until the user drags it somewhere else.
     */
    private void stackTargets() {
        if (targetsMoved) return;
        Column friends = null;
        Column targets = null;
        for (Column column : columns) {
            if (column.section instanceof FriendsPanel) friends = column;
            else if (column.section instanceof TargetsPanel) targets = column;
        }
        if (friends == null || targets == null) return;
        targets.x = friends.x;
        targets.y = friends.y + HEADER_H + columnHeight(friends) + STACK_GAP;
    }

    private void drawColumn(Column column, float mx, float my) {
        float height = columnHeight(column);
        RenderUtil.drawRect(column.x, column.y, COLUMN_W, HEADER_H + height + 1f, Theme.PANEL_BG);
        RenderUtil.drawRect(column.x, column.y, COLUMN_W, HEADER_H, Theme.HEADER_BG);
        RenderUtil.drawRect(column.x, column.y, COLUMN_W, 1f, Theme.PANEL_BORDER);
        RenderUtil.drawRect(column.x, column.y + HEADER_H + height,
                COLUMN_W, 1f, Theme.PANEL_BORDER);

        float textX = column.x + 6f;
        ResourceLocation icon = GuiIcons.forSection(column.section);
        if (icon != null) {
            float iconSize = 10f;
            RenderUtil.drawTexture(icon, textX,
                    column.y + (HEADER_H - iconSize) * 0.5f,
                    iconSize, iconSize, Theme.ACCENT);
            textX += iconSize + 4f;
        }
        RenderUtil.drawGuiString(column.section.getName(), textX,
                RenderUtil.guiTextY(column.y, HEADER_H), Theme.ACCENT);
        RenderUtil.drawGuiString("...", column.x + COLUMN_W - 16f,
                RenderUtil.guiTextY(column.y, HEADER_H), Theme.TEXT_FAINT);

        column.section.draw(mx, my);
    }

    private int getDimColor() {
        HUD hud = HUD.get();
        int alpha = hud == null ? 153 : hud.getBgDimAlpha();
        return (alpha << 24) | 0x000000;
    }

    /** Maps a vanilla GUI coordinate onto this screen's own units. */
    private int toViewX(int mouseX) {
        float ppu = GuiMetrics.pixelsPerUnit();
        return Math.round(animation.inverseX(
                mouseX * new ScaledResolution(mc).getScaleFactor() / ppu));
    }

    private int toViewY(int mouseY) {
        float ppu = GuiMetrics.pixelsPerUnit();
        return Math.round(animation.inverseY(
                mouseY * new ScaledResolution(mc).getScaleFactor() / ppu));
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (BindWidget.bindMouseButton(mouseButton)) return;
        int mx = toViewX(mouseX);
        int my = toViewY(mouseY);

        TextInput capturing = findCapturingText();
        if (capturing != null) {
            if (capturing.hitsTextField(mx, my)) {
                capturing.onClick(mx, my, mouseButton);
                return;
            }
            capturing.commitTextInput();
        }

        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
        try {
            if (Popups.click(mx, my, mouseButton)) return;
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }

        for (Column column : columns) {
            if (mx < column.x || mx > column.x + COLUMN_W) continue;
            if (my >= column.y && my <= column.y + HEADER_H) {
                if (mouseButton == 0) {
                    if (column.section instanceof TargetsPanel) targetsMoved = true;
                    dragging = column;
                    dragOffsetX = mx - column.x;
                    dragOffsetY = my - column.y;
                }
                return;
            }
            if (my > column.y + HEADER_H && my <= column.y + HEADER_H + columnHeight(column)) {
                column.section.onClick(mx, my, mouseButton);
                return;
            }
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton,
                                  long timeSinceLastClick) {
        if (dragging == null) return;
        float viewW = viewWidth();
        float viewH = viewHeight();
        dragging.x = Math.max(-COLUMN_W + 40f,
                Math.min(viewW - 40f, toViewX(mouseX) - dragOffsetX));
        dragging.y = Math.max(2f, Math.min(viewH - HEADER_H - 4f,
                toViewY(mouseY) - dragOffsetY));
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        dragging = null;
        for (Column column : columns) column.section.stopScrollbarDrag();
        TwoCrit.scheduleSave();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;

        float ppu = GuiMetrics.pixelsPerUnit();
        int mx = Math.round(animation.inverseX(Mouse.getEventX() / ppu));
        int my = Math.round(animation.inverseY(
                viewHeight() - Mouse.getEventY() * viewHeight() / mc.displayHeight - 1));

        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(RenderUtil.SETTINGS_TEXT_SCALE);
        try {
            if (Popups.scroll(mx, my, wheel)) return;
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }

        boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)
                || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
        if (shift) {
            for (Column column : columns) column.x += wheel * 18f;
            return;
        }
        for (Column column : columns) {
            if (column.section.contains(mx, my)) {
                column.section.scrollBy(-wheel * 14f);
                return;
            }
        }
        for (Column column : columns) column.x += wheel * 18f;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        TextInput textInput = findCapturingText();
        if (textInput != null) {
            textInput.onTextKey(typedChar, keyCode);
            return;
        }

        if (keyCode == Keyboard.KEY_ESCAPE && Popups.isOpen()) {
            Popups.close();
            return;
        }

        KeyWidget keyWidget = KeyWidget.capturing();
        if (keyWidget != null) {
            keyWidget.setKey(keyCode);
            return;
        }

        BindWidget bind = findCapturingBind();
        if (bind != null) {
            bind.setBind(keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_DELETE
                    ? -1 : keyCode);
            return;
        }

        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }

        if (TwoCrit.INSTANCE != null) {
            if (TwoCrit.INSTANCE.clickGuiKey.getKeyCode() == keyCode) {
                close();
                return;
            }
            for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
                if (module.canBind() && module.getKey() == keyCode && module.getKey() != -1) {
                    module.toggle();
                    return;
                }
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    private TextInput findCapturingText() {
        for (Column column : columns) {
            if (column.section instanceof Panel) {
                TextInput input = ((Panel) column.section).getCapturingText();
                if (input != null) return input;
            }
        }
        return null;
    }

    private BindWidget findCapturingBind() {
        for (Column column : columns) {
            if (column.section instanceof Panel) {
                BindWidget bind = ((Panel) column.section).getCapturingBind();
                if (bind != null) return bind;
            }
        }
        return null;
    }

    private void close() {
        TextInput input = findCapturingText();
        if (input != null) input.commitTextInput();
        Popups.close();
        mc.displayGuiScreen(null);
        TwoCrit.scheduleSave();
    }

    @Override
    public void onGuiClosed() {
        BindWidget.clearCapture();
        KeyWidget.clearCapture();
        animation.reset();
        Popups.close();
        TwoCrit.scheduleSave();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
