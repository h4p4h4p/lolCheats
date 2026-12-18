package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared block ESP scan, grouping and render loop for {@link ChestESP} and {@link BedESP}.
 *
 * <p>Each module owns its own settings and target collector. This class keeps the range,
 * fill, outline, through-walls and group rows, the half-second scan cache, the box grouping
 * and the world render batch in one place so the two modules cannot drift apart.</p>
 */
public abstract class BlockEspModule extends Module {

    protected static final long SCAN_INTERVAL_NANOS = 500_000_000L;
    protected static final int FILL_ALPHA = 55;
    protected static final int MAX_TARGETS = 512;

    protected final SliderSetting rangeSetting =
            new SliderSetting("Range", 32.0D, 8.0D, 64.0D, 8.0D);
    protected final BooleanSetting fillSetting = new BooleanSetting("Fill", true);
    protected final BooleanSetting outlineSetting = new BooleanSetting("Outline", true);
    protected final BooleanSetting throughWallsSetting =
            new BooleanSetting("Through Walls", true);
    protected final BooleanSetting groupSetting = new BooleanSetting("Group", true);

    protected final Minecraft mc = Minecraft.getMinecraft();
    protected final List<Target> targets = new ArrayList<Target>();
    protected final Set<BlockPos> targetPositions = new HashSet<BlockPos>();

    private World lastWorld;
    private long lastScanNanos;

    protected BlockEspModule(String name) {
        super(name, Category.VISUALS);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /** Adds the shared rows after the module's own rows, so its own rows stay at the top. */
    protected void addSharedSettings() {
        settings.add(rangeSetting);
        settings.add(fillSetting);
        settings.add(outlineSetting);
        settings.add(throughWallsSetting);
        settings.add(groupSetting);
    }

    @Override
    public String getTag() {
        return Math.round(rangeSetting.getValue()) + "m";
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;
        if (!fillSetting.getValue() && !outlineSetting.getValue()) return;

        refreshTargets();
        if (targets.isEmpty() && !hasExtraTarget()) return;

        boolean throughWalls = throughWallsSetting.getValue();
        boolean outline = outlineSetting.getValue();
        int fillAlpha = fillSetting.getValue() ? FILL_ALPHA : 0;

        EspRenderer.beginWorldBatch(throughWalls);
        try {
            for (Target target : targets) {
                EspRenderer.renderWorldBox(target.box, EspRenderer.MODE_3D, target.color,
                        throughWalls, false, fillAlpha, outline);
            }
            renderExtraTarget(throughWalls, fillAlpha, outline);
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    /** Collects this module's targets into {@link #targets} and {@link #targetPositions}. */
    protected abstract void collectTargets(World world);

    /** True when this module has something to draw besides the collected targets. */
    protected boolean hasExtraTarget() {
        return false;
    }

    /** Draws the extra target inside the shared world batch. */
    protected void renderExtraTarget(boolean throughWalls, int fillAlpha, boolean outline) {
    }

    private void refreshTargets() {
        World world = mc.theWorld;
        if (world == null) return;

        if (world != lastWorld) {
            lastWorld = world;
            lastScanNanos = 0L;
            targets.clear();
            targetPositions.clear();
        }

        long now = System.nanoTime();
        if (lastScanNanos != 0L && now - lastScanNanos < SCAN_INTERVAL_NANOS) return;
        lastScanNanos = now;
        targets.clear();
        targetPositions.clear();
        collectTargets(world);
        if (groupSetting.getValue()) groupTargets();
    }

    /**
     * Merges touching boxes of the same colour into one outline, so a chest wall or a vein of
     * obsidian reads as a single target instead of a stack of overlapping boxes. Greedy: one
     * pass grows each group as far as it can, and a second pass confirms nothing is left.
     */
    protected void groupTargets() {
        boolean merged = true;
        while (merged && targets.size() > 1) {
            merged = false;
            for (int i = 0; i < targets.size(); i++) {
                Target current = targets.get(i);
                for (int j = targets.size() - 1; j > i; j--) {
                    Target other = targets.get(j);
                    if (current.color != other.color) continue;
                    if (!touches(current.box, other.box)) continue;
                    current = new Target(current.box.union(other.box), current.color);
                    targets.set(i, current);
                    targets.remove(j);
                    merged = true;
                }
            }
        }
    }

    /** Overlap, or share a face, edge or corner; blocks a block apart stay separate. */
    private static boolean touches(AxisAlignedBB first, AxisAlignedBB second) {
        double epsilon = 0.01D;
        return first.minX <= second.maxX + epsilon && first.maxX >= second.minX - epsilon
                && first.minY <= second.maxY + epsilon && first.maxY >= second.minY - epsilon
                && first.minZ <= second.maxZ + epsilon && first.maxZ >= second.minZ - epsilon;
    }

    protected boolean withinRange(AxisAlignedBB box) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return false;
        double range = rangeSetting.getValue();
        return distanceSq(player.getEntityBoundingBox(), box) <= range * range;
    }

    private static double distanceSq(AxisAlignedBB first, AxisAlignedBB second) {
        double dx = Math.max(Math.max(first.minX - second.maxX, second.minX - first.maxX), 0.0D);
        double dy = Math.max(Math.max(first.minY - second.maxY, second.minY - first.maxY), 0.0D);
        double dz = Math.max(Math.max(first.minZ - second.maxZ, second.minZ - first.maxZ), 0.0D);
        return dx * dx + dy * dy + dz * dz;
    }

    protected static AxisAlignedBB blockBox(BlockPos pos) {
        return new AxisAlignedBB(
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
    }

    protected static int opaque(int color) {
        return 0xFF000000 | (color & 0xFFFFFF);
    }

    @Override
    public void onEnable() {
        lastWorld = null;
        lastScanNanos = 0L;
        targets.clear();
        targetPositions.clear();
    }

    @Override
    public void onDisable() {
        lastWorld = null;
        lastScanNanos = 0L;
        targets.clear();
        targetPositions.clear();
    }

    protected static final class Target {

        final AxisAlignedBB box;
        final int color;

        Target(AxisAlignedBB box, int color) {
            this.box = box;
            this.color = color;
        }
    }
}
