package com.twocrit.module.builder;

import java.util.List;

/** A named bed-defense layout. */
public final class BedDefensePreset {

    public final String id;
    public final String name;
    public final List<BedDefensePlacement> placements;

    public BedDefensePreset(String id, String name, List<BedDefensePlacement> placements) {
        this.id = id;
        this.name = name;
        this.placements = placements;
    }
}
