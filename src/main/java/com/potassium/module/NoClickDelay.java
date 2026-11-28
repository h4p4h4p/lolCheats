package com.potassium.module;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * No Click Delay: removes vanilla's ten-tick attack cooldown ({@code Minecraft.leftClickCounter})
 * so a click that lands on the mouse is sent the same tick. The field is private in 1.8.9, so it
 * is reached reflectively with both its MCP and SRG names.
 */
public class NoClickDelay extends Module {

    private final Minecraft mc = Minecraft.getMinecraft();
    private Field leftClickCounter;
    private boolean failed;

    public NoClickDelay() {
        super("No Click Delay", Category.COMBAT);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled() || failed) return;
        if (leftClickCounter == null) {
            try {
                leftClickCounter = ReflectionHelper.findField(Minecraft.class,
                        "leftClickCounter", "field_71467_ac");
                leftClickCounter.setAccessible(true);
            } catch (Throwable missing) {
                failed = true;
                return;
            }
        }
        try {
            leftClickCounter.setInt(mc, 0);
        } catch (Throwable ignored) {
            failed = true;
        }
    }

    @Override
    public void onEnable() {
        failed = false;
    }

    @Override
    public void onDisable() {
    }
}
