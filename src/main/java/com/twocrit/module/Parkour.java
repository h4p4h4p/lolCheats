package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.Setting;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Jumps automatically at a block edge, ported from OpenAugustus Parkour.
 *
 * <p>The edge test runs in a movement-input layer so the jump flag is set before the player
 * update samples the keys. Diagonal turns the server rotation 45 degrees toward the strafe
 * side while approaching an edge, with the movement fix keeping the walk on the camera. Mouse
 * Sensitivity snaps the requested yaw to the steps a real mouse can produce.</p>
 */
public class Parkour extends Module {

    private static final String SOURCE = "Parkour";

    private final BooleanSetting diagonalSetting = new BooleanSetting("Diagonal", false);
    private final BooleanSetting mouseSensiSetting =
            new BooleanSetting("Mouse Sensitivity", "MouseSensi", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    public Parkour() {
        super(SOURCE, Category.MOVEMENT);
        settings.add(diagonalSetting);
        settings.add(mouseSensiSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == mouseSensiSetting) return diagonalSetting.getValue();
        return true;
    }

    @Override
    public String getTag() {
        return diagonalSetting.getValue() ? "Diagonal" : null;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null
                || mc.currentScreen != null || player.isDead || player.isSpectator()
                || !diagonalSetting.getValue() || !canPerformParkour()) {
            return;
        }

        boolean atEdge = shouldJumpAtEdge(player);
        boolean jumping = player.onGround && mc.gameSettings.keyBindJump.isKeyDown();
        int strafeSign = strafeAxis();
        float yaw = atEdge || jumping
                ? player.rotationYaw
                : player.rotationYaw - 45.0F * strafeSign;
        RotationManager.request(SOURCE, CombatArbiter.PRIORITY_MOVEMENT, yaw,
                player.rotationPitch, mouseSensiSetting.getValue(), MoveFix.MODE_SILENT);
    }

    @SubscribeEvent
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || event.player == null
                || event.player != mc.thePlayer) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null
                || mc.currentScreen != null || player.isDead || player.isSpectator()) {
            MovementInputStack.uninstall(SOURCE);
            return;
        }
        MovementInputStack.install(SOURCE, MovementInputStack.PRIORITY_PARKOUR,
                ParkourInput::new);
    }

    @SubscribeEvent
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player == null
                || event.player != mc.thePlayer) {
            return;
        }
        MovementInputStack.uninstall(SOURCE);
    }

    private boolean canPerformParkour() {
        return mc.currentScreen == null && keysMoving()
                && !mc.gameSettings.keyBindSneak.isKeyDown();
    }

    private boolean shouldJumpAtEdge(EntityPlayerSP player) {
        if (!canPerformParkour() || !player.onGround) return false;
        AxisAlignedBB below = player.getEntityBoundingBox()
                .offset(0.0D, -0.5D, 0.0D).expand(-0.001D, 0.0D, -0.001D);
        return mc.theWorld.getCollidingBoundingBoxes(player, below).isEmpty();
    }

    private boolean keysMoving() {
        return mc.gameSettings.keyBindForward.isKeyDown()
                || mc.gameSettings.keyBindBack.isKeyDown()
                || mc.gameSettings.keyBindLeft.isKeyDown()
                || mc.gameSettings.keyBindRight.isKeyDown();
    }

    private int strafeAxis() {
        int axis = 0;
        if (mc.gameSettings.keyBindLeft.isKeyDown()) axis++;
        if (mc.gameSettings.keyBindRight.isKeyDown()) axis--;
        return axis != 0 ? axis : 1;
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        MovementInputStack.uninstall(SOURCE);
    }

    private final class ParkourInput extends MovementInput {

        private final MovementInput delegate;

        private ParkourInput(MovementInput delegate) {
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
            if (player == null || mc.theWorld == null || mc.currentScreen != null
                    || player.isDead || player.isSpectator() || player.isRiding()
                    || player.capabilities.isFlying) {
                return;
            }
            if (!player.onGround || (moveForward == 0.0F && moveStrafe == 0.0F)
                    || mc.gameSettings.keyBindSneak.isKeyDown()) {
                return;
            }
            AxisAlignedBB below = player.getEntityBoundingBox()
                    .offset(0.0D, -0.5D, 0.0D).expand(-0.001D, 0.0D, -0.001D);
            if (mc.theWorld.getCollidingBoundingBoxes(player, below).isEmpty()) {
                jump = true;
            }
        }
    }
}
