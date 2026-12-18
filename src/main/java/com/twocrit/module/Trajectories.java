package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemEgg;
import net.minecraft.item.ItemEnderPearl;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSnowball;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

/**
 * Predicts where the held bow, snowball, egg, ender pearl or splash potion will land.
 *
 * <p>The path is stepped with the same drag and gravity the vanilla projectile entities use,
 * and each segment is ray traced against blocks and other entities. A hit point is drawn as
 * a small cross so the player can aim at it instead of guessing from the arc alone.</p>
 */
public class Trajectories extends Module {

    private static final int MAX_TICKS = 200;
    private static final double ENTITY_PADDING = 0.3D;
    private static final double HIT_MARKER_SIZE = 0.15D;

    private final ColorSetting colorSetting = new ColorSetting("Color", 0xFFFFB000);
    private final SliderSetting thicknessSetting =
            new SliderSetting("Thickness", 2.0D, 1.0D, 4.0D, 0.1D);
    private final BooleanSetting hitMarkerSetting = new BooleanSetting("Hit Marker", true);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    public Trajectories() {
        super("Trajectories", Category.VISUALS);
        settings.add(colorSetting);
        settings.add(thicknessSetting);
        settings.add(hitMarkerSetting);
        settings.add(throughWallsSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;

        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null) return;

        ProjectileSpec spec = specFor(held, mc.thePlayer, event.partialTicks);
        if (spec == null) return;

        Trajectory trajectory = simulate(mc.thePlayer, spec, event.partialTicks);
        if (trajectory.points.size() < 2) return;
        render(trajectory);
    }

    /**
     * Returns the initial speed and physics constants for the held item. A bow is shown at full
     * charge until it is actually being drawn, so the full arc stays visible while aiming.
     */
    private static ProjectileSpec specFor(ItemStack stack, EntityPlayerSP player,
                                          float partialTicks) {
        Item item = stack.getItem();
        if (item == null) return null;

        if (item instanceof ItemBow) {
            float strength = bowStrength(player, partialTicks);
            if (strength <= 0.01F) return null;
            // Fully charged arrows leave the bow at 3 blocks per tick.
            return new ProjectileSpec(3.0D * strength, 0.05D, 0.99D, 0.6D, 0.0D);
        }
        if (item instanceof ItemPotion) {
            if (!ItemPotion.isSplash(stack.getMetadata())) return null;
            // Splash potions throw slightly upward and fall faster than snowballs.
            return new ProjectileSpec(0.5D, 0.05D, 0.99D, 0.8D, -20.0D);
        }
        if (item instanceof ItemSnowball || item instanceof ItemEgg
                || item instanceof ItemEnderPearl) {
            return new ProjectileSpec(0.6D, 0.03D, 0.99D, 0.8D, 0.0D);
        }
        return null;
    }

    private static float bowStrength(EntityPlayerSP player, float partialTicks) {
        if (!player.isUsingItem()) return 1.0F;

        float duration = 72000.0F - player.getItemInUseCount() - 1.0F + partialTicks;
        if (duration <= 0.0F) return 0.0F;
        float charge = duration / 20.0F;
        float strength = (charge * charge + charge * 2.0F) / 3.0F;
        return Math.min(1.0F, strength);
    }

    private Trajectory simulate(EntityPlayerSP player, ProjectileSpec spec, float partialTicks) {
        World world = mc.theWorld;
        List<Vec3> points = new ArrayList<Vec3>();

        float yaw = interpolateAngle(player.prevRotationYaw, player.rotationYaw, partialTicks);
        float pitch = player.prevRotationPitch
                + (player.rotationPitch - player.prevRotationPitch) * partialTicks;
        Vec3 eyes = player.getPositionEyes(partialTicks);

        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch + spec.pitchOffset);
        double x = eyes.xCoord - Math.cos(yawRadians) * 0.16D;
        double y = eyes.yCoord - 0.1D;
        double z = eyes.zCoord - Math.sin(yawRadians) * 0.16D;
        double motionX = -Math.sin(yawRadians) * Math.cos(pitchRadians) * spec.speed;
        double motionY = -Math.sin(pitchRadians) * spec.speed;
        double motionZ = Math.cos(yawRadians) * Math.cos(pitchRadians) * spec.speed;

