package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.RotationUtil;
import com.twocrit.util.Targets;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Moon Client 4.1.2's TargetStrafe, with path and safety options.
 *
 * <p>The source circles KillAura's current target without turning away from it. It builds the
 * configured number of points on a circle round the target's feet, keeps the points with room
 * for the player and clear line of sight, and picks the valid point nearest the player. From
 * there it steps one point at a time in the chosen direction, flipping the direction the first
 * time the next point is blocked. The body then runs toward a point 135 degrees further round
 * the circle, which is what makes the player orbit the target instead of walking into it.
 * Left and right change the direction, and Space Required limits the module to jumps.</p>
 *
 * <p>Moon turns the view toward the strafe point in its movement event. Here Aura owns the aim,
 * so the module writes the walk direction instead: the movement input is set to the world
 * direction of the strafe point, measured against the rotation the movement is computed on.
 * Aura keeps the view on the target and the player still circles it. Drawing the points is the
 * source's own debug view: red for blocked, white for valid, green for the chosen point.</p>
 *
 * <p>The added options:</p>
 * <ul>
 *   <li><b>Target Mode</b>: Aura Only reads Aura's target. Nearby picks the closest living
 *   entity that passes the shared Targets filter inside Range.</li>
 *   <li><b>Path Mode</b>: Normal keeps Moon's point check. Adaptive searches radius offsets in
 *   0.1 steps up to 3.0 blocks inward and outward and uses a 0.4 block collision margin, so a
 *   point close to a wall moves to a clear radius instead of being dropped.</li>
 *   <li><b>Behind</b>: scans valid points up to 100 degrees ahead in the current direction and
 *   picks the one closest to the target's behind angle, shifted by Behind Offset. A point more
 *   than 60 degrees from that angle is skipped, and the usual choice stays when none is near.</li>
 *   <li><b>Anti-Stuck</b>: turns the orbit round when the player is pushed against a wall,
 *   with a short cooldown so one hit does not flip every tick.</li>
 *   <li><b>Anti-Void</b>: turns the orbit round when all four feet corners have no solid or
 *   liquid block below them down to y = 0. It only works while Anti-Stuck is on.</li>
 *   <li><b>Adapt Speed</b>: when the next point is less than 0.2 blocks away, the walk is
 *   scaled down to the target's own last-tick speed, as Radium's TargetStrafe does.</li>
 *   <li><b>Active, Dormant and Invalid</b>: Draw Points uses its own colour for the chosen
 *   point, a valid point and a blocked point.</li>
 * </ul>
 */
public class TargetStrafe extends Module {

    public static final String TARGET_AURA = "Aura Only";
    public static final String TARGET_NEARBY = "Nearby";
    public static final String PATH_NORMAL = "Normal";
    public static final String PATH_ADAPTIVE = "Adaptive";

    private static final String SOURCE = "TargetStrafe";
    private static final String TARGET_GROUP = "Target";
    private static final String POINTS_GROUP = "Points";
    private static final String SAFETY_GROUP = "Safety";
    private static final String POINT_COLORS_GROUP = "Point Colors";
    private static final double ADAPTIVE_STEP = 0.1D;
    private static final int ADAPTIVE_STEPS = 30;
    private static final double ADAPTIVE_PADDING = 0.4D;
    private static final double MIN_ADAPTIVE_RADIUS = 0.5D;
    private static final double BEHIND_SCAN_DEGREES = 100.0D;
    private static final double BEHIND_WINDOW_DEGREES = 60.0D;
    private static final int STUCK_COOLDOWN_TICKS = 9;

