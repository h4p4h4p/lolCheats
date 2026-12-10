package com.twocrit.module.builder;

import java.util.List;

/** The cells one preset still needs around a particular bed. */
public final class BedDefensePlan {

    public final BedDefensePreset preset;
    public final List<BuilderBlockFilter> positions;
    public final boolean complete;

    public BedDefensePlan(BedDefensePreset preset, List<BuilderBlockFilter> positions,
                          boolean complete) {
        this.preset = preset;
        this.positions = positions;
        this.complete = complete;
    }
}
