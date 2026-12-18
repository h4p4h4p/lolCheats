package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Stops the two pushes the client can reach without a patched entity class.
 *
 * <p>Entities: vanilla scales every collision push by {@code entityCollisionReduction}; the
 * field is set to 1 for our player, so another player or mob walking into us adds no velocity.
 * The value is saved when the module turns on and put back when it turns off.</p>
 *
 * <p>Sinking: while in water or lava with no jump or sneak held, a downward motion is zeroed,
 * the same rule FDP uses. Water flow still moves the player; that path is inside the world's
 * material acceleration and has no event to cancel.</p>
 */
public class NoPush extends Module {

    private final BooleanSetting entitiesSetting = new BooleanSetting("Entities", true);
    private final BooleanSetting sinkingSetting = new BooleanSetting("Sinking", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private float savedReduction;
    private boolean reductionSaved;

    public NoPush() {
        super("NoPush", Category.MOVEMENT);
        settings.add(entitiesSetting);
        settings.add(sinkingSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;

        if (!reductionSaved) {
            savedReduction = player.entityCollisionReduction;
            reductionSaved = true;
        }
        player.entityCollisionReduction = entitiesSetting.getValue() ? 1.0F : savedReduction;

        if (!sinkingSetting.getValue()) return;
        if (!player.isInWater() && !player.isInLava()) return;
        if (mc.gameSettings.keyBindJump.isKeyDown() || mc.gameSettings.keyBindSneak.isKeyDown()) {
            return;
        }
        if (player.motionY < 0.0D) player.motionY = 0.0D;
    }

    @Override
    public void onEnable() {
        reductionSaved = false;
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = mc.thePlayer;
        if (reductionSaved && player != null) player.entityCollisionReduction = savedReduction;
        reductionSaved = false;
    }
}
