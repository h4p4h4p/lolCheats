package com.twocrit.module.builder;

import com.twocrit.module.scaffold.PlacementTarget;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;

/**
 * One cell the Builder wants filled, the material it accepts and the click solved for it.
 *
 * <p>Bed Defense carries a {@link BedDefenseBlockType}, so the slot picker can match any wool,
 * wood or glass colour; the other features leave the type null and pick by hardness.</p>
 */
public final class BuilderBlockFilter {

    public final BlockPos position;
    public final BedDefenseBlockType type;
    public final int blockId;
    public EnumFacing facing;
    public PlacementTarget cachedPlacement;
    public boolean preferSoft;
    public boolean completed;

    public BuilderBlockFilter(BlockPos position, EnumFacing facing, BedDefenseBlockType type,
                              int blockId) {
        this.position = position;
        this.facing = facing;
        this.type = type;
        this.blockId = blockId;
    }

    public boolean matches(ItemStack stack) {
        if (type == null || stack == null || !(stack.getItem() instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        if (type != BedDefenseBlockType.OTHER) return type.blocks.contains(block);
        return blockId == Block.getIdFromBlock(block);
    }

    public boolean matches(IBlockState state) {
        if (type == null || state == null) return false;
        Block block = state.getBlock();
        if (type != BedDefenseBlockType.OTHER) return type.blocks.contains(block);
        return blockId == Block.getIdFromBlock(block);
    }
}
