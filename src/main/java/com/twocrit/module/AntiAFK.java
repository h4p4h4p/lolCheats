package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Random;

/**
 * Keeps the player from being kicked for idling: every interval the module jumps, swings,
 * taps sneak or makes a small mouse movement, so the server keeps seeing activity.
 */
public class AntiAFK extends Module {

    private final SliderSetting intervalSetting =
            new SliderSetting("Interval (s)", "Interval", 30, 5, 300, 1);
    private final BooleanSetting jumpSetting = new BooleanSetting("Jump", true);
    private final BooleanSetting swingSetting = new BooleanSetting("Swing", true);
    private final BooleanSetting sneakSetting = new BooleanSetting("Sneak", true);
    private final BooleanSetting lookSetting = new BooleanSetting("Look", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Random random = new Random();

    private int ticksUntilAction;
    private int sneakTicks;
    private boolean sneakPressed;

    public AntiAFK() {
        super("AntiAFK", Category.PLAYER);
        settings.add(intervalSetting);
        settings.add(jumpSetting);
        settings.add(swingSetting);
        settings.add(sneakSetting);
        settings.add(lookSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null) {
            releaseSneak();
            return;
        }
        if (mc.currentScreen != null) return;

        if (sneakPressed) {
            if (--sneakTicks <= 0) releaseSneak();
            return;
        }

        if (--ticksUntilAction > 0) return;
        ticksUntilAction = (int) Math.max(20.0D, intervalSetting.getValue() * 20.0D);

        if (jumpSetting.getValue() && player.onGround) player.jump();
        if (swingSetting.getValue()) player.swingItem();
        if (lookSetting.getValue()) {
            player.rotationYaw += random.nextFloat() * 20.0F - 10.0F;
            player.rotationPitch = Math.max(-90.0F,
                    Math.min(90.0F, player.rotationPitch + random.nextFloat() * 8.0F - 4.0F));
        }
        if (sneakSetting.getValue()) pressSneak();
    }

    private void pressSneak() {
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        if (key <= 0 || key >= 256) return;
        KeyBinding.setKeyBindState(key, true);
        sneakPressed = true;
        sneakTicks = 4;
    }

    private void releaseSneak() {
        if (!sneakPressed) return;
        sneakPressed = false;
        sneakTicks = 0;
        int key = mc.gameSettings.keyBindSneak.getKeyCode();
        if (key > 0 && key < 256) KeyBinding.setKeyBindState(key, false);
    }

    @Override
    public void onEnable() {
        ticksUntilAction = (int) Math.max(20.0D, intervalSetting.getValue() * 20.0D);
        sneakTicks = 0;
        sneakPressed = false;
    }

    @Override
    public void onDisable() {
        releaseSneak();
        ticksUntilAction = 0;
    }
}
