package com.potassium.module;

import com.potassium.settings.SliderSetting;
import com.potassium.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Augustus's Ambiance: the client's own time of day, rain and thunder, without asking the
 * server for any of them. The server's {@code S03PacketTimeUpdate} is dropped so the world does
 * not snap back every second, and the original weather is put back when the module is turned
 * off.
 */
public class Ambiance extends Module {

    private static final String LISTENER = "Ambiance";

    private final SliderSetting timeSetting =
            new SliderSetting("Time", 1900, 0, 24000, 0);
    private final SliderSetting timeSpeedSetting =
            new SliderSetting("Time Speed", 0, 0, 100, 1);
    private final SliderSetting rainSetting =
            new SliderSetting("Rain", 0, 0, 1, 0.01);
    private final SliderSetting thunderSetting =
            new SliderSetting("Thunder", 0, 0, 1, 0.01);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final PacketBus.Listener listener = event -> {
        if (event.packet() instanceof S03PacketTimeUpdate) event.cancel();
    };

    private double counter;
    private float savedRain;
    private float savedThunder;
    private boolean subscribed;

    public Ambiance() {
        super("Ambiance", Category.RENDER);
        settings.add(timeSetting);
        settings.add(timeSpeedSetting);
        settings.add(rainSetting);
        settings.add(thunderSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.theWorld == null) return;

        counter = timeSpeedSetting.getValue() > 0.0D
                ? counter + timeSpeedSetting.getValue() : 0.0D;
        if (counter > 24000.0D) counter = 0.0D;
        mc.theWorld.setWorldTime((long) (timeSetting.getValue() + counter));
        mc.theWorld.setRainStrength((float) rainSetting.getValue());
        mc.theWorld.setThunderStrength((float) thunderSetting.getValue());
    }

    @Override
    public void onEnable() {
        counter = 0.0D;
        if (mc.theWorld != null) {
            savedRain = mc.theWorld.getRainStrength(1.0F);
            savedThunder = mc.theWorld.getThunderStrength(1.0F);
        }
        if (!subscribed) {
            subscribed = true;
            PacketBus.subscribe(LISTENER, PacketBus.Direction.INBOUND, 0, listener);
        }
    }

    @Override
    public void onDisable() {
        if (subscribed) {
            subscribed = false;
            PacketBus.unsubscribe(LISTENER);
        }
        counter = 0.0D;
        if (mc.theWorld != null) {
            mc.theWorld.setRainStrength(savedRain);
            mc.theWorld.setThunderStrength(savedThunder);
        }
    }
}
