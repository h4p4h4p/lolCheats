package com.twocrit.module;

import com.twocrit.settings.SliderSetting;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Holds the client's world time at the chosen value.
 *
 * <p>The Time slider sets the client world time every tick. Server time updates are dropped
 * while the module is on, so the sky does not jump back to the server's time. Disabling the
 * module restores the time the world had when it was enabled.</p>
 */
public class TimeChanger extends Module {

    private static final String LISTENER = "TimeChanger";

    private final SliderSetting timeSetting =
            new SliderSetting("Time", 6000, 0, 24000, 1000);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Read by the packet listener on the Netty thread. */
    private volatile boolean active;
    private WorldClient lastWorld;
    private long previousTime;
    private boolean hasPreviousTime;

    public TimeChanger() {
        super("TimeChanger", Category.VISUALS);
        settings.add(timeSetting);
        PacketBus.subscribe(LISTENER, PacketBus.Direction.INBOUND, 0, event -> {
            if (!active) return;
            if (event.packet() instanceof S03PacketTimeUpdate) event.cancel();
        });
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!active || mc.theWorld == null) return;

        if (mc.theWorld != lastWorld) {
            lastWorld = mc.theWorld;
            previousTime = mc.theWorld.getWorldTime();
            hasPreviousTime = true;
        }
        mc.theWorld.setWorldTime(Math.round(timeSetting.getValue()));
    }

    @Override
    public void onEnable() {
        active = true;
        lastWorld = mc.theWorld;
        hasPreviousTime = mc.theWorld != null;
        previousTime = hasPreviousTime ? mc.theWorld.getWorldTime() : 0L;
        if (mc.theWorld != null) {
            mc.theWorld.setWorldTime(Math.round(timeSetting.getValue()));
        }
    }

    @Override
    public void onDisable() {
        active = false;
        if (mc.theWorld != null && mc.theWorld == lastWorld && hasPreviousTime) {
            mc.theWorld.setWorldTime(previousTime);
        }
        hasPreviousTime = false;
        previousTime = 0L;
        lastWorld = null;
    }
}
