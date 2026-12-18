package com.twocrit.gui;

import com.twocrit.TwoCrit;
import com.twocrit.module.Category;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.settings.Setting;
import com.twocrit.util.GuiFont;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The ImGui GUI style: one window drawn like Dear ImGui's default dark theme.
 *
 * <p>Every frame the window is laid out again: a blue title bar, a wrapping tab bar, a list of
 * module headers and their settings. The colours and geometry come from
 * {@link ImGuiTheme}, a copy of {@code ImGui::StyleColorsDark}: square window corners, sharp
 * blue frames, header highlights on hover and a square checkbox. The settings controls are the
 * shared widgets, which switch to their ImGui drawing while this screen runs.</p>
 */
public class ImGuiClickGUI extends GuiScreen {

    private static final float MIN_WIDTH = 340f;
    private static final float MAX_WIDTH = 620f;
    private static final float MIN_HEIGHT = 220f;
    private static final float MAX_HEIGHT = 440f;
    private static final float PAD = 8f;
    private static final float ROW_H = 20f;
    private static final float GROUP_H = ImGuiTheme.FRAME_H;

    private static final int REGION_TAB = 0;
    private static final int REGION_MODULE = 1;
    private static final int REGION_EXPAND = 2;
    private static final int REGION_FAVORITE = 3;
    private static final int REGION_WIDGET = 4;
    private static final int REGION_BIND = 5;
    private static final int REGION_CLOSE = 6;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final GuiAnimation animation = new GuiAnimation();
    private final Map<Category, List<Module>> modules = new EnumMap<>(Category.class);
    private final Map<Setting, Widget> widgets = new IdentityHashMap<>();
    private final Map<Module, BindWidget> binds = new IdentityHashMap<>();
    private final List<Region> regions = new ArrayList<>();
    private final List<TabRect> tabRects = new ArrayList<>();
    /** Owns the Friends panel used by that tab. */
    private final MenuHost host = new MenuHost();
    /** Friends is a panel, not a module list; reuse it for that tab. */
    private final FriendsPanel friendsPanel = new FriendsPanel(Category.FRIENDS, host);

    private final List<Category> categories = new ArrayList<>();
    private final List<String> tabs = new ArrayList<>();

    private int tabIndex;
    private int tabRows = 1;
    private float scroll;
    private boolean draggingScrollbar;
    private float scrollGrab;
    private Module expanded;

    private float windowX;
    private float windowY;
    private float windowW;
    private float windowH;
    private float contentX;
    private float contentY;
    private float contentW;
    private float contentH;
    private float tabBottom;

    public ImGuiClickGUI() {
        for (Category category : Category.values()) {
            categories.add(category);
            tabs.add(category.getName());
            List<Module> list = new ArrayList<>(
                    TwoCrit.INSTANCE.moduleManager.getModulesInCategory(category));
            list.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            modules.put(category, list);
        }
        tabs.add("Targets");
    }

    @Override
    public void initGui() {
        super.initGui();
        // Keep the flag on for the whole visit, not only the draw pass: clicks, the wheel
        // and text fields size their controls with the same ImGui geometry they drew with.
        ImGuiTheme.setActive(true);
    }

    private boolean targetsTab() {
        return tabIndex == categories.size();
    }

    private boolean friendsTab() {
        return tabIndex == categories.indexOf(Category.FRIENDS);
    }

    private List<Module> currentModules() {
        return modules.get(categories.get(Math.min(tabIndex, categories.size() - 1)));
    }

    private float viewWidth() {
        return mc.displayWidth / GuiMetrics.pixelsPerUnit();
    }

    private float viewHeight() {
        return mc.displayHeight / GuiMetrics.pixelsPerUnit();
    }

