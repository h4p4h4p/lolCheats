package com.twocrit.module.builder;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** The material groups a Bed Defense preset asks for. */
public enum BedDefenseBlockType {

    WOOL("Wool", Blocks.wool),
    GLASS("Glass", Blocks.glass, Blocks.stained_glass),
    WOOD("Wood", Blocks.planks, Blocks.log, Blocks.log2),
    END_STONE("End Stone", Blocks.end_stone),
    CLAY("Clay", Blocks.hardened_clay, Blocks.stained_hardened_clay),
    OBSIDIAN("Obsidian", Blocks.obsidian),
    OTHER("Block");

    public final String displayName;
    public final Set<Block> blocks;

    BedDefenseBlockType(String displayName, Block... blocks) {
        this.displayName = displayName;
        this.blocks = Collections.unmodifiableSet(new HashSet<Block>(Arrays.asList(blocks)));
    }

    public static BedDefenseBlockType fromName(String name) {
        if (name != null) {
            for (BedDefenseBlockType type : values()) {
                if (type.name().equalsIgnoreCase(name)) return type;
            }
        }
        return OTHER;
    }
}
