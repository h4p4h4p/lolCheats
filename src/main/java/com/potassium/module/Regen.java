package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Augustus's Regen: while the food bar is above the minimum and health is below the target,
 * flood the server with bare {@code C03PacketPlayer} movement packets. Some servers process each
 * of those as a movement step and their custom regeneration follows the packet stream rather
 * than the vanilla eighty-tick food timer, which is what the module is for.
 *
 * <p>What it does not do: vanilla regeneration, and NoCheatPlus in particular, is server-side
 * tick based. NCP's {@code fight.fastheal} check enforces a minimum interval between health
 * gains and its {@code net.packetfrequency}/{@code moving.morepackets} checks treat roughly 22
 * movement packets per second as legitimate, so the Augustus default of 100 packets per tick is
 * detected almost immediately there. Ground Check sends the player's real on-ground flag instead
 * of always claiming ground, which is the less obvious of the two packet shapes.</p>
 */
public class Regen extends Module {

    private final SliderSetting healthSetting =
            new SliderSetting("Health", 20, 0, 20, 1);
    private final SliderSetting hungerSetting =
            new SliderSetting("Min Hunger", 5, 0, 20, 1);
    private final SliderSetting packetsSetting =
            new SliderSetting("Packets", 100, 0, 200, 1);
    private final BooleanSetting groundCheckSetting =
            new BooleanSetting("Ground Check", false);
    /** Not in Augustus: spreads the burst over time so the packet rate can be kept sane. */
    private final SliderSetting delaySetting =
            new SliderSetting("Delay", 0, 0, 1000, 10);

    private final Minecraft mc = Minecraft.getMinecraft();
    private long lastBurst;

    public Regen() {
        super("Regen", Category.PLAYER);
        settings.add(healthSetting);
        settings.add(hungerSetting);
        settings.add(packetsSetting);
        settings.add(groundCheckSetting);
        settings.add(delaySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null) return;
        if (player.getFoodStats().getFoodLevel() <= hungerSetting.getValue()) return;
        if (player.getHealth() >= healthSetting.getValue()) return;

        long now = System.currentTimeMillis();
        if (now - lastBurst < (long) delaySetting.getValue()) return;
        lastBurst = now;

        int packets = (int) Math.round(packetsSetting.getValue());
        for (int i = 0; i < packets; i++) {
            boolean ground = groundCheckSetting.getValue() && player.onGround;
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer(ground));
        }
    }

    @Override
    public void onEnable() {
        lastBurst = 0L;
    }

    @Override
    public void onDisable() {
        lastBurst = 0L;
    }
}
