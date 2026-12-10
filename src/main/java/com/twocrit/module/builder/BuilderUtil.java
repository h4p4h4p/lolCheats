package com.twocrit.module.builder;

import com.twocrit.module.scaffold.PlacementFinder;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Vec3;
import net.minecraft.world.WorldSettings;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Block lookups shared by the Builder's features and its placement loop. */
public final class BuilderUtil {

    private static final Minecraft mc = Minecraft.getMinecraft();

    /**
     * Blocks that are full cubes but should not be placed by an automatic builder: a container
     * opens on the same right click, and gravity blocks or webs do not stay where they are put.
     */
    private static final Set<Block> BLACKLIST = Collections.unmodifiableSet(
            new HashSet<Block>(Arrays.asList(
                    Blocks.chest,
                    Blocks.trapped_chest,
                    Blocks.ender_chest,
                    Blocks.crafting_table,
                    Blocks.furnace,
                    Blocks.lit_furnace,
                    Blocks.anvil,
                    Blocks.brewing_stand,
                    Blocks.enchanting_table,
                    Blocks.dispenser,
                    Blocks.dropper,
                    Blocks.hopper,
                    Blocks.beacon,
                    Blocks.tnt,
                    Blocks.web,
                    Blocks.sand,
                    Blocks.gravel
            )));

    private BuilderUtil() {
    }

    public static boolean isReplaceable(BlockPos pos) {
        if (mc.theWorld == null || pos == null || !mc.theWorld.isBlockLoaded(pos)) return false;
        IBlockState state = mc.theWorld.getBlockState(pos);
        return state.getBlock().isReplaceable(mc.theWorld, pos);
    }

    public static boolean hasCollision(BlockPos pos) {
        return PlacementFinder.collisionBox(pos) != null;
    }

    public static double reach() {
        return mc.playerController == null ? 4.5D : mc.playerController.getBlockReachDistance();
    }

    public static boolean creative() {
        return mc.playerController != null
                && mc.playerController.getCurrentGameType() == WorldSettings.GameType.CREATIVE;
    }

    public static Vec3 center(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    /** 1.8.9 has no BlockPos constructor for AxisAlignedBB. */
    public static AxisAlignedBB box(BlockPos pos) {
        return new AxisAlignedBB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1.0D, pos.getY() + 1.0D, pos.getZ() + 1.0D);
    }

    /** A block the builder can place without opening a screen or dropping it again. */
    public static boolean isPlaceable(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0 || !(stack.getItem() instanceof ItemBlock)) {
            return false;
        }
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        if (BLACKLIST.contains(block)) return false;
        if (block.getMaterial() == null || !block.getMaterial().isSolid()) return false;
        return block.getBlockBoundsMaxX() - block.getBlockBoundsMinX() == 1.0D
                && block.getBlockBoundsMaxY() - block.getBlockBoundsMinY() == 1.0D
                && block.getBlockBoundsMaxZ() - block.getBlockBoundsMinZ() == 1.0D;
    }

    public static boolean matchesMaterial(ItemStack stack, BuilderBlockFilter filter) {
        if (filter.type != null) return filter.matches(stack);
        return isPlaceable(stack);
    }

    /** A full cube's hardness, or null when the stack is not a usable building block. */
    public static Double hardness(ItemStack stack) {
        if (!isPlaceable(stack)) return null;
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        return (double) block.getBlockHardness(mc.theWorld, BlockPos.ORIGIN);
    }
}
