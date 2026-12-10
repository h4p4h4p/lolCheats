package com.twocrit.module.builder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * OpenAdjust's built-in bed layouts, kept in the same order and with the same cells.
 *
 * <p>Obsidian and Wool are the two compact eight-block shells. The other three are the
 * End Stone / glass / wood layouts used on Hypixel, including the roof rows that make the
 * defense usable from above.</p>
 */
public final class BedDefensePresets {

    public static final List<BedDefensePreset> PRESETS;

    static {
        BedDefensePreset obsidian = preset("obsidian", "Obsidian", new BedDefensePlacement[]{
                cell(0, 0, -1, BedDefenseBlockType.OBSIDIAN),
                cell(0, 0, 2, BedDefenseBlockType.OBSIDIAN),
                cell(-1, 0, 1, BedDefenseBlockType.OBSIDIAN),
                cell(-1, 0, 0, BedDefenseBlockType.OBSIDIAN),
                cell(1, 0, 1, BedDefenseBlockType.OBSIDIAN),
                cell(1, 0, 0, BedDefenseBlockType.OBSIDIAN),
                cell(0, 1, 1, BedDefenseBlockType.OBSIDIAN),
                cell(0, 1, 0, BedDefenseBlockType.OBSIDIAN)
        });

        BedDefensePreset endGlassWood = preset("end_glass_wood", "End Glass Wood",
                new BedDefensePlacement[]{
                        cell(0, 0, -3, BedDefenseBlockType.WOOD),
                        cell(0, 0, -2, BedDefenseBlockType.GLASS),
                        cell(0, 0, -1, BedDefenseBlockType.END_STONE),
                        cell(2, 0, 2, BedDefenseBlockType.WOOD),
                        cell(1, 0, 3, BedDefenseBlockType.WOOD),
                        cell(0, 0, 4, BedDefenseBlockType.WOOD),
                        cell(-1, 0, 3, BedDefenseBlockType.WOOD),
                        cell(-2, 0, 2, BedDefenseBlockType.WOOD),
                        cell(-1, 0, 2, BedDefenseBlockType.GLASS),
                        cell(0, 0, 3, BedDefenseBlockType.GLASS),
                        cell(1, 0, 2, BedDefenseBlockType.GLASS),
                        cell(1, 1, 2, BedDefenseBlockType.WOOD),
                        cell(0, 1, 3, BedDefenseBlockType.WOOD),
                        cell(-1, 1, 2, BedDefenseBlockType.WOOD),
                        cell(0, 0, 2, BedDefenseBlockType.END_STONE),
                        cell(0, 1, 2, BedDefenseBlockType.GLASS),
                        cell(0, 2, 2, BedDefenseBlockType.WOOD),
                        cell(-3, 0, 1, BedDefenseBlockType.WOOD),
                        cell(-3, 0, 0, BedDefenseBlockType.WOOD),
                        cell(-2, 0, 1, BedDefenseBlockType.GLASS),
                        cell(-2, 0, 0, BedDefenseBlockType.GLASS),
                        cell(-1, 0, 1, BedDefenseBlockType.END_STONE),
                        cell(-1, 0, 0, BedDefenseBlockType.END_STONE),
                        cell(-2, 1, 1, BedDefenseBlockType.WOOD),
                        cell(-2, 1, 0, BedDefenseBlockType.WOOD),
                        cell(-1, 1, 1, BedDefenseBlockType.GLASS),
                        cell(-1, 1, 0, BedDefenseBlockType.GLASS),
                        cell(-1, 2, 1, BedDefenseBlockType.WOOD),
                        cell(-1, 2, 0, BedDefenseBlockType.WOOD),
                        cell(3, 0, 1, BedDefenseBlockType.WOOD),
                        cell(3, 0, 0, BedDefenseBlockType.WOOD),
                        cell(2, 0, 1, BedDefenseBlockType.GLASS),
                        cell(2, 0, 0, BedDefenseBlockType.GLASS),
                        cell(1, 0, 1, BedDefenseBlockType.END_STONE),
                        cell(1, 0, 0, BedDefenseBlockType.END_STONE),
                        cell(2, 1, 1, BedDefenseBlockType.WOOD),
                        cell(2, 1, 0, BedDefenseBlockType.WOOD),
                        cell(1, 1, 1, BedDefenseBlockType.GLASS),
                        cell(1, 1, 0, BedDefenseBlockType.GLASS),
                        cell(1, 2, 1, BedDefenseBlockType.WOOD),
                        cell(1, 2, 0, BedDefenseBlockType.WOOD),
                        cell(0, 1, 1, BedDefenseBlockType.END_STONE),
                        cell(0, 1, 0, BedDefenseBlockType.END_STONE),
                        cell(0, 2, 1, BedDefenseBlockType.GLASS),
                        cell(0, 2, 0, BedDefenseBlockType.GLASS),
                        cell(0, 3, 1, BedDefenseBlockType.WOOD),
                        cell(0, 3, 0, BedDefenseBlockType.WOOD),
                        cell(-2, 0, -1, BedDefenseBlockType.WOOD),
                        cell(-1, 0, -2, BedDefenseBlockType.WOOD),
                        cell(-1, 0, -1, BedDefenseBlockType.GLASS),
                        cell(-1, 1, -1, BedDefenseBlockType.WOOD),
                        cell(2, 0, -1, BedDefenseBlockType.WOOD),
                        cell(1, 0, -2, BedDefenseBlockType.WOOD),
                        cell(1, 0, -1, BedDefenseBlockType.GLASS),
                        cell(1, 1, -1, BedDefenseBlockType.WOOD),
                        cell(0, 1, -1, BedDefenseBlockType.GLASS),
                        cell(0, 2, -1, BedDefenseBlockType.WOOD),
                        cell(0, 1, -2, BedDefenseBlockType.WOOD)
                });

        BedDefensePreset endWool = preset("end_wool", "End Wool",
                new BedDefensePlacement[]{
                        cell(0, 0, -2, BedDefenseBlockType.WOOL),
                        cell(0, 0, -1, BedDefenseBlockType.END_STONE),
                        cell(2, 0, 2, BedDefenseBlockType.WOOL),
                        cell(1, 0, 3, BedDefenseBlockType.WOOL),
                        cell(0, 0, 4, BedDefenseBlockType.WOOL),
                        cell(-1, 0, 3, BedDefenseBlockType.WOOL),
                        cell(-2, 0, 2, BedDefenseBlockType.WOOL),
                        cell(-1, 0, 2, BedDefenseBlockType.END_STONE),
                        cell(0, 0, 3, BedDefenseBlockType.END_STONE),
                        cell(1, 0, 2, BedDefenseBlockType.END_STONE),
                        cell(0, 0, 2, BedDefenseBlockType.END_STONE),
                        cell(-1, 1, 2, BedDefenseBlockType.WOOL),
                        cell(0, 1, 3, BedDefenseBlockType.WOOL),
                        cell(1, 1, 2, BedDefenseBlockType.WOOL),
                        cell(0, 1, 2, BedDefenseBlockType.END_STONE),
                        cell(-2, 0, 1, BedDefenseBlockType.WOOL),
                        cell(-2, 0, 0, BedDefenseBlockType.WOOL),
                        cell(-1, 0, 1, BedDefenseBlockType.END_STONE),
                        cell(-1, 0, 0, BedDefenseBlockType.END_STONE),
                        cell(-1, 1, 1, BedDefenseBlockType.WOOL),
                        cell(-1, 1, 0, BedDefenseBlockType.WOOL),
                        cell(2, 0, 1, BedDefenseBlockType.WOOL),
                        cell(2, 0, 0, BedDefenseBlockType.WOOL),
                        cell(1, 0, 1, BedDefenseBlockType.END_STONE),
                        cell(1, 0, 0, BedDefenseBlockType.END_STONE),
                        cell(1, 1, 1, BedDefenseBlockType.WOOL),
                        cell(1, 1, 0, BedDefenseBlockType.WOOL),
                        cell(0, 1, 1, BedDefenseBlockType.END_STONE),
                        cell(0, 1, 0, BedDefenseBlockType.END_STONE),
                        cell(0, 2, 2, BedDefenseBlockType.WOOL),
                        cell(0, 2, 1, BedDefenseBlockType.WOOL),
                        cell(0, 2, 0, BedDefenseBlockType.WOOL),
                        cell(-1, 0, -1, BedDefenseBlockType.WOOL),
                        cell(0, 1, -1, BedDefenseBlockType.WOOL),
                        cell(1, 0, -1, BedDefenseBlockType.WOOL)
                });

        BedDefensePreset woodWool = preset("wood_wool", "Wood Wool",
                new BedDefensePlacement[]{
                        cell(-1, 0, -1, BedDefenseBlockType.WOOD),
                        cell(0, 0, -1, BedDefenseBlockType.WOOD),
                        cell(1, 0, -1, BedDefenseBlockType.WOOD),
                        cell(0, 0, -2, BedDefenseBlockType.WOOD),
                        cell(1, 0, 2, BedDefenseBlockType.WOOD),
                        cell(0, 0, 3, BedDefenseBlockType.WOOD),
                        cell(-1, 0, 2, BedDefenseBlockType.WOOD),
                        cell(0, 0, 2, BedDefenseBlockType.WOOD),
                        cell(2, 0, 1, BedDefenseBlockType.WOOL),
                        cell(2, 0, 0, BedDefenseBlockType.WOOL),
                        cell(1, 0, 1, BedDefenseBlockType.WOOD),
                        cell(1, 0, 0, BedDefenseBlockType.WOOD),
                        cell(1, 1, 0, BedDefenseBlockType.WOOL),
                        cell(1, 1, 1, BedDefenseBlockType.WOOL),
                        cell(0, 1, 2, BedDefenseBlockType.WOOD),
                        cell(-2, 0, 1, BedDefenseBlockType.WOOL),
                        cell(-2, 0, 0, BedDefenseBlockType.WOOL),
                        cell(-1, 0, 1, BedDefenseBlockType.WOOD),
                        cell(-1, 0, 0, BedDefenseBlockType.WOOD),
                        cell(-1, 1, 1, BedDefenseBlockType.WOOL),
                        cell(-1, 1, 0, BedDefenseBlockType.WOOL),
                        cell(0, 1, 1, BedDefenseBlockType.WOOD),
                        cell(0, 1, 0, BedDefenseBlockType.WOOD),
                        cell(0, 1, -1, BedDefenseBlockType.WOOD),
                        cell(0, 2, 1, BedDefenseBlockType.WOOL),
                        cell(0, 2, 0, BedDefenseBlockType.WOOL)
                });

        BedDefensePreset wool = preset("wool", "Wool", new BedDefensePlacement[]{
                cell(0, 0, -1, BedDefenseBlockType.WOOL),
                cell(0, 0, 2, BedDefenseBlockType.WOOL),
                cell(-1, 0, 1, BedDefenseBlockType.WOOL),
                cell(-1, 0, 0, BedDefenseBlockType.WOOL),
                cell(1, 0, 1, BedDefenseBlockType.WOOL),
                cell(1, 0, 0, BedDefenseBlockType.WOOL),
                cell(0, 1, 1, BedDefenseBlockType.WOOL),
                cell(0, 1, 0, BedDefenseBlockType.WOOL)
        });

        PRESETS = java.util.Collections.unmodifiableList(Arrays.asList(
                obsidian, endGlassWood, endWool, woodWool, wool));
    }

    private BedDefensePresets() {
    }

    private static BedDefensePlacement cell(int x, int y, int z, BedDefenseBlockType type) {
        return new BedDefensePlacement(x, y, z, type, blockId(type));
    }

    /** Only OTHER uses the id; the named materials match by block set instead. */
    private static int blockId(BedDefenseBlockType type) {
        switch (type) {
            case END_STONE:
                return 121;
            case GLASS:
                return 95;
            case WOOD:
                return 5;
            default:
                return 35;
        }
    }

    private static BedDefensePreset preset(String id, String name,
                                            BedDefensePlacement[] cells) {
        return new BedDefensePreset(id, name,
                java.util.Collections.unmodifiableList(new ArrayList<BedDefensePlacement>(
                        Arrays.asList(cells))));
    }

    public static String[] names() {
        String[] names = new String[PRESETS.size()];
        for (int i = 0; i < PRESETS.size(); i++) names[i] = PRESETS.get(i).name;
        return names;
    }

    public static BedDefensePreset byName(String name) {
        for (BedDefensePreset preset : PRESETS) {
            if (preset.name.equals(name)) return preset;
        }
        return PRESETS.get(0);
    }
}
