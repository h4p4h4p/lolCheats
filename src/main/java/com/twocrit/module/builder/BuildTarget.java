package com.twocrit.module.builder;

import java.util.ArrayList;
import java.util.List;

/**
 * One feature's run of placements.
 *
 * <p>Bed Defense is ordered: the preset is built in the order it was written, so the bed is
 * covered before the outer shell. Block In and Head Hitter replace their single target every
 * time the world changes, so they use the same container without relying on the order.</p>
 */
public final class BuildTarget {

    /** Every position the feature plans to fill; kept for rendering after a cell completes. */
    public final List<BuilderBlockFilter> positions;
    /** The positions that still need a block, in placement order. */
    public final ArrayList<BuilderBlockFilter> pending;
    public final int waitToPlace;
    public final boolean ordered;
    public final boolean rotate;
    public final boolean render;

    public BuildTarget(List<BuilderBlockFilter> positions, List<BuilderBlockFilter> pending,
                       int waitToPlace, boolean ordered, boolean rotate, boolean render) {
        this.positions = positions;
        this.pending = pending instanceof ArrayList
                ? (ArrayList<BuilderBlockFilter>) pending
                : new ArrayList<BuilderBlockFilter>(pending);
        this.waitToPlace = waitToPlace;
        this.ordered = ordered;
        this.rotate = rotate;
        this.render = render;
    }
}