    private final ModeSetting targetModeSetting = new ModeSetting("Target Mode",
            new String[]{TARGET_AURA, TARGET_NEARBY}, 0);
    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 6.0D, 1.0D, 10.0D, 0.5D);
    private final ModeSetting pathModeSetting = new ModeSetting("Path Mode",
            new String[]{PATH_NORMAL, PATH_ADAPTIVE}, 0);
    private final SliderSetting radiusSetting =
            new SliderSetting("Radius", 1.5D, 0.5D, 4.0D, 0.1D);
    private final SliderSetting pointsSetting =
            new SliderSetting("Points", 15.0D, 5.0D, 45.0D, 1.0D);
    private final BooleanSetting adaptSpeedSetting =
            new BooleanSetting("Adapt Speed", true);
    private final BooleanSetting spaceRequiredSetting =
            new BooleanSetting("Space Required", true);
    private final BooleanSetting behindSetting =
            new BooleanSetting("Behind", false);
    private final SliderSetting behindOffsetSetting =
            new SliderSetting("Behind Offset", 0.0D, -90.0D, 90.0D, 5.0D);
    private final BooleanSetting antiStuckSetting =
            new BooleanSetting("Anti-Stuck", true);
    private final BooleanSetting antiVoidSetting =
            new BooleanSetting("Anti-Void", false);
    private final BooleanSetting drawPointsSetting =
            new BooleanSetting("Draw Points", true);
    private final ColorSetting activePointColorSetting =
            new ColorSetting("Active", 0x8000FF00);
    private final ColorSetting dormantPointColorSetting =
            new ColorSetting("Dormant", 0x20FFFFFF);
    private final ColorSetting invalidPointColorSetting =
            new ColorSetting("Invalid", 0x20FF0000);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<Point> points = new ArrayList<Point>();

    /** True while the movement-input layer is installed for this tick. */
    private boolean inputInstalled;
    /** The point the walk is heading to, or null when the module is not moving the player. */
    private Point next;
    /** Target of the current orbit tick, used for Adapt Speed. */
    private EntityLivingBase strafeTarget;
    private double destinationX;
    private double destinationZ;
    /** Direction round the circle: 1 for the left key's way, -1 for the right key's. */
    private int direction = 1;
    /** Ticks left before Anti-Stuck or Anti-Void may turn the orbit again. */
    private int stuckCooldown;

    public TargetStrafe() {
        super(SOURCE, Category.MOVEMENT);
        targetModeSetting.setGroup(TARGET_GROUP);
        rangeSetting.setGroup(TARGET_GROUP);
        radiusSetting.setGroup(POINTS_GROUP);
        pointsSetting.setGroup(POINTS_GROUP);
        adaptSpeedSetting.setGroup(POINTS_GROUP);
        antiStuckSetting.setGroup(SAFETY_GROUP);
        antiVoidSetting.setGroup(SAFETY_GROUP);
        activePointColorSetting.setGroup(POINT_COLORS_GROUP);
        dormantPointColorSetting.setGroup(POINT_COLORS_GROUP);
        invalidPointColorSetting.setGroup(POINT_COLORS_GROUP);
        // These rows show or hide another row, so the menu must rebuild its list on a change.
        targetModeSetting.setLayoutAffecting(true);
        behindSetting.setLayoutAffecting(true);
        antiStuckSetting.setLayoutAffecting(true);
        drawPointsSetting.setLayoutAffecting(true);
        settings.add(targetModeSetting);
        settings.add(rangeSetting);
        settings.add(pathModeSetting);
        settings.add(radiusSetting);
        settings.add(pointsSetting);
        settings.add(adaptSpeedSetting);
        settings.add(spaceRequiredSetting);
        settings.add(behindSetting);
        settings.add(behindOffsetSetting);
        settings.add(antiStuckSetting);
        settings.add(antiVoidSetting);
        settings.add(drawPointsSetting);
        settings.add(activePointColorSetting);
        settings.add(dormantPointColorSetting);
        settings.add(invalidPointColorSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == rangeSetting) return TARGET_NEARBY.equals(targetModeSetting.getValue());
        if (setting == behindOffsetSetting) return behindSetting.getValue();
        if (setting == antiVoidSetting) return antiStuckSetting.getValue();
        if (setting == activePointColorSetting || setting == dormantPointColorSetting
                || setting == invalidPointColorSetting) {
            return drawPointsSetting.getValue();
        }
        return true;
    }

    @SubscribeEvent
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null
                || mc.currentScreen != null || player.isDead || player.isSpectator()) {
            stop();
            return;
        }
        if (stuckCooldown > 0) stuckCooldown--;

        EntityLivingBase target = target(player);
        if (target == null) {
            stop();
            return;
        }
        // Moon's Space Required: the module may only circle while the jump key is held.
        if (spaceRequiredSetting.getValue()
                && !mc.gameSettings.keyBindJump.isKeyDown()) {
            stop();
            return;
        }

        updateDirection(player);
        buildPoints(player, target);
        Point chosen = choose(player, target);
        if (chosen == null) {
            next = null;
            strafeTarget = null;
            strafeOff();
            return;
        }

        next = chosen;
        strafeTarget = target;
        double[] destination = destination(target, chosen);
        destinationX = destination[0];
        destinationZ = destination[1];
        installInput();
        checkSafety(player);
    }

    /**
     * The target to circle. Aura Only reads Aura's target, as Moon does. Nearby uses the
     * shared Targets filter and takes the closest match inside Range.
     */
    private EntityLivingBase target(EntityPlayerSP player) {
        if (TARGET_NEARBY.equals(targetModeSetting.getValue())) {
            double range = rangeSetting.getValue();
            double best = range * range;
            EntityLivingBase nearest = null;
            for (Object entry : mc.theWorld.loadedEntityList) {
                if (!(entry instanceof EntityLivingBase)) continue;
                EntityLivingBase living = (EntityLivingBase) entry;
                if (living == player || !Targets.canTarget(living)) continue;
                double distance = player.getDistanceSqToEntity(living);
                if (distance <= best) {
                    best = distance;
                    nearest = living;
                }
            }
            return nearest;
        }

        Aura aura = Aura.instance();
        if (aura == null || !aura.isEnabled()) return null;
        EntityLivingBase target = aura.getTarget();
        if (target == null || target.worldObj != mc.theWorld || !target.isEntityAlive()) {
            return null;
        }
        return target;
    }

    /** Moon's direction keys: left is one way round, right is the other. */
    private void updateDirection(EntityPlayerSP player) {
        if (mc.gameSettings.keyBindLeft.isKeyDown()) direction = 1;
        if (mc.gameSettings.keyBindRight.isKeyDown()) direction = -1;
    }

    // ---- Circle points -----------------------------------------------------

    private void buildPoints(EntityPlayerSP player, EntityLivingBase target) {
        points.clear();
        int count = Math.max(5, Math.min(45, (int) Math.round(pointsSetting.getValue())));
        double radius = radiusSetting.getValue();
        boolean adaptive = PATH_ADAPTIVE.equals(pathModeSetting.getValue());
        double step = Math.PI * 2.0D / count;
        for (int i = 0; i < count; i++) {
            double angle = i * step;
            if (adaptive) {
                points.add(adaptivePoint(player, target, angle, radius));
                continue;
            }
            double x = target.posX + radius * Math.cos(angle);
            double z = target.posZ + radius * Math.sin(angle);
            double y = target.posY;
            points.add(new Point(x, y, z, valid(player, x, y, z, 0.0D),
                    Math.toDegrees(angle)));
        }
    }

    /**
     * Adaptive pathing: try the configured radius first, then step inward and outward in 0.1
     * blocks up to 3.0 blocks away and take the first radius with room for the player plus a
     * small collision margin. A point with no clear radius stays invalid at the base radius.
     */
    private Point adaptivePoint(EntityPlayerSP player, EntityLivingBase target,
                                double angle, double baseRadius) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        for (int step = 0; step <= ADAPTIVE_STEPS; step++) {
            double offset = step * ADAPTIVE_STEP;
            int sides = step == 0 ? 1 : 2;
            for (int side = 0; side < sides; side++) {
                double delta = step == 0 ? 0.0D : (side == 0 ? -offset : offset);
                double radius = baseRadius + delta;
                if (radius < MIN_ADAPTIVE_RADIUS) continue;
                double x = target.posX + radius * cos;
                double z = target.posZ + radius * sin;
                double y = target.posY;
                if (valid(player, x, y, z, ADAPTIVE_PADDING)) {
                    return new Point(x, y, z, true, Math.toDegrees(angle));
                }
            }
        }
        double x = target.posX + baseRadius * cos;
        double z = target.posZ + baseRadius * sin;
        return new Point(x, target.posY, z, false, Math.toDegrees(angle));
    }

    /**
     * Moon's point check: the player must fit at the point, the point must have ground within
     * three blocks, and the way from the eyes to it must not be a block. Padding grows the
     * player's box to the sides for Adaptive mode.
     */
    private boolean valid(EntityPlayerSP player, double x, double y, double z, double padding) {
        World world = mc.theWorld;
        AxisAlignedBB box = player.getEntityBoundingBox().offset(
                x - player.posX, y - player.posY, z - player.posZ);
        if (padding > 0.0D) box = box.expand(padding, 0.0D, padding);
        if (!world.getCollisionBoxes(box).isEmpty()) return false;
        if (!hasGround(world, x, y, z)) return false;

        Vec3 eyes = player.getPositionEyes(1.0F);
        Vec3 point = new Vec3(x, y + 0.9D, z);
        return world.rayTraceBlocks(eyes, point, false, true, false) == null;
    }

    /** A solid block below the point, at most three blocks down, as the source checks. */
    private boolean hasGround(World world, double x, double y, double z) {
        for (double probe = y - 0.1D; probe > 0.0D && y - probe <= 3.0D; probe -= 1.0D) {
            BlockPos pos = new BlockPos(x, MathHelper.floor_double(probe), z);
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock().getCollisionBoundingBox(world, pos, state) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The valid point nearest the player, then one step at a time in the chosen direction. The
     * direction flips the first time a blocked point is met, so the player does not walk into
     * a wall to keep circling.
     */
    private Point choose(EntityPlayerSP player, EntityLivingBase target) {
        Point nearest = null;
        double best = Double.MAX_VALUE;
        for (Point point : points) {
            if (!point.valid) continue;
            double dx = point.x - player.posX;
            double dz = point.z - player.posZ;
            double distance = dx * dx + dz * dz;
            if (distance < best) {
                best = distance;
                nearest = point;
            }
        }
        if (nearest == null) return null;
        if (points.size() == 1) return nearest;

        int index = points.indexOf(nearest);
        if (behindSetting.getValue()) {
            Point behind = chooseBehind(index, target);
            if (behind != null) return behind;
        }

        for (int i = 0; i <= points.size(); i++) {
            index += direction;
            if (index < 0) {
                index = points.size() - 1;
            } else if (index >= points.size()) {
                index = 0;
            }
            Point candidate = points.get(index);
            if (!candidate.valid) direction = -direction;
            if (candidate.valid) return candidate;
        }
        return null;
    }

    /**
     * Looks up to 100 degrees ahead in the current direction and returns the valid point
     * closest to the target's behind angle (within 60 degrees), or null when none is near.
     */
    private Point chooseBehind(int start, EntityLivingBase target) {
        int count = points.size();
        double stepDegrees = 360.0D / count;
        int maxSteps = (int) Math.floor(BEHIND_SCAN_DEGREES / stepDegrees + 1.0E-6D);
        double behindAngle = target.rotationYaw + behindOffsetSetting.getValue() + 270.0D;
        Point best = null;
        double bestDifference = BEHIND_WINDOW_DEGREES + 1.0D;
        int index = start;
        for (int step = 0; step <= maxSteps; step++) {
            if (step > 0) {
                index += direction;
                if (index < 0) {
                    index = count - 1;
                } else if (index >= count) {
                    index = 0;
                }
            }
            Point candidate = points.get(index);
            if (!candidate.valid) continue;
            double difference = Math.abs(MathHelper.wrapAngleTo180_float(
                    (float) (candidate.angleDegrees - behindAngle)));
            if (difference <= BEHIND_WINDOW_DEGREES && difference < bestDifference) {
                bestDifference = difference;
                best = candidate;
            }
        }
        return best;
    }

    /**
     * Moon's movement point: 135 degrees further round the circle from the chosen point, in
     * the current direction. Running toward it keeps the target at the radius. Adaptive points
     * can sit at a different radius, so the chosen point's own radius is used.
     */
    private double[] destination(EntityLivingBase target, Point point) {
        float pointYaw = RotationUtil.getRotations(new Vec3(point.x, point.y, point.z))[0];
        double angle = Math.toRadians(pointYaw + 135.0D * -direction);
        double radius = Math.hypot(point.x - target.posX, point.z - target.posZ);
        return new double[]{
                target.posX - Math.sin(angle) * radius,
                target.posZ + Math.cos(angle) * radius
        };
    }

    // ---- Safety ------------------------------------------------------------

    /**
     * Flips the orbit direction when the player is pushed into a wall, or when Anti-Void is
     * also on and the player hangs over the void. A short cooldown stops repeated flips.
     */
    private void checkSafety(EntityPlayerSP player) {
        if (!antiStuckSetting.getValue() || stuckCooldown > 0) return;
        boolean stuck = player.isCollidedHorizontally;
        boolean voidRisk = antiVoidSetting.getValue() && isOverVoid(player);
        if (!stuck && !voidRisk) return;
        direction = -direction;
        stuckCooldown = STUCK_COOLDOWN_TICKS;
    }

    /** True when none of the four feet corners has a solid or liquid block underneath. */
    private boolean isOverVoid(EntityPlayerSP player) {
        World world = mc.theWorld;
        double[] corners = {-0.3D, 0.3D};
        for (double offsetX : corners) {
            for (double offsetZ : corners) {
                if (hasColumnBelow(world, player.posX + offsetX, player.posY,
                        player.posZ + offsetZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean hasColumnBelow(World world, double x, double y, double z) {
        int startY = MathHelper.floor_double(y - 0.01D);
        for (int blockY = startY; blockY >= 0; blockY--) {
            BlockPos pos = new BlockPos(x, blockY, z);
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock().getMaterial().isSolid()
                    || state.getBlock().getMaterial().isLiquid()) {
                return true;
            }
        }
        return false;
    }

    // ---- Movement input ----------------------------------------------------

    private void installInput() {
        MovementInputStack.install(SOURCE, MovementInputStack.PRIORITY_TARGET_STRAFE,
                StrafeInput::new);
        inputInstalled = true;
    }

    private void strafeOff() {
        if (inputInstalled) {
            MovementInputStack.uninstall(SOURCE);
            inputInstalled = false;
        }
    }

    private void stop() {
        next = null;
        strafeTarget = null;
        strafeOff();
        points.clear();
    }

    /**
     * The walk toward this tick's destination point. The keys are computed against the
     * rotation the movement is really computed on, so the body follows the circle whether the
     * aim is the camera or a silent rotation.
     */
    private final class StrafeInput extends MovementInput {

        private final MovementInput delegate;

        private StrafeInput(MovementInput delegate) {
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
            if (!isEnabled() || next == null || player == null) return;
            double dx = destinationX - player.posX;
            double dz = destinationZ - player.posZ;
            double length = Math.hypot(dx, dz);
            if (length < 1.0E-4D) return;
            dx /= length;
            dz /= length;

            // Forward is (-sin yaw, cos yaw) and strafe is (cos yaw, sin yaw), so the key
            // vector is the world direction split onto those two axes.
            double yaw = Math.toRadians(player.rotationYaw);
            double sin = Math.sin(yaw);
            double cos = Math.cos(yaw);
            moveForward = (float) (-dx * sin + dz * cos);
            moveStrafe = (float) (dx * cos + dz * sin);

            if (adaptSpeedSetting.getValue() && next != null && strafeTarget != null) {
                // Radium adapts near the point it is steering toward; this module walks to
                // the destination point, not the chosen point next to the player.
                double nearX = destinationX - player.posX;
                double nearZ = destinationZ - player.posZ;
                if (nearX * nearX + nearZ * nearZ < 0.2D * 0.2D) {
                    double targetDX = strafeTarget.posX - strafeTarget.prevPosX;
                    double targetDZ = strafeTarget.posZ - strafeTarget.prevPosZ;
                    double targetSpeed = Math.sqrt(targetDX * targetDX + targetDZ * targetDZ);
                    double lastDX = player.posX - player.prevPosX;
                    double lastDZ = player.posZ - player.prevPosZ;
                    double lastSpeed = Math.sqrt(lastDX * lastDX + lastDZ * lastDZ);
                    if (lastSpeed > 1.0E-4D && targetSpeed < lastSpeed) {
                        float scale = (float) Math.max(0.0D, targetSpeed / lastSpeed);
                        moveForward *= scale;
                        moveStrafe *= scale;
                    }
                }
            }
        }
    }

    // ---- Render ------------------------------------------------------------

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || !drawPointsSetting.getValue() || points.isEmpty()) return;
        if (mc.thePlayer == null || mc.theWorld == null) return;

        EspRenderer.beginWorldBatch(true);
        try {
            for (Point point : points) {
                int color = !point.valid ? invalidPointColorSetting.getValue()
                        : point == next ? activePointColorSetting.getValue()
                        : dormantPointColorSetting.getValue();
                AxisAlignedBB box = new AxisAlignedBB(
                        point.x - 0.03D, point.y, point.z - 0.03D,
                        point.x + 0.03D, point.y + 0.06D, point.z + 0.03D);
                EspRenderer.renderWorldBox(box, EspRenderer.MODE_3D, color, true,
                        false, 0);
            }
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    @Override
    public void onEnable() {
        direction = 1;
        next = null;
        strafeTarget = null;
        points.clear();
        inputInstalled = false;
        stuckCooldown = 0;
    }

    @Override
    public void onDisable() {
        stop();
        direction = 1;
        stuckCooldown = 0;
    }

    private static final class Point {

        final double x;
        final double y;
        final double z;
        final boolean valid;
        final double angleDegrees;

        Point(double x, double y, double z, boolean valid, double angleDegrees) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.valid = valid;
            this.angleDegrees = angleDegrees;
        }
    }
}
