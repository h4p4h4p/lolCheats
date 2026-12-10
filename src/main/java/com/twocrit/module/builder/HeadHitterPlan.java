package com.twocrit.module.builder;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;

import java.util.List;

/** One predicted landing, the roof cell above it and the boxes the player will occupy. */
public final class HeadHitterPlan {

    public final BlockPos landing;
    public final BlockPos roof;
    public final List<AxisAlignedBB> movement;
    public final AxisAlignedBB landingBox;

    public HeadHitterPlan(BlockPos landing, BlockPos roof, List<AxisAlignedBB> movement,
                          AxisAlignedBB landingBox) {
        this.landing = landing;
        this.roof = roof;
        this.movement = movement;
        this.landingBox = landingBox;
    }
}
