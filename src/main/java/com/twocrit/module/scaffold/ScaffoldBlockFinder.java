package com.twocrit.module.scaffold;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockCake;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockSoulSand;
import net.minecraft.block.BlockTNT;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.BlockWorkbench;
import net.minecraft.client.Minecraft;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;

/**
 * Moon Client's ScaffoldWalk block search ({@code MoonClass_lu}).
 *
 * <p>Every block within five cells horizontally and two below the feet is checked, the nearest
 * valid one within {@code Search radius} wins, and its facing is the axis from that block to
 * the cell under the player.</p>
 *
 * <p>Moon's filter rejects containers, workbenches, trapdoors, fence gates, doors, beds and
 * cake, then rejects falling blocks, TNT and soul sand. The decompiled 4.1 method names do not
 * survive decompilation cleanly, so the movement test comes from Moon's readable 4.0 BlockUtil:
 * a remaining block must stop movement.</p>
 */
public final class ScaffoldBlockFinder {

    private static final Minecraft mc = Minecraft.getMinecraft();

    private final int[][] offsets;
    private BlockPos blockPos;
    private EnumFacing facing;

    public ScaffoldBlockFinder() {
        offsets = new int[11 * 3 * 11][];
        int index = 0;
        for (int x = -5; x <= 5; x++) {
            for (int y = 0; y > -3; y--) {
                for (int z = -5; z <= 5; z++) {
                    offsets[index++] = new int[]{x, y, z};
                }
            }
        }
    }

    /** Moon's {@code findNearestBlock}: fills or clears the result for this tick. */
    public void findNearestBlock(BlockPos target, double range) {
        if (target == null || mc.thePlayer == null || mc.theWorld == null) {
            clear();
            return;
        }
        BlockPos nearest = null;
        double nearestDistance = Integer.MAX_VALUE;
        Vec3 player = mc.thePlayer.getPositionVector();

        for (int[] offset : offsets) {
            BlockPos current = target.add(offset[0], offset[1], offset[2]);
            Vec3 center = new Vec3(current.getX() + 0.5D, current.getY() + 0.5D,
                    current.getZ() + 0.5D);
            double distance = player.distanceTo(center);
            Block block = mc.theWorld.getBlockState(current).getBlock();
            if (isValidBlock(block) && distance <= range && distance < nearestDistance) {
                nearest = current;
                nearestDistance = distance;
            }
        }

        if (nearest != null) {
            EnumFacing found = EnumFacing.getFacingFromVector(
                    target.getX() - nearest.getX(),
                    target.getY() - nearest.getY(),
                    target.getZ() - nearest.getZ());
            if (found != null) {
                blockPos = nearest;
                facing = found;
                return;
            }
        }
        clear();
    }

    private boolean isValidBlock(Block block) {
        if (block == null || isInvalidBlock(block)) return false;
        if (block instanceof BlockFalling || block instanceof BlockTNT
                || block instanceof BlockSoulSand) {
            return false;
        }
        return block.getMaterial().blocksMovement();
    }

    private boolean isInvalidBlock(Block block) {
        return block instanceof BlockContainer
                || block instanceof BlockWorkbench
                || block instanceof BlockTrapDoor
                || block instanceof BlockFenceGate
                || block instanceof BlockDoor
                || block instanceof BlockBed
                || block instanceof BlockCake;
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    public EnumFacing getFacing() {
        return facing;
    }

    public void clear() {
        blockPos = null;
        facing = null;
    }
}
