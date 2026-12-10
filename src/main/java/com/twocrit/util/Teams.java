package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.util.EnumChatFormatting;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Team checks for the shared target filter.
 *
 * <p>Any one clear signal is enough. Scoreboard teams cover servers that send real teams.
 * Some minigame servers do not send teams and instead put a short team tag before the
 * name or colour tab-list names by team; those are checked as fallbacks. White and gray
 * colours are ignored because they are the normal name colour on servers without teams.</p>
 */
public final class Teams {

    private static final String TEAM_INITIALS = "abcglmoprswy";
    private static final Set<String> TEAM_NAMES = new HashSet<>(Arrays.asList(
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple",
            "gold", "gray", "grey", "dark_gray", "dark_grey", "silver", "blue", "green",
            "aqua", "cyan", "red", "pink", "purple", "magenta", "yellow", "white",
            "orange", "lime", "light_blue", "light_purple"));

    private Teams() {
    }

    /** True when the other player is on the local player's team. */
    public static boolean isTeammate(EntityPlayer other) {
        EntityPlayerSP self = Minecraft.getMinecraft().thePlayer;
        if (self == null || other == null || other == self) return false;

        return sameScoreboardTeam(self, other)
                || sameTeamTag(self, other)
                || sameNameColor(self, other);
    }

    private static boolean sameScoreboardTeam(EntityPlayer self, EntityPlayer other) {
        Team mine = teamOf(self);
        return mine != null && mine.isSameTeam(teamOf(other));
    }

    private static Team teamOf(EntityPlayer player) {
        Scoreboard scoreboard = player.getWorldScoreboard();
        String name = player.getName();
        return scoreboard == null || name == null ? null : scoreboard.getPlayersTeam(name);
    }

    private static boolean sameNameColor(EntityPlayer self, EntityPlayer other) {
        char mine = nameColor(self);
        return mine != 0 && mine == nameColor(other);
    }

    /** Compares a short team tag before the name, such as Hypixel BedWars' team letter. */
    private static boolean sameTeamTag(EntityPlayer self, EntityPlayer other) {
        String mine = teamTag(self);
        return mine != null && mine.equals(teamTag(other));
    }

    private static String teamTag(EntityPlayer player) {
        String text = tabName(player);
        if (text == null) return null;

        String plain = EnumChatFormatting.getTextWithoutFormattingCodes(text).trim();
        int space = plain.indexOf(' ');
        if (space <= 0) return null;

        String tag = plain.substring(0, space).trim();
        while (!tag.isEmpty() && "[({<".indexOf(tag.charAt(0)) >= 0) tag = tag.substring(1);
        while (!tag.isEmpty()
                && "])}>".indexOf(tag.charAt(tag.length() - 1)) >= 0) {
            tag = tag.substring(0, tag.length() - 1);
        }
        tag = tag.toLowerCase(Locale.ROOT);

        boolean teamTag = tag.length() == 1
                ? TEAM_INITIALS.indexOf(tag.charAt(0)) >= 0
                : TEAM_NAMES.contains(tag);
        return teamTag ? tag : null;
    }

    /** The last colour code before the player's name in its tab-list entry. */
    private static char nameColor(EntityPlayer player) {
        String text = tabName(player);
        String name = player.getName();
        if (text == null || name == null) return 0;

        int end = text.lastIndexOf(name);
        if (end < 0) return 0;

        char color = 0;
        for (int i = 0; i + 1 < end; i++) {
            if (text.charAt(i) != '\u00a7') continue;
            char code = Character.toLowerCase(text.charAt(i + 1));
            if (code == 'r') {
                color = 'f';
            } else if ("0123456789abcdef".indexOf(code) >= 0) {
                color = code;
            }
            i++;
        }
        return isTeamColor(color) ? color : 0;
    }

    private static String tabName(EntityPlayer player) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getNetHandler() != null) {
            NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(player.getUniqueID());
            if (info != null && info.getDisplayName() != null) {
                return info.getDisplayName().getFormattedText();
            }
        }
        return player.getDisplayName() == null ? null : player.getDisplayName().getFormattedText();
    }

    private static boolean isTeamColor(char color) {
        return color != 0 && color != 'f' && color != '7';
    }
}
