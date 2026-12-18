package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MovementInputStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Stops the walk input when the next step would go over a drop.
 *
 * <p>The check runs inside a movement-input layer, so it sees the keys exactly as the player
 * update will read them. The step is predicted from the input direction and the current
 * horizontal speed, then the bounding box is moved there and dropped by Max Fall Distance.
 * If nothing solid is found under it, the forward and strafe input are zeroed for that tick.
 * The layer sits close to vanilla, so Scaffold's own edge-safe option still sees the change.</p>
 */
public class SafeWalk extends Module {

    private static final String SOURCE = "SafeWalk";

    private final SliderSetting maxFallSetting =
            new SliderSetting("Max Fall Distance", "Max Fall", 0, 0, 5, 1);
    private final BooleanSetting inAirSetting = new BooleanSetting("In Air", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    public SafeWalk() {
        super("SafeWalk", Category.MOVEMENT);
        settings.add(maxFallSetting);
        settings.add(inAirSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player == null || event.player != mc.thePlayer) return;

        if (event.phase == TickEvent.Phase.START) {
            if (!isEnabled() || mc.currentScreen != null
                    || event.player.isDead || event.player.isSpectator()) {
                MovementInputStack.uninstall(SOURCE);
                return;
            }
            MovementInputStack.install(SOURCE, MovementInputStack.PRIORITY_SAFE_WALK,
                    SafeWalkInput::new);
            return;
        }
        MovementInputStack.uninstall(SOURCE);
    }

    @Override
    public void onEnable() {
        // The layer is installed on the first player tick.
    }

    @Override
    public void onDisable() {
        MovementInputStack.uninstall(SOURCE);
    }

    private final class SafeWalkInput extends MovementInput {

        private final MovementInput delegate;

        private SafeWalkInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;

            EntityPlayerSP player = mc.thePlayer;
            if (player == null || player.isDead || player.isSpectator()
                    || player.isRiding() || player.capabilities.isFlying) {
                return;
            }
            if (!player.onGround && !inAirSetting.getValue()) return;
            if (moveForward == 0.0F && moveStrafe == 0.0F) return;
            if (overDrop(player)) {
                moveForward = 0.0F;
                moveStrafe = 0.0F;
            }
        }

        /** True when the predicted step has no floor within Max Fall Distance. */
        private boolean overDrop(EntityPlayerSP player) {
            if (mc.theWorld == null) return false;

            float forward = moveForward;
            float strafe = moveStrafe;
            float yaw = player.rotationYaw;
            if (forward < 0.0F) yaw += 180.0F;
            float offset = forward < 0.0F ? -45.0F : (forward > 0.0F ? 45.0F : 90.0F);
            if (strafe > 0.0F) yaw -= offset;
            if (strafe < 0.0F) yaw += offset;

            double speed = Math.hypot(player.motionX, player.motionZ);
            double distance = Math.max(player.isSprinting() ? 0.55D : 0.4D, speed * 2.0D + 0.15D);
            distance = Math.max(0.25D, Math.min(distance, 0.85D));

            double radians = Math.toRadians(yaw);
            double dx = -Math.sin(radians) * distance;
            double dz = Math.cos(radians) * distance;

            AxisAlignedBB box = player.getEntityBoundingBox().contract(0.05D, 0.0D, 0.05D);
            double fall = Math.max(0.0D, Math.round(maxFallSetting.getValue())) + 0.6D;
            return mc.theWorld.getCollidingBoundingBoxes(player,
                    box.offset(dx, -fall, dz)).isEmpty();
        }
    }
}
