package com.twocrit.module.builder;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Team;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * Finds the bed that belongs to the player, never the nearest bed at random.
 *
 * <p>Bed Defense used to build around whatever bed happened to be closest. On a BedWars map
 * that is usually an enemy bed once the player leaves their base. The selection here is
 * deliberately ordered from strongest to weakest evidence:</p>
 *
 * <ol>
 * <li>The vanilla bed-spawn location, which is the player's own respawn bed.</li>
 * <li>A bed surrounded by the player's scoreboard team colour.</li>
 * <li>A bed with a teammate nearby and no enemy nearby.</li>
 * <li>The bed near the point where Bed Defense was enabled, while the player has not moved
 *     far from it and no enemy is close to the bed.</li>
 * </ol>
 *
 * <p>If none of those identify a bed, the feature reports that no own bed was found rather
 * than falling back to an enemy bed. That makes the failure safe: a missed defense is better
 * than spending the team's blocks on the other team's bed.</p>
 */
public final class OwnBedFinder {

    private static final Minecraft mc = Minecraft.getMinecraft();

    /** A vanilla bed-spawn location is normally on one half of the bed, not its centre. */
    private static final double RESPAWN_BED_RADIUS = 3.0D;
    /** How far a team-coloured platform may be from the bed it protects. */
    private static final int TEAM_SCAN_RADIUS = 6;
    private static final int TEAM_SCAN_Y = 3;
    /** A single stray team block is not enough evidence; a base has a platform of them. */
    private static final int MIN_TEAM_BLOCKS = 3;
    private static final double PLAYER_EVIDENCE_RADIUS = 12.0D;
    private static final double FALLBACK_BED_RADIUS = 12.0D;
    private static final double FALLBACK_PLAYER_DRIFT = 24.0D;

    private OwnBedFinder() {
    }

    /**
     * @param fallbackOrigin where the feature was enabled, or null when unavailable
     * @param range          the configured search distance around the player
     */
    public static BedAnchor find(EntityPlayerSP player, Vec3 fallbackOrigin, int range) {
        if (mc.theWorld == null || player == null) return null;

        BlockPos bedSpawn = player.getBedLocation();
        Vec3 playerPosition = player.getPositionVector();
        Vec3 frameOrigin = frameOrigin(player, bedSpawn, fallbackOrigin);
        List<BedAnchor> beds = BedAnchor.findBedsNear(playerPosition, frameOrigin, range);
        return find(player, fallbackOrigin, beds);
    }

    /**
     * Selects the player's bed from beds that the caller has already collected, so a caller
     * that scanned them can identify one bed without repeating the scan.
     */
    public static BedAnchor find(EntityPlayerSP player, Vec3 fallbackOrigin,
                                 List<BedAnchor> beds) {
        if (mc.theWorld == null || player == null || beds == null || beds.isEmpty()) return null;

        BlockPos bedSpawn = player.getBedLocation();
        Vec3 playerPosition = player.getPositionVector();

        // 1. The bed the vanilla respawn point points at is the player's own bed.
        if (bedSpawn != null) {
            Vec3 spawn = centre(bedSpawn);
            BedAnchor own = nearest(beds, spawn, RESPAWN_BED_RADIUS);
            if (own != null) return own;
        }

        // 2. Scoreboard teams are the strongest portable team signal on a BedWars server.
        EnumDyeColor teamColor = teamColor(player);
        if (teamColor != null) {
            BedAnchor own = teamColoredBed(beds, teamColor, playerPosition);
            if (own != null) return own;
        }

        // 3. Teammates standing at a bed with no enemy nearby identify their base even when
        // the server gives the bed no colour metadata.
        BedAnchor teammateBed = teammateBed(beds, player, playerPosition);
        if (teammateBed != null) return teammateBed;

        // 4. Last resort: the bed around the place this feature was switched on. Refuse it
        // once the player has travelled to another base, and never while an enemy is at the
        // bed. If no bed is safely identifiable, returning null is intentional.
        if (fallbackOrigin != null
                && playerPosition.distanceTo(fallbackOrigin) <= FALLBACK_PLAYER_DRIFT) {
            return nearestWithoutEnemies(beds, fallbackOrigin, FALLBACK_BED_RADIUS, player);
        }
        return null;
    }

