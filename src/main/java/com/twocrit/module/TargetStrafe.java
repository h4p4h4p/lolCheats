package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.Targets;
import com.twocrit.util.MovementInputStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Orbits the current KillAura target while a movement key is held.
 *
 * <p>The orbit is a point on a circle of {@code Radius} around the target, one angular step
 * ahead of the player's current angle. Steering toward that point instead of pushing along a
 * tangent plus a radial correction gives the two behaviours every reference client has: the
 * walk naturally curves back onto the radius from outside, and the next point is known before
 * the player moves, so it can be checked for walls, liquid and drops. OpenMyau's TargetStrafe
 * (nearest orbit point, reverse on collision) and Rise's (strafe yaw toward the next point)
 * are the same two pieces; LiquidBounce's planner, which validates the next spot and turns
 * around when it is not safe, is what the safety checks below follow.</p>
 *
 * <p>The orbit is written into the movement input rather than into motion or the camera.
 * Vanilla therefore resolves collisions, sprinting and acceleration exactly as it does for a
 * player holding keys, and a silent KillAura aim can stay off the camera. The angle is turned
 * into input against {@code rotationYaw}, which is the frame vanilla will use for this update:
 * the camera normally, and the silent aim while {@link com.twocrit.util.SilentLook} has the
 * server rotation installed. That keeps the keys consistent with the rotation the movement
 * packet carries, so MoveFix and the orbit do not fight. The wrapper sits above NoSlowdown's
 * pre-scale and below Speed's NCP layer. That layer writes an absolute-motion hop and zeroes
 * vanilla input, so while it is on the orbit is handed to Speed as a world direction instead
 * of being added on top; the hop then runs along the orbit rather than the held keys.</p>
 *
 * <p>Directions come from the menu, but pressing A or D flips the orbit like a manual strafe.
 * A blocked or unsafe next point reverses it, with a short cooldown so a corner does not make
 * the module vibrate between two walls. Legit Keys rounds the final input to the eight key
 * directions a keyboard can actually produce, which is the same rule SilentLook uses.</p>
 */
public class TargetStrafe extends Module {

    public static final String DIRECTION_LEFT = "Left";
    public static final String DIRECTION_RIGHT = "Right";

    private static final String INPUT_SOURCE = "TargetStrafe";
    /**
     * Above NoSlowdown's item-use pre-scale (200), below Speed's NCP layer (250). The layer is
     * only installed when Speed is not in NCP mode; in NCP mode the orbit is published to
     * Speed instead, whose handler writes the whole motion and zeroes vanilla input.
     */
    private static final int INPUT_PRIORITY = MovementInputStack.PRIORITY_NO_SLOW + 40;
    private static final int SWITCH_COOLDOWN_TICKS = 10;
    /** Distance per tick assumed when the player is still, so a standing orbit starts moving. */
    private static final double MIN_STEP_SPEED = 0.18D;
    private static final double MIN_RADIUS = 0.5D;
    private static final double MIN_ANGULAR_STEP = 0.05D;
    private static final double MAX_ANGULAR_STEP = 0.85D;
    /** A footprint corner inset, so a block face touching the box is not a sample. */
    private static final double FOOT_INSET = 0.02D;
    /** A step down deeper than this is a full-block drop, not a slab or stair. */
    private static final double MAX_STEP_DOWN = 0.6D;

