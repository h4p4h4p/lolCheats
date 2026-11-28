package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;

import java.util.EnumSet;
import java.util.Set;

/**
 * LiquidBounce's NoRotateSet, ported to Potassium as NoRotate.
 *
 * <p>LiquidBounce saves the player's rotation immediately before
 * {@code NetHandlerPlayClient.handlePlayerPosLook} applies the server's {@code S08PacketPlayerPosLook},
 * then restores it after the position change, so a teleport or a lag-back moves the player but
 * never snaps the camera. Its {@code shouldModify} guard also lets the first rotation after spawn
 * through when IgnoreOnSpawn is off.</p>
 *
 * <p>Potassium has no mixin loader, so the same effect is applied one step earlier: the bus sees
 * the S08 before the handler does, and the packet is replaced with one that carries the saved
 * rotation and no relative-rotation flags. The handler therefore applies the player's own angles,
 * and the confirmation packet it sends back already tells the server the same rotation. That is
 * LiquidBounce's restore and its outgoing rotation packet in one step; its rotation scheduler,
 * {@code AffectRotation} and {@code TicksUntilStart} exist to smooth the server-side rotation
 * afterwards, which is unnecessary when the confirmation never carries the forced angles.</p>
 */
public class NoRotate extends Module {

    private static final String LISTENER = "NoRotate";

    private final BooleanSetting ignoreOnSpawnSetting =
            new BooleanSetting("Ignore On Spawn", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** LiquidBounce's savedRotation, captured before the server packet is applied. */
    private float savedYaw;
    private float savedPitch;

    private final PacketBus.Listener listener = event -> {
        if (!isEnabled() || !(event.packet() instanceof S08PacketPlayerPosLook)) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        // LiquidBounce's shouldModify: an initial spawn rotation is allowed through.
        if (ignoreOnSpawnSetting.getValue() && player.ticksExisted == 0) return;

        S08PacketPlayerPosLook packet = (S08PacketPlayerPosLook) event.packet();
        savedYaw = player.rotationYaw;
        savedPitch = player.rotationPitch;

        // The rotation flags make the handler add the packet's angles to the player's own; drop
        // them so the absolute angles below are applied as they are.
        Set<S08PacketPlayerPosLook.EnumFlags> flags =
                EnumSet.noneOf(S08PacketPlayerPosLook.EnumFlags.class);
        flags.addAll(packet.func_179834_f());
        flags.remove(S08PacketPlayerPosLook.EnumFlags.Y_ROT);
        flags.remove(S08PacketPlayerPosLook.EnumFlags.X_ROT);

        event.replace(new S08PacketPlayerPosLook(packet.getX(), packet.getY(), packet.getZ(),
                savedYaw, savedPitch, flags));
    };

    private boolean subscribed;

    public NoRotate() {
        super("NoRotate", Category.PLAYER);
        settings.add(ignoreOnSpawnSetting);
    }

    @Override
    public void onEnable() {
        if (subscribed) return;
        subscribed = true;
        PacketBus.subscribe(LISTENER, PacketBus.Direction.INBOUND, 0, listener);
    }

    @Override
    public void onDisable() {
        if (!subscribed) return;
        subscribed = false;
        PacketBus.unsubscribe(LISTENER);
    }
}