    private void layoutWindow() {
        float viewW = viewWidth();
        float viewH = viewHeight();
        windowW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, viewW - 24f));
        windowH = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, viewH - 36f));
        windowX = Math.round((viewW - windowW) / 2f);
        windowY = Math.round((viewH - windowH) / 2f);

        layoutTabs();

        contentX = windowX + PAD + 1f;
        contentY = tabBottom + PAD;
        contentW = windowW - PAD * 2f - 2f - ImGuiTheme.SCROLLBAR_W - 2f;
        contentH = Math.max(1f, windowY + windowH - PAD - 1f - contentY);
    }

    /** Tabs butt together like ImGui's, and wrap onto a second row when the window is narrow. */
    private void layoutTabs() {
        tabRects.clear();
        float right = windowX + windowW - 1f;
        float x = windowX + 1f;
        float y = windowY + ImGuiTheme.TITLE_H;
        int row = 0;
        for (int i = 0; i < tabs.size(); i++) {
            String label = tabs.get(i);
            float width = Math.max(40f, GuiFont.width(label, false) + 16f
                    + (tabIcon(i) != null ? 14f : 0f));
            if (x + width > right && x > windowX + 1f) {
                x = windowX + 1f;
                y += ImGuiTheme.TAB_H;
                row++;
            }
            tabRects.add(new TabRect(i, x, y, width, ImGuiTheme.TAB_H));
            x += width;
        }
        tabRows = row + 1;
        tabBottom = windowY + ImGuiTheme.TITLE_H + tabRows * ImGuiTheme.TAB_H;
    }

    private ResourceLocation tabIcon(int index) {
        if (index >= 0 && index < categories.size()) {
            return GuiIcons.forCategory(categories.get(index));
        }
        return index == categories.size() ? GuiIcons.targets() : null;
    }

    private Widget widgetFor(Setting setting) {
        Widget widget = widgets.get(setting);
        if (widget == null) {
            widget = Widget.forSetting(setting);
            if (widget != null) widgets.put(setting, widget);
        }
        return widget;
    }

    private BindWidget bindFor(Module module) {
        BindWidget bind = binds.get(module);
        if (bind == null) {
            bind = new BindWidget(module);
            binds.put(module, bind);
        }
        return bind;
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
            RenderUtil.drawRect(0, 0, viewW, viewH, dimColor());

            GlStateManager.pushMatrix();
            animation.applyTransform();
            RenderUtil.setUiTransform(animation.centerX(), animation.centerY(),
                    animation.scale(), animation.offsetX(), animation.offsetY());
            try {
                regions.clear();
                layoutWindow();

                ImGuiTheme.setActive(true);
                GuiFont.beginBatch();
                try {
                    float previousScale = RenderUtil.getGuiTextScale();
                    RenderUtil.setGuiTextScale(1f);
                    try {
                        drawWindow(mx, my);
                        drawTabs(mx, my);
                        drawContent(mx, my);
                        Popups.draw(mx, my, windowY + windowH - 4f);
                    } finally {
                        RenderUtil.setGuiTextScale(previousScale);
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

    private void drawWindow(float mx, float my) {
        RenderUtil.drawRect(windowX, windowY, windowW, windowH, ImGuiTheme.WINDOW_BG);

        // Square 1px border, as WindowRounding and WindowBorderSize default to 0 and 1.
        RenderUtil.drawRect(windowX, windowY, windowW, 1f, ImGuiTheme.BORDER);
        RenderUtil.drawRect(windowX, windowY + windowH - 1f, windowW, 1f, ImGuiTheme.BORDER);
        RenderUtil.drawRect(windowX, windowY, 1f, windowH, ImGuiTheme.BORDER);
        RenderUtil.drawRect(windowX + windowW - 1f, windowY, 1f, windowH, ImGuiTheme.BORDER);

        RenderUtil.drawRect(windowX + 1f, windowY + 1f, windowW - 2f,
                ImGuiTheme.TITLE_H - 1f, ImGuiTheme.TITLE_BG_ACTIVE);
        float titleX = windowX + 8f;
        ResourceLocation logo = GuiIcons.logoIcon();
        if (logo != null) {
            float iconSize = 12f;
            float titleH = ImGuiTheme.TITLE_H - 1f;
            RenderUtil.drawTexture(logo, titleX, windowY + 1f + (titleH - iconSize) * 0.5f,
                    iconSize, iconSize, ImGuiTheme.TEXT);
            titleX += iconSize + 5f;
        }
        RenderUtil.drawGuiString(TwoCrit.NAME, titleX,
                RenderUtil.guiTextY(windowY + 1f, ImGuiTheme.TITLE_H - 1f), ImGuiTheme.TEXT);

        // Close box on the right of the title bar.
        float closeX = windowX + windowW - 13f;
        float closeY = windowY + ImGuiTheme.TITLE_H / 2f;
        boolean closeHovered = mx >= closeX - 4f && mx <= closeX + 8f
                && my >= windowY + 4f && my <= windowY + ImGuiTheme.TITLE_H - 4f;
        int closeColor = closeHovered ? ImGuiTheme.TEXT : 0xFFCFCFCF;
        if (closeHovered) {
            RenderUtil.drawRect(closeX - 7f, closeY - 7f, 14f, 14f, ImGuiTheme.HEADER);
        }
        for (int i = 0; i < 7; i++) {
            RenderUtil.drawRect(closeX - 3f + i, closeY - 3f + i, 1f, 1f, closeColor);
            RenderUtil.drawRect(closeX + 3f - i, closeY - 3f + i, 1f, 1f, closeColor);
        }
        regions.add(Region.simple(REGION_CLOSE, null, closeX - 8f, windowY + 3f, 16f,
                ImGuiTheme.TITLE_H - 5f));

        // Resize grip in the bottom-right corner, the way the ImGui demo window has one.
        float gripX = windowX + windowW - 3f;
        float gripY = windowY + windowH - 3f;
        for (int line = 0; line < 3; line++) {
            for (int i = 0; i < 4 - line; i++) {
                RenderUtil.drawRect(gripX - line * 3f - i, gripY - i, 1f, 1f, 0x50FFFFFF);
            }
        }
    }

    private void drawTabs(float mx, float my) {
        // The line under the tab bar; the active tab paints over its own segment.
        RenderUtil.drawRect(windowX + 1f, tabBottom - 1f, windowW - 2f, 1f,
                ImGuiTheme.BORDER);

        for (TabRect tab : tabRects) {
            boolean active = tab.index == tabIndex;
            boolean hovered = mx >= tab.x && mx <= tab.x + tab.width
                    && my >= tab.y && my <= tab.y + tab.height;
            if (active) {
                drawTabShape(tab, ImGuiTheme.TAB_H, ImGuiTheme.TAB_ACTIVE);
                RenderUtil.drawRect(tab.x, tab.y, tab.width, 1f, ImGuiTheme.TAB_OVERLINE);
            } else if (hovered) {
                drawTabShape(tab, ImGuiTheme.TAB_H - 1f, ImGuiTheme.TAB_HOVERED);
            } else {
                drawTabShape(tab, ImGuiTheme.TAB_H - 1f, ImGuiTheme.TAB);
            }
            int color = active || hovered ? ImGuiTheme.TEXT : 0xFFCFCFCF;
            float textX = tab.x + 8f;
            ResourceLocation icon = tabIcon(tab.index);
            if (icon != null) {
                float iconSize = 10f;
                RenderUtil.drawTexture(icon, tab.x + 7f,
                        tab.y + (ImGuiTheme.TAB_H - iconSize) * 0.5f,
                        iconSize, iconSize, color);
                textX = tab.x + 7f + iconSize + 4f;
            }
            RenderUtil.drawGuiString(tabs.get(tab.index), textX,
                    RenderUtil.guiTextY(tab.y, ImGuiTheme.TAB_H), color);
            regions.add(Region.tab(tab.index, tab.x, tab.y, tab.width,
                    ImGuiTheme.TAB_H));
        }
    }

    /** ImGui tabs round their top corners only; the bottom edge sits flush on the tab bar. */
    private void drawTabShape(TabRect tab, float height, int color) {
        float radius = ImGuiTheme.TAB_ROUNDING;
        RenderUtil.drawRoundedRect(tab.x, tab.y, tab.width, height, radius, color);
        RenderUtil.drawRect(tab.x, tab.y + height - radius, tab.width, radius, color);
    }

    private void drawContent(float mx, float my) {
        if (friendsTab()) {
            host.setMaxPanelHeight(contentH);
            friendsPanel.setForcedWidth(contentW);
            friendsPanel.setPosition(contentX, contentY);
            friendsPanel.draw(mx, my);
            return;
        }

        float total = totalHeight();
        float maxScroll = Math.max(0f, total - contentH);
        scroll = Math.max(0f, Math.min(scroll, maxScroll));

        if (draggingScrollbar) {
            if (!Mouse.isButtonDown(0)) {
                draggingScrollbar = false;
            } else {
                float thumb = thumbHeight(total);
                float usable = Math.max(1f, contentH - thumb);
                scroll = maxScroll <= 0f ? 0f
                        : Math.max(0f, Math.min(maxScroll,
                        (my - contentY - scrollGrab) / usable * maxScroll));
            }
        }

        RenderUtil.enableScissor(contentX, contentY, contentW, contentH,
                GuiMetrics.pixelsPerUnit());
        try {
            float y = contentY + 2f - scroll;
            if (targetsTab()) {
                drawTargets(y, mx, my);
            } else {
                drawModules(y, mx, my);
            }
        } finally {
            RenderUtil.disableScissor();
        }

        if (maxScroll > 0f) drawScrollbar(total, maxScroll, mx, my);
    }

    private void drawModules(float y, float mx, float my) {
        List<Module> list = currentModules();
        if (list.isEmpty()) {
            RenderUtil.drawGuiString("No modules", contentX + PAD, y + 2f,
                    ImGuiTheme.TEXT_DISABLED);
            return;
        }
        for (Module module : list) {
            float height = moduleHeight(module);
            if (y + height > contentY && y < contentY + contentH) {
                drawModuleRow(module, y, mx, my);
                if (expanded == module) {
                    drawSettings(module, y + ROW_H, mx, my);
                }
            }
            y += height;
        }
    }

    private void drawModuleRow(Module module, float y, float mx, float my) {
        boolean enabled = module.isEnabled();
        boolean hovered = mx >= contentX && mx <= contentX + contentW
                && my >= y && my <= y + ROW_H;
        boolean open = expanded == module;

        if (hovered) {
            RenderUtil.drawRect(contentX, y, contentW, ROW_H, ImGuiTheme.HEADER_HOVERED);
        } else if (open) {
            RenderUtil.drawRect(contentX, y, contentW, ROW_H, ImGuiTheme.HEADER);
        }

        ImGuiTheme.drawArrow(contentX + 5f, y + ROW_H / 2f, open, ImGuiTheme.TEXT);

        float box = ImGuiTheme.CHECK_SIZE;
        float boxX = contentX + 16f;
        float boxY = y + (ROW_H - box) / 2f;
        ImGuiTheme.drawCheckBox(boxX, boxY, box, enabled, hovered, false);

        RenderUtil.drawGuiString(NameFormat.module(module), boxX + box + 7f,
                RenderUtil.guiTextY(y, ROW_H), enabled ? ImGuiTheme.TEXT : 0xFFBBBBBB);

        // Favourite: a small amber diamond, faint on hover and solid when starred.
        float starX = contentX + contentW - 10f;
        float starY = y + ROW_H / 2f;
        if (module.isFavorite()) {
            RenderUtil.drawRect(starX - 1f, starY - 4f, 2f, 8f, 0xFFF0C040);
            RenderUtil.drawRect(starX - 4f, starY - 1f, 8f, 2f, 0xFFF0C040);
        } else if (hovered) {
            RenderUtil.drawRect(starX - 1f, starY - 3f, 2f, 6f, 0x55FFFFFF);
            RenderUtil.drawRect(starX - 3f, starY - 1f, 6f, 2f, 0x55FFFFFF);
        }

        regions.add(Region.module(module, contentX, y, contentW, ROW_H));
        regions.add(Region.simple(REGION_EXPAND, module, contentX, y, 14f, ROW_H));
        regions.add(Region.simple(REGION_FAVORITE, module, starX - 8f, y, 16f, ROW_H));
    }

    private void drawSettings(Module module, float y, float mx, float my) {
        String lastGroup = null;
        float x = contentX + ImGuiTheme.INDENT;
        float width = contentW - ImGuiTheme.INDENT - 4f;
        for (Setting setting : module.getSettings()) {
            if (!module.isSettingVisible(setting)) continue;
            String group = setting.getGroup();
            if (group != null && !group.equals(lastGroup)) {
                ImGuiTheme.drawSeparatorText(group, x, y, width);
                y += GROUP_H;
            }
            lastGroup = group;

            Widget widget = widgetFor(setting);
            if (widget == null) continue;
            widget.setPosition(x, y, width, ImGuiTheme.FRAME_H);
            widget.draw(mx, my);
            regions.add(Region.widget(widget, x, y, width, ImGuiTheme.FRAME_H));
            y += ImGuiTheme.FRAME_H + ImGuiTheme.ITEM_SPACING;
        }

        if (module.canBind()) {
            BindWidget bind = bindFor(module);
            bind.setPosition(x, y, width, ImGuiTheme.FRAME_H);
            bind.draw(mx, my);
            regions.add(Region.bind(bind, x, y, width, ImGuiTheme.FRAME_H));
        }
    }

    private void drawTargets(float y, float mx, float my) {
        ImGuiTheme.drawSeparatorText("Shared by all combat modules",
                contentX + ImGuiTheme.INDENT, y, contentW - ImGuiTheme.INDENT - 4f);
        y += GROUP_H;
        float x = contentX + ImGuiTheme.INDENT;
        float width = contentW - ImGuiTheme.INDENT - 4f;
        for (Setting setting : Targets.settings()) {
            Widget widget = widgetFor(setting);
            if (widget == null) continue;
            widget.setPosition(x, y, width, ImGuiTheme.FRAME_H);
            widget.draw(mx, my);
            regions.add(Region.widget(widget, x, y, width, ImGuiTheme.FRAME_H));
            y += ImGuiTheme.FRAME_H + ImGuiTheme.ITEM_SPACING;
        }
    }

    private float moduleHeight(Module module) {
        float height = ROW_H;
        if (expanded != module) return height;

        String lastGroup = null;
        for (Setting setting : module.getSettings()) {
            if (!module.isSettingVisible(setting)) continue;
            String group = setting.getGroup();
            if (group != null && !group.equals(lastGroup)) height += GROUP_H;
            lastGroup = group;
            Widget widget = widgetFor(setting);
            if (widget != null) height += ImGuiTheme.FRAME_H + ImGuiTheme.ITEM_SPACING;
        }
        if (module.canBind()) height += ImGuiTheme.FRAME_H + ImGuiTheme.ITEM_SPACING;
        return height;
    }

    private float totalHeight() {
        float total = 4f;
        if (targetsTab()) {
            total += GROUP_H;
            for (Setting setting : Targets.settings()) {
                Widget widget = widgetFor(setting);
                if (widget != null) total += ImGuiTheme.FRAME_H + ImGuiTheme.ITEM_SPACING;
            }
            return total;
        }
        List<Module> list = currentModules();
        if (list.isEmpty()) return total + ROW_H;
        for (Module module : list) total += moduleHeight(module);
        return total + 4f;
    }

    private float thumbHeight(float total) {
        if (total <= 0f) return contentH;
        return Math.max(20f, contentH * (contentH / total));
    }

    private void drawScrollbar(float total, float maxScroll, float mx, float my) {
        float x = contentX + contentW + 3f;
        RenderUtil.drawRect(x, contentY, ImGuiTheme.SCROLLBAR_W, contentH,
                ImGuiTheme.SCROLLBAR_BG);
        float thumb = thumbHeight(total);
        float t = maxScroll <= 0f ? 0f : scroll / maxScroll;
        float thumbY = contentY + t * (contentH - thumb);
        boolean hovered = mx >= x && mx <= x + ImGuiTheme.SCROLLBAR_W
                && my >= contentY && my <= contentY + contentH;
        int color = draggingScrollbar ? ImGuiTheme.SCROLLBAR_GRAB_ACTIVE
                : (hovered ? ImGuiTheme.SCROLLBAR_GRAB_HOVERED : ImGuiTheme.SCROLLBAR_GRAB);
        RenderUtil.drawRoundedRect(x + 1f, thumbY, ImGuiTheme.SCROLLBAR_W - 2f, thumb,
                (ImGuiTheme.SCROLLBAR_W - 2f) / 2f, color);
    }

    private boolean onScrollbar(float mx, float my) {
        float x = contentX + contentW + 3f;
        return mx >= x && mx <= x + ImGuiTheme.SCROLLBAR_W + 2f
                && my >= contentY && my <= contentY + contentH;
    }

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
        RenderUtil.setGuiTextScale(1f);
        try {
            if (Popups.click(mx, my, mouseButton)) return;
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }

        for (Region region : regions) {
            if (region.contains(mx, my) && region.type == REGION_CLOSE) {
                close();
                return;
            }
        }

        for (Region region : regions) {
            if (region.contains(mx, my) && region.type == REGION_TAB) {
                if (tabIndex != region.index) {
                    tabIndex = region.index;
                    scroll = 0f;
                    expanded = null;
                    draggingScrollbar = false;
                }
                return;
            }
        }

        if (friendsTab() && mx >= contentX && mx <= contentX + contentW
                && my >= contentY && my <= contentY + contentH) {
            friendsPanel.onClick(mx, my, mouseButton);
            return;
        }

        if (!friendsTab() && onScrollbar(mx, my)) {
            float total = totalHeight();
            float maxScroll = Math.max(0f, total - contentH);
            if (mouseButton == 0 && maxScroll > 0f) {
                float thumb = thumbHeight(total);
                float t = Math.max(0f, Math.min(1f,
                        (my - contentY) / Math.max(1f, contentH)));
                scroll = t * maxScroll;
                draggingScrollbar = true;
                scrollGrab = my - (contentY + t * (contentH - thumb));
            }
            return;
        }

        boolean inContent = mx >= contentX && mx <= contentX + contentW
                && my >= contentY && my <= contentY + contentH;
        if (inContent) {
            for (Region region : regions) {
                if (!region.contains(mx, my)) continue;
                if (region.type == REGION_WIDGET) {
                    region.widget.onClick(mx, my, mouseButton);
                    return;
                }
                if (region.type == REGION_BIND) {
                    region.bind.onClick(mx, my, mouseButton);
                    return;
                }
            }
            for (Region region : regions) {
                if (region.contains(mx, my) && region.type == REGION_EXPAND) {
                    expanded = expanded == region.module ? null : region.module;
                    return;
                }
            }
            for (Region region : regions) {
                if (region.contains(mx, my) && region.type == REGION_FAVORITE) {
                    region.module.setFavorite(!region.module.isFavorite());
                    TwoCrit.scheduleSave();
                    return;
                }
            }
        }

        if (inContent) {
            for (Region region : regions) {
                if (!region.contains(mx, my) || region.type != REGION_MODULE) continue;
                if (mouseButton == 1) {
                    expanded = expanded == region.module ? null : region.module;
                } else if (mouseButton == 2) {
                    region.module.setFavorite(!region.module.isFavorite());
                    TwoCrit.scheduleSave();
                } else if (mouseButton == 0) {
                    region.module.toggle();
                }
                return;
            }
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingScrollbar = false;
        friendsPanel.stopScrollbarDrag();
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
                viewHeight() - Mouse.getEventY() / ppu - 1f));

        float previousTextScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(1f);
        try {
            if (Popups.scroll(mx, my, wheel)) return;
        } finally {
            RenderUtil.setGuiTextScale(previousTextScale);
        }

        if (mx >= contentX && mx <= contentX + contentW
                && my >= contentY && my <= contentY + contentH) {
            if (friendsTab()) {
                friendsPanel.scrollBy(-wheel * 14f);
                return;
            }
            float total = totalHeight();
            float maxScroll = Math.max(0f, total - contentH);
            scroll = Math.max(0f, Math.min(maxScroll, scroll - wheel * 16f));
        }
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
        TextInput friends = friendsPanel.getCapturingText();
        if (friends != null) return friends;
        for (Widget widget : widgets.values()) {
            TextInput input = widget.getCapturingText();
            if (input != null) return input;
        }
        return null;
    }

    private BindWidget findCapturingBind() {
        for (BindWidget bind : binds.values()) {
            if (bind.isCapturing()) return bind;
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
        ImGuiTheme.setActive(false);
        animation.reset();
        Popups.close();
        TwoCrit.scheduleSave();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private int dimColor() {
        HUD hud = HUD.get();
        int alpha = hud == null ? 153 : hud.getBgDimAlpha();
        return (alpha << 24) | 0x000000;
    }

    private static final class TabRect {

        final int index;
        final float x;
        final float y;
        final float width;
        final float height;

        TabRect(int index, float x, float y, float width, float height) {
            this.index = index;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    private static final class Region {

        final int type;
        final int index;
        final Module module;
        final Widget widget;
        final BindWidget bind;
        final float x;
        final float y;
        final float width;
        final float height;

        private Region(int type, int index, Module module, Widget widget, BindWidget bind,
                       float x, float y, float width, float height) {
            this.type = type;
            this.index = index;
            this.module = module;
            this.widget = widget;
            this.bind = bind;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        static Region tab(int index, float x, float y, float width, float height) {
            return new Region(REGION_TAB, index, null, null, null, x, y, width, height);
        }

        static Region module(Module module, float x, float y, float width, float height) {
            return new Region(REGION_MODULE, -1, module, null, null, x, y, width, height);
        }

        static Region simple(int type, Module module, float x, float y,
                             float width, float height) {
            return new Region(type, -1, module, null, null, x, y, width, height);
        }

        static Region widget(Widget widget, float x, float y, float width, float height) {
            return new Region(REGION_WIDGET, -1, null, widget, null, x, y, width, height);
        }

        static Region bind(BindWidget bind, float x, float y, float width, float height) {
            return new Region(REGION_BIND, -1, null, null, bind, x, y, width, height);
        }

        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + width && my >= y && my <= y + height;
        }
    }
}
