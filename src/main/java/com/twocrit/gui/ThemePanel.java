package com.twocrit.gui;

import com.twocrit.module.Category;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;

/**
 * The Theme section. It holds a preview plate for the theme selection that will be filled in
 * when the theme artwork is supplied. Until then it shows a neutral placeholder.
 */
final class ThemePanel implements GuiSection {

    private static final ResourceLocation PREVIEW =
            new ResourceLocation("twocrit", "textures/gui/theme.png");

    private final Minecraft mc = Minecraft.getMinecraft();
    private float x;
    private float y;
    private float width;
    private boolean previewChecked;
    private boolean previewPresent;

    @Override
    public String getName() {
        return "Theme";
    }

    @Override
    public Category getCategory() {
        return null;
    }

    @Override
    public void setPosition(float x, float y) {
        this.x = x;
        this.y = y;
    }

    @Override
    public void setForcedWidth(float width) {
        this.width = width;
    }

    @Override
    public void draw(float mx, float my) {
        if (!previewChecked) {
            previewChecked = true;
            try {
                mc.getResourceManager().getResource(PREVIEW);
                previewPresent = true;
            } catch (IOException ignored) {
                previewPresent = false;
            }
        }

        float height = Math.min(180.0f, Math.max(40.0f, guiHeight() - 16.0f));
        RenderUtil.drawRoundedRect(x + 8.0f, y + 8.0f, width - 16.0f, height, 6.0f,
                Theme.HEADER_BG);

        if (previewPresent) {
            RenderUtil.drawTexture(PREVIEW, x + 10.0f, y + 10.0f, width - 20.0f,
                    height - 4.0f, 0xFFFFFFFF);
        } else {
            String text = "Theme preview";
            RenderUtil.drawGuiString(text,
                    x + width / 2.0f - RenderUtil.getGuiTextWidth(text) / 2.0f,
                    RenderUtil.guiTextY(y + 8.0f, height), Theme.TEXT_FAINT);
        }
    }

    private float guiHeight() {
        return Minecraft.getMinecraft().currentScreen instanceof ClickGUI
                ? ((ClickGUI) Minecraft.getMinecraft().currentScreen).getMaxPanelHeight()
                : 180.0f;
    }

    @Override
    public boolean contains(float mx, float my) {
        return mx >= x && mx <= x + width && my >= y && my <= y + guiHeight();
    }

    @Override
    public boolean onClick(float mx, float my, int button) {
        return false;
    }

    @Override
    public void scrollBy(float amount) {
    }

    @Override
    public void stopScrollbarDrag() {
    }

    @Override
    public boolean showsEmptyState() {
        return false;
    }
}
