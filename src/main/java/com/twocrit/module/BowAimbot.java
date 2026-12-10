package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.RotationManager;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.List;

/**
 * Aims a drawn bow at the best visible target and optionally releases at full charge.
 *
 * <p>The arrow is simulated with the 1.8.9 drag and gravity values, so the pitch accounts for
 * the arc instead of aiming straight at the target. Target movement is folded in over the
 * estimated flight time. The aim is sent silently through the shared rotation manager, so the
 * camera stays where the player is looking while the server receives the arrow's angle. The
 * release waits one tick after an aim request so the server's movement packet already
 * carries the angle the arrow is fired with.</p>
 */
public class BowAimbot extends Module {

    private static final double ARROW_SPEED = 3.0D;
    private static final double ARROW_GRAVITY = 0.05D;
    private static final double ARROW_DRAG = 0.99D;
    private static final int FULL_CHARGE_TICKS = 20;
    private static final int AIM_PRIORITY = CombatArbiter.PRIORITY_COMBAT + 5;

    private final SliderSetting rangeSetting = new SliderSetting("Range", 30.0D, 3.0D, 100.0D, 1.0D);
    private final SliderSetting fovSetting = new SliderSetting("FOV", 90.0D, 1.0D, 360.0D, 1.0D);
    private final BooleanSetting predictSetting = new BooleanSetting("Predict", true);
    private final BooleanSetting autoReleaseSetting = new BooleanSetting("Auto Release", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    private EntityLivingBase target;
    private int aimedTicks;
    private int lastAimTick = -1;

    public BowAimbot() {
        super("BowAimbot", Category.COMBAT);
        settings.add(rangeSetting);
        settings.add(fovSetting);
        settings.add(predictSetting);
        settings.add(autoReleaseSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null
                || player.isDead || player.isRiding()) {
            reset();
            return;
        }

        ItemStack held = player.getHeldItem();
        if (!player.isUsingItem() || held == null || !(held.getItem() instanceof ItemBow)) {
            reset();
            return;
        }

        target = findTarget(player);
        if (target == null) {
            aimedTicks = 0;
            return;
        }

        float charge = Math.min(1.0F, player.getItemInUseDuration() / (float) FULL_CHARGE_TICKS);
        if (charge < 0.05F) {
            aimedTicks = 0;
            return;
        }

        float[] aim = solve(player, target, charge);
        if (aim == null) {
            aimedTicks = 0;
            return;
        }

        if (RotationManager.request("BowAimbot", AIM_PRIORITY, aim[0], aim[1], true)) {
            aimedTicks++;
        } else {
            aimedTicks = 0;
        }

        if (autoReleaseSetting.getValue() && player.getItemInUseDuration() >= FULL_CHARGE_TICKS
                && aimedTicks >= 2 && player.ticksExisted != lastAimTick) {
            release(player);
        }
    }

    private EntityLivingBase findTarget(EntityPlayerSP player) {
        Vec3 eyes = player.getPositionEyes(1.0F);
        double maxRange = rangeSetting.getValue();
        double fov = fovSetting.getValue();
        float baseYaw = RotationManager.hasServerRotation()
                ? RotationManager.serverYaw() : player.rotationYaw;

        EntityLivingBase best = null;
        double bestScore = Double.MAX_VALUE;
        List<Entity> entities = mc.theWorld.loadedEntityList;
        for (int i = 0; i < entities.size(); i++) {
            Entity entity = entities.get(i);
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (!canTarget(living)) continue;

            double dx = living.posX - eyes.xCoord;
            double dy = living.posY + living.height * 0.55D - eyes.yCoord;
            double dz = living.posZ - eyes.zCoord;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            double distance = Math.sqrt(horizontal * horizontal + dy * dy);
            if (distance > maxRange || distance < 0.5D) continue;

            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            float yawDelta = Math.abs(MathHelper.wrapAngleTo180_float(yaw - baseYaw));
            if (yawDelta > fov) continue;

            double score = yawDelta + distance * 0.02D;
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private boolean canTarget(EntityLivingBase living) {
        // Armour stands are living entities but can never be worth an arrow.
        if (living instanceof EntityArmorStand) return false;
        return Targets.canTarget(living);
    }

    /**
     * Solves yaw and pitch for the arrow arc. The target position is advanced over the flight
     * time twice, so a strafing player is led rather than aimed at where they used to be.
     */
    private float[] solve(EntityPlayerSP player, EntityLivingBase target, float charge) {
        Vec3 eyes = player.getPositionEyes(1.0F);
        double speed = ARROW_SPEED * Math.max(0.05D, charge);
        double targetX = target.posX;
        double targetY = target.posY + target.height * 0.55D;
        double targetZ = target.posZ;

        float yaw = 0.0F;
        float pitch = 0.0F;
        for (int iteration = 0; iteration < 3; iteration++) {
            double dx = targetX - eyes.xCoord;
            double dy = targetY - eyes.yCoord;
            double dz = targetZ - eyes.zCoord;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            if (horizontal < 0.4D) return null;

            yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            pitch = solvePitch(horizontal, dy, speed);
            if (Float.isNaN(pitch)) return null;

            // The last update would only be read by another iteration, so skip it and keep
            // the point the returned angle was actually solved for.
            if (!predictSetting.getValue() || iteration == 2) break;
            double flight = flightTicks(horizontal, speed);
            double motionX = clampMotion(target.posX - target.lastTickPosX);
            double motionY = clampMotion(target.posY - target.lastTickPosY);
            double motionZ = clampMotion(target.posZ - target.lastTickPosZ);
            targetX = target.posX + motionX * flight;
            targetY = target.posY + target.height * 0.55D + motionY * flight * 0.5D;
            targetZ = target.posZ + motionZ * flight;
        }

        return new float[]{yaw, MathHelper.clamp_float(pitch, -90.0F, 90.0F)};
    }

    /** Lowest-error pitch found by a coarse scan and a one-degree refinement. */
    private float solvePitch(double horizontal, double vertical, double speed) {
        float bestPitch = 0.0F;
        double bestError = Double.MAX_VALUE;
        for (int degrees = -89; degrees <= 45; degrees += 2) {
            double error = Math.abs(simulate(horizontal, vertical, speed, degrees));
            if (error < bestError) {
                bestError = error;
                bestPitch = degrees;
            }
        }
        float center = bestPitch;
        for (int step = -10; step <= 10; step++) {
            float candidate = center + step * 0.1F;
            if (candidate < -90.0F || candidate > 90.0F) continue;
            double error = Math.abs(simulate(horizontal, vertical, speed, candidate));
            if (error < bestError) {
                bestError = error;
                bestPitch = candidate;
            }
        }
        return bestError == Double.MAX_VALUE ? Float.NaN : bestPitch;
    }

    /** Vertical error at the target's horizontal distance for one launch pitch. */
    private double simulate(double horizontal, double vertical, double speed, double pitchDegrees) {
        double pitch = Math.toRadians(pitchDegrees);
        double vx = Math.cos(pitch) * speed;
        double vy = -Math.sin(pitch) * speed;
        double x = 0.0D;
        double y = 0.0D;
        for (int tick = 0; tick < 200; tick++) {
            vx *= ARROW_DRAG;
            vy = vy * ARROW_DRAG - ARROW_GRAVITY;
            x += vx;
            y += vy;
            if (x >= horizontal) return y - vertical;
        }
        return y - vertical;
    }

    /** Ticks for the arrow to cover the horizontal distance, using the same drag. */
    private double flightTicks(double horizontal, double speed) {
        if (speed <= 1.0E-4D) return 20.0D;
        double ratio = 1.0D - 0.01D * horizontal / speed;
        if (ratio <= 0.01D) return 100.0D;
        return Math.max(1.0D, Math.min(100.0D, Math.log(ratio) / Math.log(ARROW_DRAG)));
    }

    private static double clampMotion(double value) {
        return Math.max(-0.5D, Math.min(0.5D, value));
    }

    private void release(EntityPlayerSP player) {
        lastAimTick = player.ticksExisted;
        aimedTicks = 0;
        if (mc.playerController != null) {
            mc.playerController.onStoppedUsingItem(player);
        }
    }

    private void reset() {
        target = null;
        aimedTicks = 0;
    }

    @Override
    public void onEnable() {
        reset();
        lastAimTick = -1;
    }

    @Override
    public void onDisable() {
        reset();
        lastAimTick = -1;
    }
}
