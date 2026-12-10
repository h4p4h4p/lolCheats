package com.twocrit.module.builder;

import com.twocrit.module.Builder;
import com.twocrit.util.RotationUtil;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * OpenAdjust's Block In: seal the player inside a one-block shell.
 *
 * <p>The immediate target is the cell two blocks above the feet, which is the roof over the
 * head. If that is already occupied, the search expands to any air cell above eye level with a
 * solid neighbour, and finally to the four sides of the feet and head cells. The enclosure
 * search then walks outward from those sides for five cells, which catches the gap above a
 * block the player is standing beside.</p>
 */
public final class BlockInFeature extends BuilderFeature {

    private BlockPos anchor;

    public BlockInFeature(Builder builder) {
        super(builder);
    }

    @Override
    public void activate() {
        anchor = null;
        clearTarget();
    }

    @Override
    public void update() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;

        BlockPos current = new BlockPos(player.posX, player.posY, player.posZ);
        BuildTarget active = builder.placer().target();
        if (active != null) {
            if (active.pending.isEmpty()) {
                clearTarget();
            } else {
                BlockPos pending = active.pending.get(0).position;
                boolean sameAnchor = anchor != null && anchor.equals(current);
                boolean reachable = player.getPositionEyes(1.0F).distanceTo(
                        BuilderUtil.center(pending)) <= BuilderUtil.reach();
                if (sameAnchor && reachable) return;
                clearTarget();
            }
        }

        anchor = current;
        BuilderBlockFilter next = selectImmediatePlacement();
        if (next == null) next = selectEnclosurePlacement();
        if (next == null) return;

