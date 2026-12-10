package com.twocrit.module;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * NoClickDelay: removes the left-click cooldown ({@code Minecraft.leftClickCounter}) so a click
 * that lands on the mouse is sent the same tick. The field is private in 1.8.9, so it is reached
 * reflectively with both its MCP and SRG names. The SRG name must stay the left-click one:
 * {@code field_71467_ac} is {@code rightClickDelayTimer}, the placement delay that FastPlace and
 * the click arbiter deal with, so using it here would remove the wrong (right-click) delay.
 */
public class NoClickDelay extends Module {

    private final Minecraft mc = Minecraft.getMinecraft();
    private Field leftClickCounter;
    private boolean failed;

    public NoClickDelay() {
        super("NoClickDelay", Category.COMBAT);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled() || failed) return;
        if (leftClickCounter == null) {
            try {
                leftClickCounter = ReflectionHelper.findField(Minecraft.class,
                        "leftClickCounter", "field_71429_W");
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
