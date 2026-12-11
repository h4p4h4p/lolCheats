package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * Removes the small client-side cooldowns that vanilla starts after an action.
 *
 * <p>No Click Delay keeps {@code Minecraft.leftClickCounter} at zero, so a click that lands on
 * the mouse is sent in the same tick. The field is private in 1.8.9, so it is reached
 * reflectively with both its MCP and SRG names. The SRG name must stay the left-click one:
 * {@code field_71467_ac} is {@code rightClickDelayTimer}, the placement delay that FastPlace and
 * the click arbiter deal with, so using it here would remove the wrong (right-click) delay.</p>
 *
 * <p>No Jump Delay keeps {@code EntityLivingBase.jumpTicks} at zero, so holding the jump key
 * jumps every tick instead of waiting out vanilla's ten-tick hold delay. The field is private
 * as well, so it is reached the same way.</p>
 */
public class DelayRemovers extends Module {

    private final BooleanSetting noClickDelaySetting =
            new BooleanSetting("No Click Delay", true);
    private final BooleanSetting noJumpDelaySetting =
            new BooleanSetting("No Jump Delay", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private Field leftClickCounter;
    private Field jumpTicks;
    private boolean clickFailed;
    private boolean jumpFailed;

    public DelayRemovers() {
        super("DelayRemovers", Category.PLAYER);
        settings.add(noClickDelaySetting);
        settings.add(noJumpDelaySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        if (noClickDelaySetting.getValue() && !clickFailed) {
            if (leftClickCounter == null) {
                try {
                    leftClickCounter = ReflectionHelper.findField(Minecraft.class,
                            "leftClickCounter", "field_71429_W");
                    leftClickCounter.setAccessible(true);
                } catch (Throwable missing) {
                    clickFailed = true;
                }
            }
            if (leftClickCounter != null) {
                try {
                    leftClickCounter.setInt(mc, 0);
                } catch (Throwable ignored) {
                    clickFailed = true;
                }
            }
        }

        if (noJumpDelaySetting.getValue() && !jumpFailed && mc.thePlayer != null) {
            if (jumpTicks == null) {
                try {
                    jumpTicks = ReflectionHelper.findField(EntityLivingBase.class,
                            "jumpTicks", "field_70773_bE");
                    jumpTicks.setAccessible(true);
                } catch (Throwable missing) {
                    jumpFailed = true;
                }
            }
            if (jumpTicks != null) {
                try {
                    jumpTicks.setInt(mc.thePlayer, 0);
                } catch (Throwable ignored) {
                    jumpFailed = true;
                }
            }
        }
    }

    @Override
    public void onEnable() {
        clickFailed = false;
        jumpFailed = false;
    }

    @Override
    public void onDisable() {
    }
}
