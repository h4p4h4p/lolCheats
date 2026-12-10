package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.GuiFont;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Toast notifications for module state changes and for module status lines.
 *
 * <p>Module toggles are picked up by comparing every module's enabled state at the end of
 * each tick, so a bind, the ClickGUI and a module switching itself off are all covered
 * without every module needing to know about this one. The first tick after enabling only
 * snapshots the state, so switching Notifications on does not announce the whole client.</p>
 *
 * <p>Flight's Rewound status lines used to print to chat. They now go through
 * {@link #status(String)}: a toast while this module is on, and the old chat message when
 * it is off, so the information is never lost.</p>
 */
public class Notifications extends Module {

    private static final long SLIDE_MS = 150L;
    private static final long FADE_MS = 300L;
    private static final int MAX_TOASTS = 6;
    /** The toast text is drawn larger than the rest of the HUD, so the plate scales with it. */
    private static final float TOAST_TEXT_SCALE = 1.35f;
    private static final float TOAST_HEIGHT = 21.0f;
    private static final float TOAST_GAP = 5.0f;
    private static final float TOAST_PADDING = 24.0f;
    private static final float RIGHT_MARGIN = 6.0f;
    // Clear of the hotbar, whose top edge sits about 22 px above the bottom at GUI scale 2.
    private static final float BOTTOM_MARGIN = 26.0f;

    private static final int ENABLED_COLOR = 0xFF63D471;
    private static final int DISABLED_COLOR = 0xFFE05C5C;
    private static final int TOAST_BG = 0xE613151B;

    private final BooleanSetting enabledSetting = new BooleanSetting("Enabled Modules", true);
    private final BooleanSetting disabledSetting = new BooleanSetting("Disabled Modules", true);
    private final BooleanSetting statusSetting = new BooleanSetting("Status Messages", true);
    private final SliderSetting durationSetting = new SliderSetting("Duration",
            2.6D, 1.0D, 6.0D, 0.1D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<Toast> toasts = new ArrayList<>();
    private final Map<Module, Boolean> lastEnabled = new IdentityHashMap<>();
    private boolean primed;
    private long lastOverlayAt;

    public Notifications() {
        super("Notifications", Category.RENDER);
        settings.add(enabledSetting);
        settings.add(disabledSetting);
        settings.add(statusSetting);
        settings.add(durationSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public void onEnable() {
        toasts.clear();
        lastEnabled.clear();
        lastOverlayAt = 0L;
        // The first tick snapshots what is already on instead of announcing it.
        primed = false;
    }

    @Override
    public void onDisable() {
        toasts.clear();
        lastEnabled.clear();
        lastOverlayAt = 0L;
        primed = false;
    }

    /**
     * A module status line, from Flight's Rewound phases. Falls back to chat while this module
     * or its status setting is off, which is exactly the old behaviour.
     */
    public static void status(String text) {
        Notifications notifications = instance();
        if (notifications != null && notifications.isEnabled()) {
            // While Notifications owns the status lines, switching the setting off silences
            // them instead of falling back to the chat spam the module replaced.
            if (notifications.statusSetting.getValue()) notifications.push(text, Theme.ACCENT);
            return;
        }
        Minecraft client = Minecraft.getMinecraft();
        if (client.ingameGUI == null) return;
        client.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(text));
    }

    private static Notifications instance() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return null;
        Module module = TwoCrit.INSTANCE.moduleManager.getModule("Notifications");
        return module instanceof Notifications ? (Notifications) module : null;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return;

        if (!primed) {
            for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
                lastEnabled.put(module, module.isEnabled());
            }
            primed = true;
            return;
        }

        for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
            boolean now = module.isEnabled();
            Boolean before = lastEnabled.put(module, now);
            if (before == null || before == now || module == this) continue;
            if (!module.isPersistentEnabled()) continue;
            if (now ? !enabledSetting.getValue() : !disabledSetting.getValue()) continue;
            push(NameFormat.module(module) + (now ? " enabled" : " disabled"),
                    now ? ENABLED_COLOR : DISABLED_COLOR);
        }
    }

    private void push(String text, int color) {
        if (text == null || text.isEmpty()) return;
        toasts.add(new Toast(text, color, System.currentTimeMillis()));
        while (toasts.size() > MAX_TOASTS) toasts.remove(0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || mc.thePlayer == null || mc.gameSettings.hideGUI) return;

        long now = System.currentTimeMillis();
        if (lastOverlayAt == 0L) lastOverlayAt = now;
        long elapsed = Math.max(0L, now - lastOverlayAt);
        lastOverlayAt = now;

        if (mc.currentScreen != null) {
            // Screens draw over the HUD. Hold the toasts' age while one is open, so a module
            // toggled from the ClickGUI is still announced once the menu closes.
            for (Toast toast : toasts) toast.createdAt += elapsed;
            return;
        }

        long life = Math.max(500L, Math.round(durationSetting.getValue() * 1000.0D));
        toasts.removeIf(toast -> now - toast.createdAt >= life);
        if (toasts.isEmpty()) return;

        ScaledResolution resolution = new ScaledResolution(mc);
        float screenWidth = resolution.getScaledWidth();
        float screenHeight = resolution.getScaledHeight();
        float y = screenHeight - BOTTOM_MARGIN;

        RenderUtil.resetUiAlpha();
        float previousScale = RenderUtil.getGuiTextScale();
        RenderUtil.setGuiTextScale(TOAST_TEXT_SCALE);
        GuiFont.beginBatch();
        try {
            // Newest sits at the bottom; older toasts stack upwards.
            for (int i = toasts.size() - 1; i >= 0; i--) {
                Toast toast = toasts.get(i);
                long age = now - toast.createdAt;
                float fade = age > life - FADE_MS ? (life - age) / (float) FADE_MS : 1.0f;
                fade = Math.max(0.0f, Math.min(1.0f, fade));
                float slide = (1.0f - Math.min(1.0f, age / (float) SLIDE_MS)) * 12.0f;

                float width = RenderUtil.getGuiTextWidth(toast.text) + TOAST_PADDING;
                float x = Math.max(4.0f, screenWidth - RIGHT_MARGIN - width + slide);
                float top = y - TOAST_HEIGHT;

                // Square plates: a zero radius keeps the fan a rectangle with no corner arcs.
                RenderUtil.drawRoundedRect(x, top, width, TOAST_HEIGHT, 0.0f,
                        RenderUtil.withAlpha(TOAST_BG, fade));
                RenderUtil.drawRoundedRect(x + 7.0f, top + 5.0f, 3.0f, TOAST_HEIGHT - 10.0f,
                        0.0f, RenderUtil.withAlpha(toast.color, fade));
                RenderUtil.drawGuiStringShadow(toast.text, x + 15.0f,
                        RenderUtil.guiTextY(top, TOAST_HEIGHT),
                        RenderUtil.withAlpha(Theme.TEXT, fade));

                y -= TOAST_HEIGHT + TOAST_GAP;
            }
        } finally {
            GuiFont.endBatch();
            RenderUtil.setGuiTextScale(previousScale);
        }
    }

    private static final class Toast {

        private final String text;
        private final int color;
        private long createdAt;

        private Toast(String text, int color, long createdAt) {
            this.text = text;
            this.color = color;
            this.createdAt = createdAt;
        }
    }
}