        points.add(new Vec3(x, y, z));
        for (int tick = 0; tick < MAX_TICKS; tick++) {
            Vec3 start = new Vec3(x, y, z);
            Vec3 end = new Vec3(x + motionX, y + motionY, z + motionZ);
            MovingObjectPosition blockHit = world.rayTraceBlocks(start, end, false, true, false);
            Vec3 limit = blockHit == null ? end : blockHit.hitVec;

            Vec3 entityHit = findEntityHit(world, player, start, limit);
            if (entityHit != null) {
                points.add(entityHit);
                return new Trajectory(points, entityHit);
            }
            if (blockHit != null) {
                points.add(blockHit.hitVec);
                return new Trajectory(points, blockHit.hitVec);
            }

            x += motionX;
            y += motionY;
            z += motionZ;
            points.add(new Vec3(x, y, z));

            double drag = isLiquid(world, x, y, z) ? spec.waterDrag : spec.drag;
            motionX *= drag;
            motionY = motionY * drag - spec.gravity;
            motionZ *= drag;
        }
        return new Trajectory(points, null);
    }

    private static Vec3 findEntityHit(World world, EntityPlayerSP player, Vec3 start, Vec3 end) {
        double minX = Math.min(start.xCoord, end.xCoord) - 1.0D;
        double minY = Math.min(start.yCoord, end.yCoord) - 1.0D;
        double minZ = Math.min(start.zCoord, end.zCoord) - 1.0D;
        double maxX = Math.max(start.xCoord, end.xCoord) + 1.0D;
        double maxY = Math.max(start.yCoord, end.yCoord) + 1.0D;
        double maxZ = Math.max(start.zCoord, end.zCoord) + 1.0D;

        List<Entity> candidates = world.getEntitiesWithinAABBExcludingEntity(player,
                new AxisAlignedBB(minX, minY, minZ, maxX, maxY, maxZ));
        Vec3 closest = null;
        double closestDistance = Double.MAX_VALUE;

        for (Entity candidate : candidates) {
            if (candidate == player || !candidate.canBeCollidedWith()) continue;
            AxisAlignedBB box = candidate.getEntityBoundingBox()
                    .expand(ENTITY_PADDING, ENTITY_PADDING, ENTITY_PADDING);
            MovingObjectPosition intercept = box.calculateIntercept(start, end);
            if (intercept == null || intercept.hitVec == null) continue;

            double distance = start.squareDistanceTo(intercept.hitVec);
            if (closest == null || distance < closestDistance) {
                closest = intercept.hitVec;
                closestDistance = distance;
            }
        }
        return closest;
    }

    private static boolean isLiquid(World world, double x, double y, double z) {
        BlockPos pos = new BlockPos(MathHelper.floor_double(x), MathHelper.floor_double(y),
                MathHelper.floor_double(z));
        return world.getBlockState(pos).getBlock().getMaterial().isLiquid();
    }

    private void render(Trajectory trajectory) {
        int color = colorSetting.getValue();
        int red = (color >> 16) & 0xFF;
        int green = (color >> 8) & 0xFF;
        int blue = color & 0xFF;
        int alpha = (color >>> 24) & 0xFF;

        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;
        boolean throughWalls = throughWallsSetting.getValue();

        EspRenderer.beginWorldBatch(throughWalls);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth((float) thicknessSetting.getValue());
        try {
            Tessellator tessellator = Tessellator.getInstance();
            WorldRenderer wr = tessellator.getWorldRenderer();
            wr.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
            for (Vec3 point : trajectory.points) {
                vertex(wr, point.xCoord - camX, point.yCoord - camY, point.zCoord - camZ,
                        red, green, blue, alpha);
            }
            tessellator.draw();

            if (hitMarkerSetting.getValue() && trajectory.hitPoint != null) {
                drawHitMarker(tessellator, trajectory.hitPoint, camX, camY, camZ,
                        red, green, blue, alpha);
            }
        } finally {
            GL11.glDisable(GL11.GL_LINE_SMOOTH);
            GL11.glLineWidth(1.0F);
            EspRenderer.endWorldBatch();
        }
    }

    private static void drawHitMarker(Tessellator tessellator, Vec3 point,
                                      double camX, double camY, double camZ,
                                      int red, int green, int blue, int alpha) {
        double x = point.xCoord - camX;
        double y = point.yCoord - camY;
        double z = point.zCoord - camZ;
        double size = HIT_MARKER_SIZE;

        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        line(wr, x - size, y, z, x + size, y, z, red, green, blue, alpha);
        line(wr, x, y - size, z, x, y + size, z, red, green, blue, alpha);
        line(wr, x, y, z - size, x, y, z + size, red, green, blue, alpha);
        tessellator.draw();
    }

    private static float interpolateAngle(float previous, float current, float partialTicks) {
        return previous + partialTicks * MathHelper.wrapAngleTo180_float(current - previous);
    }

    private static void line(WorldRenderer wr, double x1, double y1, double z1,
                             double x2, double y2, double z2,
                             int red, int green, int blue, int alpha) {
        vertex(wr, x1, y1, z1, red, green, blue, alpha);
        vertex(wr, x2, y2, z2, red, green, blue, alpha);
    }

    private static void vertex(WorldRenderer wr, double x, double y, double z,
                               int red, int green, int blue, int alpha) {
        wr.pos(x, y, z).color(red, green, blue, alpha).endVertex();
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }

    private static final class ProjectileSpec {

        final double speed;
        final double gravity;
        final double drag;
        final double waterDrag;
        final double pitchOffset;

        ProjectileSpec(double speed, double gravity, double drag, double waterDrag,
                       double pitchOffset) {
            this.speed = speed;
            this.gravity = gravity;
            this.drag = drag;
            this.waterDrag = waterDrag;
            this.pitchOffset = pitchOffset;
        }
    }

    private static final class Trajectory {

        final List<Vec3> points;
        final Vec3 hitPoint;

        Trajectory(List<Vec3> points, Vec3 hitPoint) {
            this.points = points;
            this.hitPoint = hitPoint;
        }
    }
}
