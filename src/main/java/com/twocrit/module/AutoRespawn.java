package com.twocrit.module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiGameOver;
import net.minecraft.network.play.client.C16PacketClientStatus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Sends the respawn request as soon as the player dies.
 *
 * <p>Brutality's AutoRespawn sends {@code C16PacketClientStatus} with PERFORM_RESPAWN while the
 * player is dead. Moon's module does the same. Vanilla only sends that packet when the Respawn
 * button is pressed, so the death screen stays up until the player clicks it. This module sends
 * the request once per death and closes the death screen, which is the same pair of actions
 * the vanilla button performs. The "once per death" flag is cleared when the player is alive
 * again, so a server that refuses the first request still gets one more on the next death.</p>
 */
public class AutoRespawn extends Module {

    private final Minecraft mc = Minecraft.getMinecraft();
    /** True after the request went out for the current death. */
    private boolean sent;

    public AutoRespawn() {
        super("AutoRespawn", Category.PLAYER);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null) {
            sent = false;
            return;
        }

        boolean dead = !player.isEntityAlive() || player.getHealth() <= 0.0F;
        if (!dead) {
            sent = false;
            return;
        }

        if (sent) return;
        sent = true;

        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C16PacketClientStatus(
                    C16PacketClientStatus.EnumState.PERFORM_RESPAWN));
        }
        // Vanilla's Respawn button sends the packet and then closes this screen.
        if (mc.currentScreen instanceof GuiGameOver) {
            mc.displayGuiScreen(null);
        }
    }

    @Override
    public void onEnable() {
        sent = false;
    }

    @Override
    public void onDisable() {
        sent = false;
    }
}
