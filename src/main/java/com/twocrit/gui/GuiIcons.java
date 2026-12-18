package com.twocrit.gui;

import com.twocrit.module.Category;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;
import java.util.Locale;

/**
 * The menu's section and brand icons. They are baked white so the caller can tint them with
 * the label colour; a missing file leaves that label text-only.
 */
final class GuiIcons {

    private static final Minecraft MC = Minecraft.getMinecraft();
    private static final ResourceLocation[] CATEGORY_ICONS =
            new ResourceLocation[Category.values().length];
    private static final ResourceLocation TARGETS_ICON = findIcon("targets");
    private static final ResourceLocation LOGO_ICON = find("textures/gui/lolcheats-icon.png");

    static {
        for (Category category : Category.values()) {
            CATEGORY_ICONS[category.ordinal()] = findIcon(category.name());
        }
    }

    private GuiIcons() {
    }

    /** The icon for a category, or null when that file is missing. */
    static ResourceLocation forCategory(Category category) {
        return category == null ? null : CATEGORY_ICONS[category.ordinal()];
    }

    /** The icon for a menu section; Targets has no category, so it has its own file. */
    static ResourceLocation forSection(GuiSection section) {
        if (section == null) return null;
        if (section instanceof TargetsPanel) return TARGETS_ICON;
        return forCategory(section.getCategory());
    }

    static ResourceLocation targets() {
        return TARGETS_ICON;
    }

    /** The sparkle mark cut from the logo; the title bars show it beside the client name. */
    static ResourceLocation logoIcon() {
        return LOGO_ICON;
    }

    private static ResourceLocation findIcon(String name) {
        return find("textures/gui/categories/" + name.toLowerCase(Locale.ROOT) + ".png");
    }

    private static ResourceLocation find(String path) {
        ResourceLocation icon = new ResourceLocation("lolcheats", path);
        try {
            MC.getResourceManager().getResource(icon);
            return icon;
        } catch (IOException ignored) {
            return null;
        }
    }
}
