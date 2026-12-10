package com.twocrit.module.builder;

import net.minecraft.util.BlockPos;

import java.util.List;

/** A path from the roof cell to an existing collidable block. */
public final class HeadHitterSupport {

    public final List<BlockPos> positions;
    public final double clearance;

    public HeadHitterSupport(List<BlockPos> positions, double clearance) {
        this.positions = positions;
        this.clearance = clearance;
    }

    public BlockPos lastPosition() {
        return positions.get(positions.size() - 1);
    }
}