    private final SliderSetting radiusSetting = new SliderSetting("Radius", 1.0, 0.5, 4.0, 0.1);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 4.5, 1.0, 6.0, 0.1);
    private final ModeSetting directionSetting = new ModeSetting("Direction",
            new String[]{DIRECTION_LEFT, DIRECTION_RIGHT}, 0);
    private final BooleanSetting holdJumpSetting = new BooleanSetting("Hold Jump", true);
    private final BooleanSetting autoJumpSetting = new BooleanSetting("Auto Jump", false);
    private final BooleanSetting movingSetting = new BooleanSetting("Only while Moving", "Only While Moving", true);
    private final BooleanSetting switchSetting = new BooleanSetting("Switch on Block", true);
    private final BooleanSetting avoidEdgesSetting = new BooleanSetting("Avoid Edges", true);
    private final BooleanSetting legitKeysSetting = new BooleanSetting("Legit Keys", true);
    private final BooleanSetting killAuraSetting = new BooleanSetting("Only with KillAura", "Only With KillAura", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    private boolean active;
    private int directionSign = 1;
    private int switchCooldown;
    private String lastDirection;
    private boolean orbitReady;
    /** The planner rejected both sides this tick, so the orbit holds still. */
    private boolean orbitHold;
    private float orbitForward;
    private float orbitStrafe;
    private boolean orbitJump;
    private double orbitWorldX;
    private double orbitWorldZ;

    public TargetStrafe() {
        super("TargetStrafe", Category.COMBAT);
        settings.add(radiusSetting);
        settings.add(rangeSetting);
        settings.add(directionSetting);
        settings.add(holdJumpSetting);
        settings.add(autoJumpSetting);
        settings.add(movingSetting);
        settings.add(switchSetting);
        settings.add(avoidEdgesSetting);
        settings.add(legitKeysSetting);
        settings.add(killAuraSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Runs above Speed's handler on purpose: its NCP mode writes the tick's motion from a
     * direction it has to be given before vanilla samples the keys.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player != mc.thePlayer) return;
        if (event.phase == TickEvent.Phase.START) {
            syncDirection();
            active = isEnabled() && shouldStrafe();
            computeOrbit();
            if (!active) {
                MovementInputStack.uninstall(INPUT_SOURCE);
                Speed.clearNcpOrbitDirection();
                return;
            }
            if (Speed.isNcpActive()) {
                // Speed's NCP layer owns the motion and zeroes vanilla input. Give it the
                // orbit's world direction instead, so its hop follows the orbit exactly.
                MovementInputStack.uninstall(INPUT_SOURCE);
                if (orbitHold) {
                    Speed.setNcpOrbitDirection(0.0D, 0.0D);
                } else if (orbitReady) {
                    Speed.setNcpOrbitDirection(orbitWorldX, orbitWorldZ);
                } else {
                    Speed.clearNcpOrbitDirection();
                }
                return;
            }
            Speed.clearNcpOrbitDirection();
            MovementInputStack.install(INPUT_SOURCE, INPUT_PRIORITY,
                    inner -> new StrafeInput(inner, this));
            return;
        }
        MovementInputStack.uninstall(INPUT_SOURCE);
        Speed.clearNcpOrbitDirection();
    }

    private boolean shouldStrafe() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null) return false;
        if (player.isDead || player.isRiding() || player.isOnLadder()) return false;
        if (player.capabilities == null || player.capabilities.isFlying) return false;
        if (player.isInWater() || player.isInLava() || player.isSneaking()) return false;
        if (mc.gameSettings == null) return false;
        if (holdJumpSetting.getValue() && !mc.gameSettings.keyBindJump.isKeyDown()) return false;
        if (movingSetting.getValue() && !hasMovementKey()) return false;

        EntityLivingBase target = findTarget();
        if (target == null || target.isDead || !target.isEntityAlive()) return false;
        double dx = target.posX - player.posX;
        double dz = target.posZ - player.posZ;
        return Math.sqrt(dx * dx + dz * dz) <= rangeSetting.getValue();
    }

    private boolean hasMovementKey() {
        return mc.gameSettings.keyBindForward.isKeyDown()
                || mc.gameSettings.keyBindBack.isKeyDown()
                || mc.gameSettings.keyBindLeft.isKeyDown()
                || mc.gameSettings.keyBindRight.isKeyDown();
    }

    private EntityLivingBase findTarget() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return null;

        KillAura aura = KillAura.instance();
        if (aura != null && aura.isEnabled()) {
            EntityLivingBase current = aura.getTarget();
            if (current != null && current.isEntityAlive() && !current.isDead) return current;
            if (killAuraSetting.getValue()) return null;
        } else if (killAuraSetting.getValue()) {
            return null;
        }

        EntityLivingBase nearest = null;
        double best = rangeSetting.getValue();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityPlayer) || entity == player) continue;
            EntityPlayer other = (EntityPlayer) entity;
            if (!Targets.canTarget(other)) continue;
            if (!player.canEntityBeSeen(other)) continue;
            double dx = other.posX - player.posX;
            double dz = other.posZ - player.posZ;
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance > best) continue;
            best = distance;
            nearest = other;
        }
        return nearest;
    }

    /**
     * Works out this tick's orbit once, before Speed and vanilla consume it. The movement
     * wrapper only copies the result; Speed's NCP mode needs the world direction this early
     * because it writes the tick's motion before vanilla samples the keys.
     */
    private void computeOrbit() {
        orbitReady = false;
        orbitHold = false;
        orbitForward = 0.0F;
        orbitStrafe = 0.0F;
        orbitJump = false;
        orbitWorldX = 0.0D;
        orbitWorldZ = 0.0D;

        EntityPlayerSP player = mc.thePlayer;
        EntityLivingBase target = findTarget();
        if (!isEnabled() || !active || player == null || target == null) return;

        if (switchCooldown > 0) switchCooldown--;

        // A or D is the player asking for that side, the same way manual strafing works.
        boolean left = mc.gameSettings.keyBindLeft.isKeyDown();
        boolean right = mc.gameSettings.keyBindRight.isKeyDown();
        if (left ^ right) directionSign = left ? 1 : -1;

        double dx = target.posX - player.posX;
        double dz = target.posZ - player.posZ;
        if (dx * dx + dz * dz < 1.0E-4D) return;

        // A wall also counts without the predictor: the player is already pressed against it.
        if (player.isCollidedHorizontally && switchSetting.getValue() && switchCooldown <= 0) {
            switchDirection();
        }

        double radius = orbitRadius();
        double step = angularStep(player, radius);
        // Without either safety option this is the plain two-point orbit, as before.
        boolean checkPath = switchSetting.getValue() || avoidEdgesSetting.getValue();

        double nextX = player.posX;
        double nextZ = player.posZ;
        boolean safe = true;
        for (int attempt = 0; attempt < 2; attempt++) {
            double angle = Math.atan2(player.posZ - target.posZ, player.posX - target.posX)
                    + directionSign * step;
            nextX = target.posX + Math.cos(angle) * radius;
            nextZ = target.posZ + Math.sin(angle) * radius;
            if (!checkPath) {
                safe = true;
                break;
            }
            safe = isSafeSpot(player, nextX, nextZ);
            if (safe) break;
            // One reversal per cooldown, so a corner does not make the orbit jitter. Both
            // sides are unsafe here, so stand still instead of handing the keys back.
            if (switchCooldown > 0) {
                orbitHold = true;
                return;
            }
            switchDirection();
        }
        if (checkPath && !safe) {
            orbitHold = true;
            return;
        }

        double moveX = nextX - player.posX;
        double moveZ = nextZ - player.posZ;
        double length = Math.sqrt(moveX * moveX + moveZ * moveZ);
        if (length < 1.0E-3D) return;
        moveX /= length;
        moveZ /= length;

        // Turn the world direction into the frame vanilla moves along this update. During a
        // silent aim that is the aim the movement packet will carry, not the camera.
        float yaw = player.rotationYaw * 0.017453292F;
        float sin = MathHelper.sin(yaw);
        float cos = MathHelper.cos(yaw);
        float forward = (float) (-moveX * sin + moveZ * cos);
        float strafe = (float) (moveX * cos + moveZ * sin);
        float magnitude = (float) Math.sqrt(forward * forward + strafe * strafe);
        if (magnitude < 1.0E-4F) return;
        forward /= magnitude;
        strafe /= magnitude;

        if (legitKeysSetting.getValue()) {
            double angle = Math.atan2(forward, strafe);
            double snapped = Math.round(angle / (Math.PI / 4.0D)) * (Math.PI / 4.0D);
            strafe = (float) Math.round(Math.cos(snapped));
            forward = (float) Math.round(Math.sin(snapped));
        }

        orbitForward = forward;
        orbitStrafe = strafe;
        orbitJump = autoJump(player, target);
        // The inverse of the conversion above, so Speed's absolute-motion hop follows the
        // same direction as the input path, including the Legit Keys snap.
        orbitWorldX = strafe * cos - forward * sin;
        orbitWorldZ = forward * cos + strafe * sin;
        orbitReady = true;
    }

    /** One step of the orbit, at the player's current ground speed. */
    private double angularStep(EntityPlayerSP player, double radius) {
        double speed = Math.sqrt(player.motionX * player.motionX + player.motionZ * player.motionZ);
        if (speed < MIN_STEP_SPEED) speed = MIN_STEP_SPEED;
        double step = speed / Math.max(MIN_RADIUS, radius);
        return Math.max(MIN_ANGULAR_STEP, Math.min(MAX_ANGULAR_STEP, step));
    }

    /** Keeps the target radius inside the follow range, so the next point is reachable. */
    private double orbitRadius() {
        double max = Math.max(MIN_RADIUS, rangeSetting.getValue() - 0.1D);
        return Math.max(MIN_RADIUS, Math.min(radiusSetting.getValue(), max));
    }

    /**
     * The next orbit point must be free of collisions, dry, and, when Avoid Edges is on and
     * the player is near the ground, have support within a step under every footprint corner.
     * This is the check LiquidBounce's planner makes before it commits to a step.
     */
    private boolean isSafeSpot(EntityPlayerSP player, double x, double z) {
        AxisAlignedBB box = player.getEntityBoundingBox()
                .offset(x - player.posX, 0.0D, z - player.posZ);
        if (!mc.theWorld.getCollidingBoundingBoxes(player, box).isEmpty()) return false;
        if (isLiquid(x, player.posY + 0.1D, z) || isLiquid(x, player.posY + 1.0D, z)) return false;
        return !avoidEdgesSetting.getValue() || !isNearGround(player)
                || hasGroundBelow(player, x, z);
    }

    /**
     * Ground state that also covers Speed's hop: the NCP layer jumps every ground tick, so
     * {@code onGround} is false for much of an orbit and would disable the edge check. A
     * player still within a step of support is close enough for the check to matter.
     */
    private boolean isNearGround(EntityPlayerSP player) {
        return player.onGround
                || hasGroundAt(player, player.posX, player.posZ, player.posY);
    }

    private boolean isLiquid(double x, double y, double z) {
        return mc.theWorld.getBlockState(new BlockPos(x, y, z)).getBlock()
                .getMaterial().isLiquid();
    }

    /**
     * Every corner of the player's footprint must find support within one step down. The old
     * check sampled only the centre and scanned 1.2 blocks down, so a one-block drop had a
     * block inside its probe and a two-block drop was the first rejection. This keeps slabs
     * and stairs (0.5) walkable and rejects any full-block drop, including diagonal corners.
     */
    private boolean hasGroundBelow(EntityPlayerSP player, double x, double z) {
        double half = player.width / 2.0D - FOOT_INSET;
        double feet = player.posY;
        for (int dx = -1; dx <= 1; dx += 2) {
            for (int dz = -1; dz <= 1; dz += 2) {
                if (!hasGroundAt(player, x + dx * half, z + dz * half, feet)) return false;
            }
        }
        return true;
    }

    private boolean hasGroundAt(EntityPlayer player, double x, double z, double feetY) {
        AxisAlignedBB probe = new AxisAlignedBB(
                x - 0.05D, feetY - MAX_STEP_DOWN, z - 0.05D,
                x + 0.05D, feetY - 0.02D, z + 0.05D);
        return !mc.theWorld.getCollidingBoundingBoxes(player, probe).isEmpty();
    }

    /** Jumps for a target above the player or for the block the orbit just ran into. */
    private boolean autoJump(EntityPlayerSP player, EntityLivingBase target) {
        if (!autoJumpSetting.getValue() || !player.onGround || player.isInWater()) return false;
        if (!hasHeadroom(player)) return false;
        return target.posY > player.posY + 0.25D || player.isCollidedHorizontally;
    }

    private boolean hasHeadroom(EntityPlayerSP player) {
        double y = player.posY + player.height + 0.1D;
        return !mc.theWorld.getBlockState(new BlockPos(player.posX, y, player.posZ))
                .getBlock().getMaterial().blocksMovement();
    }

    private void switchDirection() {
        directionSign = -directionSign;
        switchCooldown = SWITCH_COOLDOWN_TICKS;
    }

    private boolean leftDirection() {
        return DIRECTION_LEFT.equals(directionSetting.getValue());
    }

    /** A direction picked in the menu takes effect immediately, not on the next enable. */
    private void syncDirection() {
        String mode = directionSetting.getValue();
        if (mode == null || mode.equals(lastDirection)) return;
        lastDirection = mode;
        directionSign = leftDirection() ? 1 : -1;
    }

    @Override
    public void onEnable() {
        lastDirection = directionSetting.getValue();
        directionSign = leftDirection() ? 1 : -1;
        switchCooldown = 0;
        active = false;
    }

    @Override
    public void onDisable() {
        active = false;
        switchCooldown = 0;
        MovementInputStack.uninstall(INPUT_SOURCE);
        Speed.clearNcpOrbitDirection();
    }

    private static final class StrafeInput extends MovementInput {

        private final MovementInput delegate;
        private final TargetStrafe module;

        private StrafeInput(MovementInput delegate, TargetStrafe module) {
            this.delegate = delegate;
            this.module = module;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;
            if (module.orbitReady) {
                moveForward = module.orbitForward;
                moveStrafe = module.orbitStrafe;
                jump = jump || module.orbitJump;
            } else if (module.orbitHold) {
                moveForward = 0.0F;
                moveStrafe = 0.0F;
            }
        }
    }
}
