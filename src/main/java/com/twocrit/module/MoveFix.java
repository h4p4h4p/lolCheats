package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;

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

    public MoveFix() {
        super("MoveFix", Category.MOVEMENT);
        settings.add(onlyWhenRotatingSetting);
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
        if (input == null || !isActive()) return;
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
        input.moveForward = forward;
        input.moveStrafe = strafe;
    }

    /** World yaw of the key vector, from Brutality's computeFloat. */
    private static float movementYaw(float yaw, float forward, float strafe) {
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
