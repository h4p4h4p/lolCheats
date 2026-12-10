package com.twocrit.module.builder;

/**
 * A preset cell in bed space: x is lateral, y is height above the bed, z is along the bed
 * from the foot to the head. Keeping the preset in this frame lets one layout rotate with the
 * bed instead of being rewritten for every facing.
 */
public final class BedDefensePlacement {

    public final int x;
    public final int y;
    public final int z;
    public final BedDefenseBlockType type;
    public final int blockId;

    public BedDefensePlacement(int x, int y, int z, BedDefenseBlockType type, int blockId) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.type = type;
        this.blockId = blockId;
    }
}
