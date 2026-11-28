package com.potassium.module;

import com.potassium.gui.ClickGUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

/**
 * Keeps the movement keys live while a container or menu is open.
 *
 * <p>Vanilla only refreshes the key bindings while no screen is up, so opening an inventory
 * freezes the body. This re-sets the six movement bindings from the keyboard every tick while a
 * screen is showing. Screens that read the keyboard as text are left alone: chat and the
 * ClickGUI's search box would otherwise walk the player with every typed letter.</p>
 */
public class InvMove extends Module {

    private final Minecraft mc = Minecraft.getMinecraft();

    public InvMove() {
        super("InvMove", Category.MOVEMENT);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled() || mc.thePlayer == null) return;
        if (!shouldMove()) return;

        press(mc.gameSettings.keyBindForward);
        press(mc.gameSettings.keyBindBack);
        press(mc.gameSettings.keyBindLeft);
        press(mc.gameSettings.keyBindRight);
        press(mc.gameSettings.keyBindJump);
        press(mc.gameSettings.keyBindSneak);
    }

    private boolean shouldMove() {
        if (mc.currentScreen == null) return false;
        // Typing belongs to the screen; a key that moves the body must not also write text.
        return !(mc.currentScreen instanceof GuiChat)
                && !(mc.currentScreen instanceof ClickGUI);
    }

    private static void press(KeyBinding binding) {
        if (binding == null) return;
        int code = binding.getKeyCode();
        if (code <= 0) return;
        KeyBinding.setKeyBindState(code, Keyboard.isKeyDown(code));
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        // Hand the bindings back to vanilla instead of leaving a key stuck down.
        KeyBinding.unPressAllKeys();
    }
}
