package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.command.CommandManager;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.StringSetting;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a list of modules off when the server flags movement, when the world changes, or when
 * the player dies. The module list is a comma-separated text row.
 */
public class AutoDisable extends Module {

    private final BooleanSetting onFlagSetting = new BooleanSetting("On Flag", true);
    private final BooleanSetting onWorldChangeSetting = new BooleanSetting("On World Change", false);
    private final BooleanSetting onDeathSetting = new BooleanSetting("On Death", false);
    private final StringSetting modulesSetting =
            new StringSetting("Modules", "Aura, Scaffold, Flight, Speed");

    private final Minecraft mc = Minecraft.getMinecraft();
    private World lastWorld;
    private boolean wasDead;
    private boolean listening;

    public AutoDisable() {
        super("AutoDisable", Category.PLAYER);
        settings.add(onFlagSetting);
        settings.add(onWorldChangeSetting);
        settings.add(onDeathSetting);
        settings.add(modulesSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null) {
            lastWorld = null;
            wasDead = false;
            return;
        }

        boolean firstWorld = lastWorld == null;
        if (mc.theWorld != lastWorld) {
            lastWorld = mc.theWorld;
            wasDead = false;
            if (!firstWorld && onWorldChangeSetting.getValue()) disableListed("world change");
            return;
        }

        boolean dead = mc.thePlayer.isDead || mc.thePlayer.getHealth() <= 0.0F;
        if (dead && !wasDead && onDeathSetting.getValue()) disableListed("death");
        wasDead = dead;

        if (listening) return;
        listening = true;
        PacketBus.subscribe("AutoDisable", PacketBus.Direction.INBOUND, 0, this::onPacket);
    }

    private void onPacket(PacketBus.Event event) {
        if (!onFlagSetting.getValue()) return;
        if (!(event.packet() instanceof S08PacketPlayerPosLook)) return;
        // The listener runs on the network thread; the module list belongs to the client.
        mc.addScheduledTask(() -> {
            if (isEnabled()) disableListed("flag");
        });
    }

    /** Turns off every listed module that is on, then reports once. */
    private void disableListed(String reason) {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) return;
        List<String> turnedOff = new ArrayList<>();
        for (String name : modulesSetting.getValue().split(",")) {
            Module module = TwoCrit.INSTANCE.moduleManager.getModule(name.trim());
            if (module == null || module == this || !module.isEnabled()) continue;
            module.setEnabled(false);
            turnedOff.add(module.getName());
        }
        if (!turnedOff.isEmpty()) {
            CommandManager.sendMessage("\u00a7e[AutoDisable] Turned off for " + reason + ": \u00a7c"
                    + String.join(", ", turnedOff));
        }
    }

    @Override
    public void onEnable() {
        lastWorld = mc.theWorld;
        wasDead = false;
        listening = false;
    }

    @Override
    public void onDisable() {
        PacketBus.unsubscribe("AutoDisable");
        listening = false;
        lastWorld = null;
        wasDead = false;
    }
}
