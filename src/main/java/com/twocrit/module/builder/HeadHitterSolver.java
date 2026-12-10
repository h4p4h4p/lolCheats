package com.twocrit.module.builder;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The path search at the heart of Head Hitter.
 *
 * <p>The roof is only useful if a block can be placed somewhere that eventually supports it.
 * Starting at the roof, the search walks through free cells until it touches a solid block and
 * records that path. Paths are capped at four cells and may not pass through the player's
 * predicted movement boxes, which is what keeps the roof from being built into the player's
 * own head.</p>
 */
public final class HeadHitterSolver {

    private HeadHitterSolver() {
    }

    public static List<HeadHitterSupport> findSupports(HeadHitterPlan plan) {
        if (plan == null || !BuilderUtil.isReplaceable(plan.roof)) {
            return new ArrayList<HeadHitterSupport>();
        }
        List<BlockPos> path = new ArrayList<BlockPos>(4);
        path.add(plan.roof);
        Set<BlockPos> visited = new HashSet<BlockPos>();
        visited.add(plan.roof);
        List<HeadHitterSupport> result = new ArrayList<HeadHitterSupport>();
        search(plan, plan.roof, path, visited, result);
        return result;
    }

    private static void search(HeadHitterPlan plan, BlockPos position, List<BlockPos> path,
                               Set<BlockPos> visited, List<HeadHitterSupport> result) {
        for (EnumFacing facing : EnumFacing.VALUES) {
            if (BuilderUtil.hasCollision(position.offset(facing))) {
                result.add(new HeadHitterSupport(new ArrayList<BlockPos>(path),
                        clearance(path, plan.movement)));
                break;
            }
        }
        if (path.size() >= 4) return;

        EnumFacing vertical = null;
        for (int i = 1; i < path.size(); i++) {
            int delta = path.get(i).getY() - path.get(i - 1).getY();
            if (delta != 0) {
                vertical = delta > 0 ? EnumFacing.UP : EnumFacing.DOWN;
                break;
            }
        }

        for (EnumFacing facing : EnumFacing.VALUES) {
            if (facing.getAxis() == EnumFacing.Axis.Y && vertical != null && facing != vertical) {
                continue;
            }
            BlockPos next = position.offset(facing);
            if (next.getY() < plan.landing.getY() || next.getY() > plan.roof.getY()) continue;
            if (visited.contains(next) || !BuilderUtil.isReplaceable(next)) continue;

            AxisAlignedBB block = BuilderUtil.box(next);
            boolean intersects = false;
            for (AxisAlignedBB box : plan.movement) {
                if (box.expand(0.05D, 0.05D, 0.05D).intersectsWith(block)) {
                    intersects = true;
                    break;
                }
            }
            if (intersects) continue;
            visited.add(next);
            path.add(next);
            search(plan, next, path, visited, result);
            path.remove(path.size() - 1);
            visited.remove(next);
        }
    }

    /** The closest distance between a path block and the player's predicted movement. */
    private static double clearance(List<BlockPos> positions, List<AxisAlignedBB> movement) {
        if (positions.size() == 1) return 0.0D;
        double minimum = Double.POSITIVE_INFINITY;
        for (int i = 1; i < positions.size(); i++) {
            AxisAlignedBB block = BuilderUtil.box(positions.get(i));
            for (AxisAlignedBB box : movement) {
                double x = Math.max(0.0D, Math.max(box.minX - block.maxX,
                        block.minX - box.maxX));
                double y = Math.max(0.0D, Math.max(box.minY - block.maxY,
                        block.minY - box.maxY));
                double z = Math.max(0.0D, Math.max(box.minZ - block.maxZ,
                        block.minZ - box.maxZ));
                minimum = Math.min(minimum, x * x + y * y + z * z);
            }
        }
        return minimum;
    }

    /** True when the roof already has a collidable neighbour in two directions. */
    public static boolean hasRoofSupport(BlockPos roof) {
        if (roof == null) return false;
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            BlockPos neighbour = roof.offset(facing);
            if (!BuilderUtil.hasCollision(neighbour) || !BuilderUtil.hasCollision(neighbour.up())) {
                continue;
            }
            for (EnumFacing second : EnumFacing.VALUES) {
                if (second.getAxis() == facing.getAxis()) continue;
                if (BuilderUtil.hasCollision(neighbour.offset(second))
                        || BuilderUtil.hasCollision(neighbour.up().offset(second))) {
                    return true;
                }
            }
        }
        return false;
    }
}
