package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.util.EspRenderer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityDispenser;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.tileentity.TileEntityMobSpawner;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Set;

/**
 * Draws containers through walls and highlights the block under the crosshair.
 *
 * <p>Containers come from the loaded tile entities. Double chests are merged into one box so
 * their edges do not overlap. The look target is the block the crosshair is on, drawn with its
 * own colour and skipped when the container scan already covers that position.</p>
 */
public class ChestESP extends BlockEspModule {

    private final BooleanSetting lookingAtSetting = new BooleanSetting("Looking At", true);
    private final ColorSetting lookColorSetting = new ColorSetting("Look Color", 0xFF435AD1);
    private final ColorSetting containerColorSetting =
            new ColorSetting("Container Color", 0xFFE7994C);

    public ChestESP() {
        super("ChestESP");
        settings.add(lookingAtSetting);
        settings.add(lookColorSetting);
        settings.add(containerColorSetting);
        addSharedSettings();
    }

    @Override
    protected void collectTargets(World world) {
        collectContainers(world);
    }

    @Override
    protected boolean hasExtraTarget() {
        if (!lookingAtSetting.getValue()) return false;
        MovingObjectPosition hit = mc.objectMouseOver;
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;
    }

    @Override
    protected void renderExtraTarget(boolean throughWalls, int fillAlpha, boolean outline) {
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
}
