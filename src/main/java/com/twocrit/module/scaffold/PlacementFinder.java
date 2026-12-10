package com.twocrit.module.scaffold;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;

/**
 * The geometry the scaffold shares: memoised collision boxes, the unit box of a cell, the look
 * vector for a pair of rotations, and Coolware's world ray trace.
 */
public final class PlacementFinder {

    private static final Minecraft mc = Minecraft.getMinecraft();

    /** Collision boxes already looked up this tick, cleared when the tick changes. */
    private static final Map<BlockPos, AxisAlignedBB> BOX_CACHE = new HashMap<>();
    private static int cacheTick = Integer.MIN_VALUE;
    private static World cacheWorld;

    private PlacementFinder() {
    }

    /** The collision box of a block, or null when the cell is air or has no solid shape. */
    public static AxisAlignedBB collisionBox(BlockPos pos) {
        if (mc.theWorld == null) return null;
        int tick = mc.thePlayer == null ? 0 : mc.thePlayer.ticksExisted;
        if (cacheWorld != mc.theWorld || cacheTick != tick) {
            BOX_CACHE.clear();
            cacheWorld = mc.theWorld;
            cacheTick = tick;
        }
        if (BOX_CACHE.containsKey(pos)) return BOX_CACHE.get(pos);

        IBlockState state = mc.theWorld.getBlockState(pos);
        Block block = state.getBlock();
        AxisAlignedBB box = block.getMaterial().isReplaceable() ? null
                : block.getCollisionBoundingBox(mc.theWorld, pos, state);
        BOX_CACHE.put(pos, box);
        return box;
    }

    /** Drops the per-tick snapshot, e.g. after a placement changed a cell. */
    public static void clearCache() {
        BOX_CACHE.clear();
        cacheTick = Integer.MIN_VALUE;
        cacheWorld = null;
    }

    /**
     * True when a ray from {@code eyes} along {@code yaw}/{@code pitch} lands on the given face
     * of {@code pos}. This is the client half of the server's block-place check: the server
     * traces the rotation its last movement packet carried, and only a face that ray reaches
     * can be placed.
     */
    public static boolean aimsAt(Vec3 eyes, float yaw, float pitch, double reach,
                                 BlockPos pos, EnumFacing side) {
        MovingObjectPosition trace = rayTrace(eyes, yaw, pitch, reach);
        return trace != null
                && trace.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                && pos != null && pos.equals(trace.getBlockPos())
                && trace.sideHit == side;
    }

    /** A ray from the eyes with Coolware's world trace flags. */
    public static MovingObjectPosition rayTrace(Vec3 eyes, float yaw, float pitch, double reach) {
        if (mc.theWorld == null || eyes == null) return null;
        Vec3 look = lookVector(yaw, pitch);
        return mc.theWorld.rayTraceBlocks(eyes,
                eyes.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach),
                false, false, true);
    }

    /** Vanilla's look vector for a pair of rotations. */
    private static Vec3 lookVector(float yaw, float pitch) {
        float f = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI);
        float f1 = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float f2 = -MathHelper.cos(-pitch * 0.017453292F);
        float f3 = MathHelper.sin(-pitch * 0.017453292F);
        return new Vec3(f1 * f2, f3, f * f2);
    }
}
