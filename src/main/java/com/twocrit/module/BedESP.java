package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Draws beds and, optionally, obsidian through walls.
 *
 * <p>Beds and obsidian are found by reading the loaded chunk section arrays instead of
 * querying every block in range. The two halves of a bed are merged into one box so their
 * edges do not overlap.</p>
 */
public class BedESP extends BlockEspModule {

    private final ColorSetting bedColorSetting = new ColorSetting("Bed Color", 0xFF629EC9);
    private final BooleanSetting obsidianSetting = new BooleanSetting("Obsidian", false);
    private final ColorSetting obsidianColorSetting =
            new ColorSetting("Obsidian Color", 0xFF6D13A8);

    public BedESP() {
        super("BedESP");
        settings.add(bedColorSetting);
        settings.add(obsidianSetting);
        settings.add(obsidianColorSetting);
        addSharedSettings();
    }

    @Override
    protected void collectTargets(World world) {
        collectScannedBlocks(world);
    }

    /**
     * Reads the loaded chunk sections once and keeps only beds and obsidian. Section data packs
     * the block id in the high four bits, so this avoids a world lookup for every block.
     */
    private void collectScannedBlocks(World world) {
        List<BlockPos> beds = new ArrayList<BlockPos>();
        List<BlockPos> obsidian = new ArrayList<BlockPos>();
        int chunkRadius = (int) Math.ceil(rangeSetting.getValue() / 16.0D);
        int centerX = MathHelper.floor_double(mc.thePlayer.posX) >> 4;
        int centerZ = MathHelper.floor_double(mc.thePlayer.posZ) >> 4;
        int bedId = Block.getIdFromBlock(Blocks.bed);
        int obsidianId = Block.getIdFromBlock(Blocks.obsidian);

        for (int chunkX = centerX - chunkRadius; chunkX <= centerX + chunkRadius; chunkX++) {
            for (int chunkZ = centerZ - chunkRadius; chunkZ <= centerZ + chunkRadius; chunkZ++) {
                if (!world.getChunkProvider().chunkExists(chunkX, chunkZ)) continue;
                Chunk chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
                ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
                for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
                    ExtendedBlockStorage section = sections[sectionIndex];
                    if (section == null || section.isEmpty()) continue;

                    char[] data = section.getData();
                    int baseY = sectionIndex << 4;
                    for (int index = 0; index < data.length; index++) {
                        int id = data[index] >> 4;
                        if (id == bedId) {
                            beds.add(new BlockPos(
                                    chunkX * 16 + (index & 15),
                                    baseY + (index >> 8),
                                    chunkZ * 16 + ((index >> 4) & 15)));
                        } else if (obsidianSetting.getValue() && id == obsidianId) {
                            obsidian.add(new BlockPos(
                                    chunkX * 16 + (index & 15),
                                    baseY + (index >> 8),
                                    chunkZ * 16 + ((index >> 4) & 15)));
                        }
                    }
                }
            }
        }

        addBedTargets(world, beds);
        if (obsidianSetting.getValue()) addObsidianTargets(obsidian);
    }

    private void addBedTargets(World world, List<BlockPos> beds) {
        Set<BlockPos> visited = new HashSet<BlockPos>();
        int color = opaque(bedColorSetting.getValue());

        for (BlockPos pos : beds) {
            if (visited.contains(pos)) continue;
            visited.add(pos);

            AxisAlignedBB box = blockBox(pos);
            BlockPos partnerPos = null;
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof BlockBed) {
                EnumFacing facing = state.getValue(BlockBed.FACING);
                BlockBed.EnumPartType part = state.getValue(BlockBed.PART);
                BlockPos partner = part == BlockBed.EnumPartType.HEAD
                        ? pos.offset(facing.getOpposite()) : pos.offset(facing);
                if (world.getBlockState(partner).getBlock() == Blocks.bed) {
                    partnerPos = partner;
                    visited.add(partner);
                    box = box.union(blockBox(partner));
                }
            }

            if (!withinRange(box) || targets.size() >= MAX_TARGETS) continue;
            targets.add(new Target(box, color));
            targetPositions.add(pos);
            if (partnerPos != null) targetPositions.add(partnerPos);
        }
    }

    private void addObsidianTargets(List<BlockPos> obsidian) {
        int color = opaque(obsidianColorSetting.getValue());
        for (BlockPos pos : obsidian) {
            if (targets.size() >= MAX_TARGETS) return;
            AxisAlignedBB box = blockBox(pos);
            if (!withinRange(box)) continue;
            targets.add(new Target(box, color));
            targetPositions.add(pos);
        }
    }
}
