package com.twocrit.module;

import com.twocrit.settings.KeySetting;
import com.twocrit.settings.StringSetting;
import com.twocrit.util.BindKeys;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Three key slots, each sending one chat line or command. A line that starts with a slash is
 * a command. The key fires once per press, never while a screen is open, so typing in chat
 * cannot trigger a macro.
 */
public class Macros extends Module {

    private static final int SLOTS = 3;

    private final KeySetting key1 = new KeySetting("Key 1", KeySetting.NONE);
    private final StringSetting text1 = new StringSetting("Text 1", "");
    private final KeySetting key2 = new KeySetting("Key 2", KeySetting.NONE);
    private final StringSetting text2 = new StringSetting("Text 2", "");
    private final KeySetting key3 = new KeySetting("Key 3", KeySetting.NONE);
    private final StringSetting text3 = new StringSetting("Text 3", "");

    private final KeySetting[] keys = {key1, key2, key3};
    private final StringSetting[] texts = {text1, text2, text3};
    private final boolean[] down = new boolean[SLOTS];

    private final Minecraft mc = Minecraft.getMinecraft();

    public Macros() {
        super("Macros", Category.PLAYER);
        settings.add(key1);
        settings.add(text1);
        settings.add(key2);
        settings.add(text2);
        settings.add(key3);
        settings.add(text3);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) {
            releaseAll();
            return;
        }
        // A key press in chat or a menu is typing, not a macro.
        if (mc.currentScreen != null) {
            releaseAll();
            return;
        }
        if (mc.thePlayer == null || mc.theWorld == null) return;

        for (int i = 0; i < SLOTS; i++) {
            KeySetting key = keys[i];
            if (!key.isBound()) {
                down[i] = false;
                continue;
            }
            boolean pressed = BindKeys.isDown(key.getValue());
            if (pressed && !down[i]) send(texts[i]);
            down[i] = pressed;
        }
    }

    private void send(StringSetting text) {
        String message = text.getValue();
        if (message == null || message.trim().isEmpty()) return;
        if (mc.thePlayer != null) mc.thePlayer.sendChatMessage(message.trim());
    }

    private void releaseAll() {
        for (int i = 0; i < SLOTS; i++) down[i] = false;
    }

    /** Macros has its own three key slots, so the module itself has no toggle bind. */
    @Override
    public boolean canBind() {
        return false;
    }

    @Override
    public void onEnable() {
        releaseAll();
    }

    @Override
    public void onDisable() {
        releaseAll();
    }
}