    private static Vec3 frameOrigin(EntityPlayerSP player, BlockPos bedSpawn, Vec3 fallback) {
        if (bedSpawn != null) return centre(bedSpawn);
        if (fallback != null) return fallback;
        return player.getPositionVector();
    }

    private static Vec3 centre(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    private static BedAnchor nearest(List<BedAnchor> beds, Vec3 point, double maxDistance) {
        BedAnchor best = null;
        double bestDistance = maxDistance * maxDistance;
        for (BedAnchor bed : beds) {
            double distance = bed.center().squareDistanceTo(point);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = bed;
            }
        }
        return best;
    }

    private static BedAnchor nearestWithoutEnemies(List<BedAnchor> beds, Vec3 point,
                                                   double maxDistance, EntityPlayerSP player) {
        BedAnchor best = null;
        double bestDistance = maxDistance * maxDistance;
        for (BedAnchor bed : beds) {
            if (enemyNear(bed, player)) continue;
            double distance = bed.center().squareDistanceTo(point);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = bed;
            }
        }
        return best;
    }

    private static BedAnchor teamColoredBed(List<BedAnchor> beds, EnumDyeColor color,
                                            Vec3 playerPosition) {
        BedAnchor best = null;
        int bestCount = MIN_TEAM_BLOCKS - 1;
        double bestDistance = Double.MAX_VALUE;
        for (BedAnchor bed : beds) {
            int count = teamBlocks(bed, color);
            if (count < MIN_TEAM_BLOCKS) continue;
            double distance = bed.center().squareDistanceTo(playerPosition);
            if (count > bestCount || count == bestCount && distance < bestDistance) {
                bestCount = count;
                bestDistance = distance;
                best = bed;
            }
        }
        return best;
    }

    private static BedAnchor teammateBed(List<BedAnchor> beds, EntityPlayerSP player,
                                         Vec3 playerPosition) {
        BedAnchor best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BedAnchor bed : beds) {
            if (enemyNear(bed, player)) continue;
            if (!teammateNear(bed, player)) continue;
            double distance = bed.center().squareDistanceTo(playerPosition);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = bed;
            }
        }
        return best;
    }

    private static boolean enemyNear(BedAnchor bed, EntityPlayerSP player) {
        Vec3 center = bed.center();
        for (EntityPlayer other : mc.theWorld.playerEntities) {
            if (other == null || other == player || !other.isEntityAlive()) continue;
            if (player.isOnSameTeam(other)) continue;
            if (other.getDistanceSq(center.xCoord, center.yCoord, center.zCoord)
                    <= PLAYER_EVIDENCE_RADIUS * PLAYER_EVIDENCE_RADIUS) {
                return true;
            }
        }
        return false;
    }

    private static boolean teammateNear(BedAnchor bed, EntityPlayerSP player) {
        Vec3 center = bed.center();
        for (EntityPlayer other : mc.theWorld.playerEntities) {
            if (other == null || other == player || !other.isEntityAlive()) continue;
            if (!player.isOnSameTeam(other)) continue;
            if (other.getDistanceSq(center.xCoord, center.yCoord, center.zCoord)
                    <= PLAYER_EVIDENCE_RADIUS * PLAYER_EVIDENCE_RADIUS) {
                return true;
            }
        }
        return false;
    }

    private static int teamBlocks(BedAnchor bed, EnumDyeColor color) {
        Vec3 center = bed.center();
        int minX = MathHelper.floor_double(center.xCoord) - TEAM_SCAN_RADIUS;
        int maxX = MathHelper.floor_double(center.xCoord) + TEAM_SCAN_RADIUS;
        int minY = MathHelper.floor_double(center.yCoord) - TEAM_SCAN_Y;
        int maxY = MathHelper.floor_double(center.yCoord) + TEAM_SCAN_Y;
        int minZ = MathHelper.floor_double(center.zCoord) - TEAM_SCAN_RADIUS;
        int maxZ = MathHelper.floor_double(center.zCoord) + TEAM_SCAN_RADIUS;
        int count = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!mc.theWorld.isBlockLoaded(pos)) continue;
                    IBlockState state = mc.theWorld.getBlockState(pos);
                    Block block = state.getBlock();
                    if (!isTeamBlock(block)) continue;
                    int meta = block.getMetaFromState(state) & 15;
                    if (colorMatches(color, EnumDyeColor.byDyeDamage(meta))) count++;
                }
            }
        }
        return count;
    }

    private static boolean isTeamBlock(Block block) {
        return block == Blocks.wool
                || block == Blocks.stained_glass
                || block == Blocks.stained_glass_pane
                || block == Blocks.stained_hardened_clay
                || block == Blocks.carpet;
    }

    /**
     * Servers do not always agree on the dye for a chat colour: a green team can use lime
     * wool, an aqua team cyan glass, and a gray team either gray shade. Accept those pairs
     * without mixing distinct team colours such as blue and aqua.
     */
    private static boolean colorMatches(EnumDyeColor team, EnumDyeColor block) {
        if (team == null || block == null) return false;
        if (team == block) return true;
        switch (team) {
            case GRAY:
            case SILVER:
                return block == EnumDyeColor.GRAY || block == EnumDyeColor.SILVER;
            case GREEN:
            case LIME:
                return block == EnumDyeColor.GREEN || block == EnumDyeColor.LIME;
            case LIGHT_BLUE:
            case CYAN:
                return block == EnumDyeColor.LIGHT_BLUE || block == EnumDyeColor.CYAN;
            case PINK:
            case MAGENTA:
                return block == EnumDyeColor.PINK || block == EnumDyeColor.MAGENTA;
            default:
                return false;
        }
    }

    /** Reads the player's scoreboard team colour, falling back to a colour in its name. */
    private static EnumDyeColor teamColor(EntityPlayerSP player) {
        ScorePlayerTeam team = mc.theWorld.getScoreboard().getPlayersTeam(player.getName());
        if (team == null) {
            Team raw = player.getTeam();
            if (raw instanceof ScorePlayerTeam) team = (ScorePlayerTeam) raw;
        }
        if (team == null) return null;
        EnumDyeColor color = fromFormatting(team.getChatFormat());
        return color != null ? color : fromName(team.getRegisteredName());
    }

    private static EnumDyeColor fromFormatting(EnumChatFormatting formatting) {
        if (formatting == null) return null;
        switch (formatting) {
            case BLACK:
                return EnumDyeColor.BLACK;
            case DARK_BLUE:
            case BLUE:
                return EnumDyeColor.BLUE;
            case DARK_GREEN:
                return EnumDyeColor.GREEN;
            case GREEN:
                return EnumDyeColor.LIME;
            case DARK_AQUA:
            case AQUA:
                return EnumDyeColor.LIGHT_BLUE;
            case DARK_RED:
            case RED:
                return EnumDyeColor.RED;
            case DARK_PURPLE:
                return EnumDyeColor.PURPLE;
            case LIGHT_PURPLE:
                return EnumDyeColor.PINK;
            case GOLD:
                return EnumDyeColor.ORANGE;
            case GRAY:
                return EnumDyeColor.SILVER;
            case DARK_GRAY:
                return EnumDyeColor.GRAY;
            case YELLOW:
                return EnumDyeColor.YELLOW;
            case WHITE:
                return EnumDyeColor.WHITE;
            default:
                return null;
        }
    }

    /** Team names often survive when the chat format is reset. */
    private static EnumDyeColor fromName(String name) {
        if (name == null) return null;
        String clean = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (clean.contains("lightblue") || clean.contains("aqua")) return EnumDyeColor.LIGHT_BLUE;
        if (clean.contains("lightgray") || clean.contains("silver")) return EnumDyeColor.SILVER;
        if (clean.contains("darkgray") || clean.contains("grey")) return EnumDyeColor.GRAY;
        if (clean.contains("darkgreen")) return EnumDyeColor.GREEN;
        if (clean.contains("green") || clean.contains("lime")) return EnumDyeColor.LIME;
        if (clean.contains("darkblue") || clean.contains("blue")) return EnumDyeColor.BLUE;
        if (clean.contains("darkred") || clean.contains("red")) return EnumDyeColor.RED;
        if (clean.contains("orange") || clean.contains("gold")) return EnumDyeColor.ORANGE;
        if (clean.contains("purple") || clean.contains("violet")) return EnumDyeColor.PURPLE;
        if (clean.contains("pink") || clean.contains("magenta")) return EnumDyeColor.PINK;
        if (clean.contains("yellow")) return EnumDyeColor.YELLOW;
        if (clean.contains("black")) return EnumDyeColor.BLACK;
        if (clean.contains("white")) return EnumDyeColor.WHITE;
        if (clean.contains("gray") || clean.contains("grey")) return EnumDyeColor.SILVER;
        return null;
    }
}