        List<BuilderBlockFilter> positions = new ArrayList<BuilderBlockFilter>(1);
        positions.add(next);
        setTarget(new BuildTarget(positions, new ArrayList<BuilderBlockFilter>(positions),
                builder.waitToPlace(), true, builder.rotations(), builder.renderVisuals()));
    }

    @Override
    public void reset() {
        anchor = null;
        super.reset();
    }

    @Override
    public void applyMovement(MovementInput input) {
        if (!builder.optimizeMovement() || anchor == null) return;
        // The source only cancels the walk once the feet are over the anchor. It does not
        // pull the player in, so the player keeps the last step they made.
        if (centered(anchor)) {
            input.moveForward = 0.0F;
            input.moveStrafe = 0.0F;
        }
    }

    @Override
    public String status() {
        return builder.placer().target() == null ? "Block In" : "Sealing";
    }

    /** The roof cell first, then any reachable air cell above the eyes. */
    private BuilderBlockFilter selectImmediatePlacement() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        BlockPos below = anchor.up(2);
        if (!BuilderUtil.isReplaceable(below)) return null;

        if (!BuilderUtil.box(below).intersectsWith(player.getEntityBoundingBox())) {
            BuilderBlockFilter candidate = new BuilderBlockFilter(below, EnumFacing.NORTH,
                    null, -1);
            candidate.cachedPlacement = builder.placer().findPlacement(candidate);
            if (candidate.cachedPlacement != null) return candidate;
        }

        Vec3 eyes = player.getPositionEyes(1.0F);
        double reach = BuilderUtil.reach();
        Set<BlockPos> visited = new HashSet<BlockPos>();
        List<BlockPos> candidates = new ArrayList<BlockPos>();
        int minY = MathHelper.floor_double(eyes.yCoord);
        int maxY = MathHelper.floor_double(eyes.yCoord + reach);
        int minX = MathHelper.floor_double(eyes.xCoord - reach);
        int maxX = MathHelper.floor_double(eyes.xCoord + reach);
        int minZ = MathHelper.floor_double(eyes.zCoord - reach);
        int maxZ = MathHelper.floor_double(eyes.zCoord + reach);

        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos support = new BlockPos(x, y, z);
                    if (!BuilderUtil.hasCollision(support)) continue;
                    if (eyes.distanceTo(BuilderUtil.center(support)) > reach) continue;
                    for (EnumFacing facing : EnumFacing.VALUES) {
                        BlockPos next = support.offset(facing);
                        if (next.getY() <= minY) continue;
                        if (!BuilderUtil.isReplaceable(next)) continue;
                        if (BuilderUtil.box(next).intersectsWith(
                                player.getEntityBoundingBox())) continue;
                        if (visited.add(next)) candidates.add(next);
                    }
                }
            }
        }

        final BlockPos above = below;
        candidates.sort(Comparator.comparingDouble(position -> above.distanceSq(position)));
        for (BlockPos position : candidates) {
            BuilderBlockFilter candidate = new BuilderBlockFilter(position, EnumFacing.NORTH,
                    null, -1);
            candidate.preferSoft = true;
            candidate.cachedPlacement = builder.placer().findPlacement(candidate);
            if (candidate.cachedPlacement != null) return candidate;
        }
        return null;
    }

    /** The four sides of the feet and head, then five cells outward from them. */
    private BuilderBlockFilter selectEnclosurePlacement() {
        List<BlockPos> positions = new ArrayList<BlockPos>();
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            for (BlockPos base : new BlockPos[]{anchor, anchor.up()}) {
                BlockPos position = base.offset(facing);
                if (BuilderUtil.isReplaceable(position)) positions.add(position);
            }
        }
        if (positions.isEmpty()) return null;

        BuilderBlockFilter placement = selectPlacement(positions, false);
        if (placement != null) return placement;

        List<BlockPos> frontier = new ArrayList<BlockPos>(positions);
        Set<BlockPos> visited = new HashSet<BlockPos>(positions);
        for (int depth = 0; depth < 5 && !frontier.isEmpty(); depth++) {
            List<BlockPos> next = new ArrayList<BlockPos>();
            for (BlockPos position : frontier) {
                for (EnumFacing facing : EnumFacing.VALUES) {
                    BlockPos neighbour = position.offset(facing);
                    if (!BuilderUtil.isReplaceable(neighbour)) continue;
                    if (!visited.add(neighbour)) continue;
                    if (hasExposedNeighbor(neighbour)) next.add(neighbour);
                }
            }
            placement = selectPlacement(next, true);
            if (placement != null) return placement;
            frontier.clear();
            frontier.addAll(next);
        }
        return null;
    }

    /** A cell whose shell is still open, so extending the enclosure has somewhere to go. */
    private boolean hasExposedNeighbor(BlockPos position) {
        BlockPos above = anchor.up();
        for (EnumFacing facing : EnumFacing.VALUES) {
            BlockPos neighbour = position.offset(facing);
            if (!BuilderUtil.isReplaceable(neighbour)
                    && !neighbour.equals(anchor) && !neighbour.equals(above)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasCollidableNeighbor(BlockPos position) {
        for (EnumFacing facing : EnumFacing.VALUES) {
            if (BuilderUtil.hasCollision(position.offset(facing))) return true;
        }
        return false;
    }

    private BuilderBlockFilter selectPlacement(List<BlockPos> positions, boolean preferSoft) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        final Vec3 eyes = player.getPositionEyes(1.0F);
        positions.sort(Comparator.comparingDouble(position -> {
            float[] angles = RotationUtil.getRotations(BuilderUtil.center(position), eyes);
            float yaw = MathHelper.wrapAngleTo180_float(angles[0] - player.rotationYaw);
            float pitch = angles[1] - player.rotationPitch;
            return Math.abs(yaw) + Math.abs(pitch);
        }));

        double reach = BuilderUtil.reach();
        for (BlockPos position : positions) {
            if (eyes.distanceTo(BuilderUtil.center(position)) > reach) continue;
            if (BuilderUtil.box(position).intersectsWith(player.getEntityBoundingBox())) {
                continue;
            }
            if (!hasCollidableNeighbor(position)) continue;
            BuilderBlockFilter candidate = new BuilderBlockFilter(position, EnumFacing.NORTH,
                    null, -1);
            candidate.preferSoft = preferSoft;
            candidate.cachedPlacement = builder.placer().findPlacement(candidate);
            if (candidate.cachedPlacement != null) return candidate;
        }
        return null;
    }
}
