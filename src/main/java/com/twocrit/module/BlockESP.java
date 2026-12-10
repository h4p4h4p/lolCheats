package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityDispenser;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.tileentity.TileEntityMobSpawner;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Fills and outlines the block under the crosshair and useful blocks around the player.
 *
 * <p>Containers come from the loaded tile entities. Beds and obsidian are found by reading the
 * chunk section arrays instead of querying every block in range, and the resulting list is
 * cached for half a second. Double chests and the two halves of a bed are merged into one box
 * so their edges do not overlap.</p>
 */
public class BlockESP extends Module {

    private static final long SCAN_INTERVAL_NANOS = 500_000_000L;
    private static final int FILL_ALPHA = 55;
    private static final int MAX_TARGETS = 512;

    private final BooleanSetting lookingAtSetting = new BooleanSetting("Looking At", true);
    private final ColorSetting lookColorSetting = new ColorSetting("Look Color", 0xFF435AD1);
    private final BooleanSetting containersSetting = new BooleanSetting("Containers", true);
    private final ColorSetting containerColorSetting =
            new ColorSetting("Container Color", 0xFFE7994C);
    private final BooleanSetting bedsSetting = new BooleanSetting("Beds", false);
    private final ColorSetting bedColorSetting = new ColorSetting("Bed Color", 0xFF629EC9);
    private final BooleanSetting obsidianSetting = new BooleanSetting("Obsidian", false);
    private final ColorSetting obsidianColorSetting =
            new ColorSetting("Obsidian Color", 0xFF6D13A8);
    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 32.0D, 8.0D, 64.0D, 8.0D);
    private final BooleanSetting fillSetting = new BooleanSetting("Fill", true);
    private final BooleanSetting outlineSetting = new BooleanSetting("Outline", true);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", true);
    private final BooleanSetting groupSetting = new BooleanSetting("Group", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<Target> targets = new ArrayList<Target>();
    private final Set<BlockPos> targetPositions = new HashSet<BlockPos>();

    private World lastWorld;
    private long lastScanNanos;

    public BlockESP() {
        super("BlockESP", Category.RENDER);
        settings.add(lookingAtSetting);
        settings.add(lookColorSetting);
        settings.add(containersSetting);
        settings.add(containerColorSetting);
        settings.add(bedsSetting);
        settings.add(bedColorSetting);
        settings.add(obsidianSetting);
        settings.add(obsidianColorSetting);
        settings.add(rangeSetting);
        settings.add(fillSetting);
        settings.add(outlineSetting);
        settings.add(throughWallsSetting);
        settings.add(groupSetting);
        MinecraftForge.EVENT_BUS.register(this);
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
        if (targets.isEmpty() && !lookingAtSetting.getValue()) return;

        boolean throughWalls = throughWallsSetting.getValue();
        boolean outline = outlineSetting.getValue();
        int fillAlpha = fillSetting.getValue() ? FILL_ALPHA : 0;

        EspRenderer.beginWorldBatch(throughWalls);
        try {
            for (Target target : targets) {
                EspRenderer.renderWorldBox(target.box, EspRenderer.MODE_3D, target.color,
                        throughWalls, false, fillAlpha, outline);
            }
            renderLookTarget(throughWalls, fillAlpha, outline);
        } finally {
            EspRenderer.endWorldBatch();
        }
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
        collectTargets(world);
    }

    private void collectTargets(World world) {
        targets.clear();
        targetPositions.clear();
        if (containersSetting.getValue()) collectContainers(world);
        if (bedsSetting.getValue() || obsidianSetting.getValue()) collectScannedBlocks(world);
        if (groupSetting.getValue()) groupTargets();
    }

    /**
     * Merges touching boxes of the same colour into one outline, so a chest wall or a vein of
     * obsidian reads as a single target instead of a stack of overlapping boxes. Greedy: one
     * pass grows each group as far as it can, and a second pass confirms nothing is left.
     */
    private void groupTargets() {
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

    private void collectContainers(World world) {
        Set<BlockPos> visited = new HashSet<BlockPos>();
        int color = opaque(containerColorSetting.getValue());

        for (TileEntity tile : world.loadedTileEntityList) {
            if (!isContainer(tile)) continue;
            BlockPos pos = tile.getPos();
            if (visited.contains(pos)) continue;
            if (world.getBlockState(pos).getBlock() != tile.getBlockType()) continue;

            AxisAlignedBB box = blockBox(pos);
            BlockPos partnerPos = null;
            if (tile instanceof TileEntityChest) {
                TileEntityChest chest = (TileEntityChest) tile;
                chest.checkForAdjacentChests();
                TileEntityChest partner = adjacentChest(chest);
                if (partner != null) {
                    BlockPos adjacentPos = partner.getPos();
                    if (!visited.contains(adjacentPos)) {
                        partnerPos = adjacentPos;
                        box = box.union(blockBox(adjacentPos));
                    }
                }
            }

            visited.add(pos);
            if (partnerPos != null) visited.add(partnerPos);

            if (!withinRange(box) || targets.size() >= MAX_TARGETS) continue;
            targets.add(new Target(box, color));
            targetPositions.add(pos);
            if (partnerPos != null) targetPositions.add(partnerPos);
        }
    }

    private static boolean isContainer(TileEntity tile) {
        return tile instanceof TileEntityChest
                || tile instanceof TileEntityEnderChest
                || tile instanceof TileEntityHopper
                || tile instanceof TileEntityDispenser
                || tile instanceof TileEntityMobSpawner;
    }

    private static TileEntityChest adjacentChest(TileEntityChest chest) {
        if (chest.adjacentChestZNeg != null) return chest.adjacentChestZNeg;
        if (chest.adjacentChestXNeg != null) return chest.adjacentChestXNeg;
        if (chest.adjacentChestXPos != null) return chest.adjacentChestXPos;
        return chest.adjacentChestZPos;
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
                        if (bedsSetting.getValue() && id == bedId) {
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

        if (bedsSetting.getValue()) addBedTargets(world, beds);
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

    private void renderLookTarget(boolean throughWalls, int fillAlpha, boolean outline) {
        if (!lookingAtSetting.getValue()) return;

        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;
        BlockPos pos = hit.getBlockPos();
        if (pos == null || targetPositions.contains(pos)) return;

        IBlockState state = mc.theWorld.getBlockState(pos);
        if (state.getBlock() == Blocks.air) return;

        EspRenderer.renderWorldBox(blockBox(pos), EspRenderer.MODE_3D,
                opaque(lookColorSetting.getValue()), throughWalls, false, fillAlpha, outline);
    }

    private boolean withinRange(AxisAlignedBB box) {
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

    private static AxisAlignedBB blockBox(BlockPos pos) {
        return new AxisAlignedBB(
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
    }

    private static int opaque(int color) {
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

    private static final class Target {

        final AxisAlignedBB box;
        final int color;

        Target(AxisAlignedBB box, int color) {
            this.box = box;
            this.color = color;
        }
    }
}
