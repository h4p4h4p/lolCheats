package com.twocrit.module.builder;

import com.twocrit.module.Builder;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * OpenAdjust's Bed Defense: build one selected preset around the player's own bed.
 *
 * <p>The preset is in bed space, so the same cells rotate with the bed. The feature only
 * queues a cell when it is replaceable and the player has a matching block in the hotbar;
 * an obstructed cell is skipped, and a missing material stops the whole run rather than
 * leaving a half-built wall that the next tick would try to fill again.</p>
 *
 * <p>The bed is selected by {@link OwnBedFinder}, not by distance alone, so walking past an
 * enemy base cannot redirect the preset onto the enemy bed. The activation point is kept as
 * a fallback anchor and is discarded by the finder once the player has moved away from it.</p>
 */
public final class BedDefenseFeature extends BuilderFeature {

    private BedAnchor bed;
    private Vec3 fallbackOrigin;
    private boolean done;
    private String state = "Bed Defense";
    private int nextSearchTick;

    public BedDefenseFeature(Builder builder) {
        super(builder);
    }

    @Override
    public void activate() {
        bed = null;
        fallbackOrigin = mc.thePlayer == null ? null : mc.thePlayer.getPositionVector();
        done = false;
        state = "Bed Defense";
        nextSearchTick = 0;
        clearTarget();
    }

    @Override
    public void update() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;
        if (builder.placer().target() != null) return;
        if (done) return;

        int tick = player.ticksExisted;
        if (tick < nextSearchTick) return;
        nextSearchTick = tick + 20;

        if (bed == null) {
            bed = OwnBedFinder.find(player, fallbackOrigin, builder.bedRange());
            if (bed == null) {
                state = "No own bed";
                return;
            }
        }

        BedDefensePlan plan = selectPlan(bed);
        if (plan == null) {
            state = "Missing blocks";
            return;
        }
        if (plan.complete) {
            done = true;
            state = "Done";
            return;
        }
        if (plan.positions.isEmpty()) {
            state = "Obstructed";
            return;
        }

        setTarget(new BuildTarget(plan.positions,
                new ArrayList<BuilderBlockFilter>(plan.positions),
                builder.waitToPlace(), true, builder.rotations(), builder.renderVisuals()));
        state = "Defending";
    }

    @Override
    public void reset() {
        bed = null;
        fallbackOrigin = null;
        done = false;
        state = "Bed Defense";
        nextSearchTick = 0;
        super.reset();
    }

    @Override
    public void applyMovement(MovementInput input) {
        if (!builder.optimizeMovement()) return;
        BuildTarget target = builder.placer().target();
        if (target == null || target.pending.isEmpty()) return;
        if (builder.placer().placement() != null) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;

        BlockPos next = target.pending.get(0).position;
        Vec3 center = BuilderUtil.center(next);
        Vec3 origin = player.getPositionVector();
        double horizontal = Math.hypot(center.xCoord - origin.xCoord,
                center.zCoord - origin.zCoord);
        if (horizontal < 0.4D || horizontal > 4.5D) return;
        if (player.getEntityBoundingBox().intersectsWith(BuilderUtil.box(next))) return;
        steer(input, center);
        if (center.yCoord - player.posY > 0.75D && player.onGround && canJumpInPlace()) {
            input.jump = true;
        }
    }

    @Override
    public String status() {
        return state;
    }

    private BedDefensePlan selectPlan(BedAnchor anchor) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        BedDefensePreset preset = BedDefensePresets.byName(builder.preset());

        int[] remaining = new int[9];
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.inventory.mainInventory[slot];
            remaining[slot] = stack == null ? 0 : BuilderUtil.creative() ? 256 : stack.stackSize;
        }

        List<BuilderBlockFilter> positions = new ArrayList<BuilderBlockFilter>();
        Set<BlockPos> seen = new HashSet<BlockPos>();
        boolean complete = true;
        for (BedDefensePlacement placement : preset.placements) {
            BlockPos pos = anchor.toWorld(placement);
            if (!seen.add(pos)) continue;
            IBlockState state = mc.theWorld.getBlockState(pos);
            if (matches(placement, state)) continue;
            complete = false;
            if (!state.getBlock().isReplaceable(mc.theWorld, pos)) continue;

            int slot = materialSlot(placement, remaining);
            if (slot < 0) return null;
            remaining[slot]--;
            positions.add(new BuilderBlockFilter(pos, null, placement.type, placement.blockId));
        }
        return new BedDefensePlan(preset, positions, complete);
    }

    private boolean matches(BedDefensePlacement placement, IBlockState state) {
        Block block = state.getBlock();
        if (placement.type != BedDefenseBlockType.OTHER) {
            return placement.type.blocks.contains(block);
        }
        return Block.getIdFromBlock(block) == placement.blockId;
    }

    private int materialSlot(BedDefensePlacement placement, int[] remaining) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return -1;
        int selected = player.inventory.currentItem;
        if (remaining[selected] > 0 && stackMatches(player.inventory.mainInventory[selected],
                placement)) {
            return selected;
        }
        for (int slot = 0; slot < 9; slot++) {
            if (remaining[slot] > 0 && stackMatches(player.inventory.mainInventory[slot],
                    placement)) {
                return slot;
            }
        }
        return -1;
    }

    private boolean stackMatches(ItemStack stack, BedDefensePlacement placement) {
        if (stack == null || !(stack.getItem() instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) stack.getItem()).getBlock();
        if (placement.type != BedDefenseBlockType.OTHER) {
            return placement.type.blocks.contains(block);
        }
        return Block.getIdFromBlock(block) == placement.blockId;
    }
}
