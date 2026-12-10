package com.twocrit.module.builder;

import net.minecraft.block.BlockBed;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The bed's own coordinate frame. The foot-to-head direction is forward and the lateral axis
 * is its 90-degree rotation, so a preset written once can be built around any bed facing.
 */
public final class BedAnchor {

    public final BlockPos origin;
    public final int forwardX;
    public final int forwardZ;
    public final int lateralX;
    public final int lateralZ;

    public BedAnchor(BlockPos origin, int forwardX, int forwardZ) {
        this.origin = origin;
        this.forwardX = forwardX;
        this.forwardZ = forwardZ;
        this.lateralX = -forwardZ;
        this.lateralZ = forwardX;
    }

    /** The centre of the two-block bed, used for distance and team checks. */
    public Vec3 center() {
        return new Vec3(origin.getX() + 0.5D + forwardX * 0.5D, origin.getY() + 0.5D,
                origin.getZ() + 0.5D + forwardZ * 0.5D);
    }

    /**
     * Every complete bed within {@code range} of {@code searchOrigin}.
     *
     * <p>The frame origin is separate from the search origin: the frame must stay stable while
     * the player walks around the bed, otherwise the foot/head choice would flip and the
     * preset would mirror itself. The caller supplies the player's spawn bed, activation point
     * or another stable point for that.</p>
     */
    public static List<BedAnchor> findBedsNear(Vec3 searchOrigin, Vec3 frameOrigin, int range) {
        Minecraft mc = Minecraft.getMinecraft();
        List<BedAnchor> beds = new ArrayList<BedAnchor>();
        if (mc.theWorld == null || mc.thePlayer == null || searchOrigin == null) return beds;

        int centerX = MathHelper.floor_double(searchOrigin.xCoord);
        int centerY = MathHelper.floor_double(searchOrigin.yCoord);
        int centerZ = MathHelper.floor_double(searchOrigin.zCoord);
        Set<BlockPos> visited = new HashSet<BlockPos>();

        for (int x = centerX - range; x <= centerX + range; x++) {
            for (int z = centerZ - range; z <= centerZ + range; z++) {
                for (int y = centerY - 4; y <= centerY + 4; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (visited.contains(pos)) continue;
                    if (!mc.theWorld.isBlockLoaded(pos)) continue;
                    IBlockState state = mc.theWorld.getBlockState(pos);
                    if (!(state.getBlock() instanceof BlockBed)) continue;
                    visited.add(pos);
                    BedAnchor anchor = fromBed(pos, frameOrigin);
                    if (anchor == null) continue;
                    visited.add(anchor.origin);
                    visited.add(anchor.origin.add(anchor.forwardX, 0, anchor.forwardZ));
                    beds.add(anchor);
                }
            }
        }
        return beds;
    }

    /** Builds the frame from either half of a complete bed. */
    public static BedAnchor fromBed(BlockPos bed, Vec3 origin) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || bed == null) return null;
        IBlockState state = mc.theWorld.getBlockState(bed);
        if (!(state.getBlock() instanceof BlockBed)) return null;

        EnumFacing facing = state.getValue(BlockBed.FACING);
        BlockBed.EnumPartType part = state.getValue(BlockBed.PART);
        BlockPos other = bed.offset(part == BlockBed.EnumPartType.HEAD
                ? facing.getOpposite() : facing);
        if (!(mc.theWorld.getBlockState(other).getBlock() instanceof BlockBed)) return null;

        BlockPos near = bed;
        BlockPos far = other;
        if (origin != null && near.distanceSqToCenter(origin.xCoord, origin.yCoord,
                origin.zCoord) > far.distanceSqToCenter(origin.xCoord, origin.yCoord,
                origin.zCoord)) {
            near = other;
            far = bed;
        }
        return new BedAnchor(near, far.getX() - near.getX(), far.getZ() - near.getZ());
    }

    /** Converts a preset cell into world space around this bed. */
    public BlockPos toWorld(BedDefensePlacement placement) {
        return new BlockPos(
                origin.getX() + placement.z * forwardX + placement.x * lateralX,
                origin.getY() + placement.y,
                origin.getZ() + placement.z * forwardZ + placement.x * lateralZ);
    }
}
