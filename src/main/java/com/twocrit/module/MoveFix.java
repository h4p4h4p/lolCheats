package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.util.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;

import java.util.Locale;

/**
 * Keeps the walk on the camera while a silent aim turns the server's rotation. Ported from
 * Brutality's MovementFix.
 *
 * <p>The keys are sampled against the camera and then snapped to the matching eight-key
 * direction in the aim's frame, so the position moves where the keys point while the look
 * packet carries the aim. Sneaking keeps vanilla's 0.3 speed scale. The fix runs when a
 * module asks for a silent aim; with Only When Rotating off it also runs on a plain camera
 * tick, where the result is the key direction the player already holds.</p>
 */
public class MoveFix extends Module {

    /** Per-request movement modes; a module that aims may pass one to SilentLook. */
    public static final String MODE_NONE = "None";
    public static final String MODE_SILENT = "Silent";
    /** Legacy strict request; the module itself no longer offers a mode. */
    public static final String MODE_STRICT = "Strict";

    private static final float SNEAK_SCALE = 0.3F;

    private static MoveFix instance;

    private final BooleanSetting onlyWhenRotatingSetting =
            new BooleanSetting("Only When Rotating", true);
    private final BooleanSetting debugSetting = new BooleanSetting("Debug", false);

    private int debugCooldown;
    private int debugTick = Integer.MIN_VALUE;

    public MoveFix() {
        super("MoveFix", Category.MOVEMENT);
        settings.add(onlyWhenRotatingSetting);
        settings.add(debugSetting);
        instance = this;
        // Brutality ships this module on: silent aims must not steer the walk unless the
        // player turns the fix off. A saved config still decides the state on later starts.
        setEnabled(true);
    }

    /** The module toggle. A request without its own mode follows this. */
    public static boolean isSilent() {
        return instance != null && instance.isEnabled();
    }

    /** The module has no Strict selection; only a per-request mode can ask for it. */
    public static boolean isStrict() {
        return false;
    }

    /** True while the fix is allowed to rewrite the sampled keys. */
    public static boolean isActive() {
        return isSilent();
    }

    /** True when the fix also runs on a tick with no silent aim. */
    public static boolean isAlwaysActive() {
        return instance != null && instance.isEnabled()
                && !instance.onlyWhenRotatingSetting.getValue();
    }

    /**
     * Rewrites the sampled keys into the aim's frame.
     *
     * @param input     the movement input to rewrite
     * @param cameraYaw the yaw the keys were sampled against
     * @param aimYaw    the yaw the movement packet will carry
     */
    public static void correct(MovementInput input, float cameraYaw, float aimYaw) {
        // The caller opens this window only for a request that asked for the Silent
        // correction, so the shared module toggle must not veto that explicit request.
        if (input == null) return;
        if (input.moveForward == 0.0F && input.moveStrafe == 0.0F) return;

        float movementYaw = movementYaw(cameraYaw, input.moveForward, input.moveStrafe);
        float offset = MathHelper.wrapAngleTo180_float(movementYaw
                - MathHelper.wrapAngleTo180_float(aimYaw) + 22.5F);
        int index = (((int) (offset + 180.0F)) / 45) % 8;

        float forward;
        float strafe;
        switch (index) {
            case 0:
                forward = -1.0F;
                strafe = 0.0F;
                break;
            case 1:
                forward = -1.0F;
                strafe = 1.0F;
                break;
            case 2:
                forward = 0.0F;
                strafe = 1.0F;
                break;
            case 3:
                forward = 1.0F;
                strafe = 1.0F;
                break;
            case 4:
                forward = 1.0F;
                strafe = 0.0F;
                break;
            case 5:
                forward = 1.0F;
                strafe = -1.0F;
                break;
            case 6:
                forward = 0.0F;
                strafe = -1.0F;
                break;
            case 7:
                forward = -1.0F;
                strafe = -1.0F;
                break;
            default:
                return;
        }

        if (input.sneak) {
            forward *= SNEAK_SCALE;
            strafe *= SNEAK_SCALE;
        }
        float sampledForward = input.moveForward;
        float sampledStrafe = input.moveStrafe;
        input.moveForward = forward;
        input.moveStrafe = strafe;
        if (instance != null) {
            instance.debugReadout(cameraYaw, aimYaw, sampledForward, sampledStrafe,
                    forward, strafe);
        }
    }

    /**
     * Prints the keys before and after the fix, the camera and aim yaws, and the direction
     * the player really moved. Four lines a second, like Scaffold's Debug readout.
     */
    private void debugReadout(float cameraYaw, float aimYaw, float fromForward, float fromStrafe,
                              float toForward, float toStrafe) {
        if (!debugSetting.getValue()) return;
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;
        if (player.ticksExisted == debugTick) return;
        debugTick = player.ticksExisted;
        if (debugCooldown-- > 0) return;
        debugCooldown = 4;

        double dx = player.posX - player.prevPosX;
        double dz = player.posZ - player.prevPosZ;
        float movedYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        String server = RotationManager.hasServerRotation()
                ? String.format(Locale.ROOT, "%.1f", RotationManager.serverYaw()) : "--";
        player.addChatMessage(new ChatComponentText(String.format(Locale.ROOT,
                "[MoveFix] cam %.1f aim %.1f srv %s off %.1f key %s -> %s walk %s move %.3f",
                cameraYaw, aimYaw, server,
                MathHelper.wrapAngleTo180_float(
                        movementYaw(cameraYaw, fromForward, fromStrafe) - aimYaw),
                keyName(fromForward, fromStrafe), keyName(toForward, toStrafe),
                walkName(movedYaw, cameraYaw), Math.hypot(dx, dz))));
    }

    private static String keyName(float forward, float strafe) {
        boolean front = forward > 0.05F;
        boolean back = forward < -0.05F;
        boolean left = strafe > 0.05F;
        boolean right = strafe < -0.05F;
        if (front && left) return "W+A";
        if (front && right) return "W+D";
        if (back && left) return "S+A";
        if (back && right) return "S+D";
        if (front) return "W";
        if (back) return "S";
        if (left) return "A";
        if (right) return "D";
        return "None";
    }

    /** The movement direction as the key it should look like, measured from the camera. */
    private static String walkName(float movedYaw, float cameraYaw) {
        float relative = MathHelper.wrapAngleTo180_float(movedYaw - cameraYaw);
        float magnitude = Math.abs(relative);
        if (magnitude <= 22.5F) return "W";
        if (magnitude <= 67.5F) return relative > 0.0F ? "W+D" : "W+A";
        if (magnitude <= 112.5F) return relative > 0.0F ? "D" : "A";
        if (magnitude <= 157.5F) return relative > 0.0F ? "S+D" : "S+A";
        return "S";
    }

    /** World yaw of the key vector, from Brutality's computeFloat. Shared with Scaffold. */
    public static float movementYaw(float yaw, float forward, float strafe) {
        float result = yaw;
        if (forward < 0.0F) result += 180.0F;
        if (strafe != 0.0F) {
            float factor = forward == 0.0F ? 1.0F : 0.5F * Math.signum(forward);
            result += -90.0F * factor * Math.signum(strafe);
        }
        return MathHelper.wrapAngleTo180_float(result);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }
}
