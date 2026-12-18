package com.twocrit.module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.potion.Potion;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Auto-sprint: starts sprinting at the end of the player tick whenever vanilla's own sprint
 * gate allows it.
 *
 * <p>Forge has no hook inside {@code EntityPlayerSP}'s sprint gate. Setting the sprint flag at
 * the end of the tick is enough for the normal case because vanilla keeps it on the next tick.
 * It is not enough to bypass hunger, blindness, item use or the forward-input requirement:
 * vanilla clears those again before it moves the player, so a toggle for them would be a
 * placebo. Those settings are therefore not part of this module.</p>
 */
public class AutoSprint extends Module {

    private static final float SPRINT_FORWARD_THRESHOLD = 0.8F;

    private final Minecraft mc = Minecraft.getMinecraft();

    public AutoSprint() {
        super("AutoSprint", Category.MOVEMENT);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public void onEnable() {
        // Auto-sprint has no state to start; the tick handler does the work.
    }

    @Override
    public void onDisable() {
        // No packet or client state outlives the module; the sprint flag belongs to vanilla.
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player) return;

        if (Scaffold.isSprintSuppressed()) return;
        if (MoreKB.isSprintResetActive()) return;
        if (player.isSprinting() || !canSprint(player)) return;
        player.setSprinting(true);
    }

    /**
     * The vanilla sprint gate. The module only starts sprint where vanilla would keep it, so
     * the flag is not wiped again before the next movement step.
     */
    private static boolean canSprint(EntityPlayerSP player) {
        if (player.movementInput == null) return false;
        if (player.movementInput.moveForward < SPRINT_FORWARD_THRESHOLD) return false;
        if (player.isUsingItem() || player.isSneaking() || player.isRiding()) return false;
        if (player.isCollidedHorizontally || player.isPotionActive(Potion.blindness)) return false;
        return player.getFoodStats().getFoodLevel() > 6 || player.capabilities.allowFlying;
    }
}
