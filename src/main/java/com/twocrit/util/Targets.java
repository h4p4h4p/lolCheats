package com.twocrit.util;

import com.twocrit.module.AntiBot;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityIronGolem;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The one entity filter shared by every combat module.
 *
 * <p>KillAura, AimAssist, BowAimbot, FastBow, AutoBlock and Backtrack used to each keep their
 * own Players/Passive/Hostile/Invisibles rows. Two modules could disagree about mobs, and a
 * change had to be made in every module. The filters live here now and the ClickGUI shows them
 * in its Targets section. Friends, AntiBot players and dead or spectator players are always
 * excluded; teammates can be included with the Teammates row. Team detection is shared with
 * {@link Teams} so scoreboard teams and tab-list team colours both count.</p>
 */
public final class Targets {

    private static final BooleanSetting PLAYERS = new BooleanSetting("Players", true);
    private static final BooleanSetting PASSIVE = new BooleanSetting("Passive", false);
    private static final BooleanSetting HOSTILE = new BooleanSetting("Hostile", false);
    private static final BooleanSetting INVISIBLES = new BooleanSetting("Invisibles", true);
    private static final BooleanSetting TEAMMATES = new BooleanSetting("Teammates", false);

    private static final List<Setting> SETTINGS = Collections.unmodifiableList(
            Arrays.<Setting>asList(PLAYERS, PASSIVE, HOSTILE, INVISIBLES, TEAMMATES));

    private Targets() {
    }

    /** Rows for the Targets section and the config file, in display order. */
    public static List<Setting> settings() {
        return SETTINGS;
    }

    /** Restores the shipped filter values before a config is applied. */
    public static void resetToDefaults() {
        PLAYERS.setValue(true);
        PASSIVE.setValue(false);
        HOSTILE.setValue(false);
        INVISIBLES.setValue(true);
        TEAMMATES.setValue(false);
    }

    /**
     * Whether a living entity passes the shared filter. Range, field of view and line of sight
     * stay with each module, because those limits differ per module.
     */
    public static boolean canTarget(EntityLivingBase living) {
        EntityPlayerSP self = Minecraft.getMinecraft().thePlayer;
        if (living == null || living == self || living.isDead || !living.isEntityAlive()) {
            return false;
        }
        if (living.isInvisible() && !INVISIBLES.getValue()) return false;
        if (AntiBot.isBot(living)) return false;

        if (living instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) living;
            if (player.isSpectator() || !PLAYERS.getValue()) return false;
            if (Friends.isFriend(player)) return false;
            if (!TEAMMATES.getValue() && Teams.isTeammate(player)) return false;
            return true;
        }

        boolean hostile = living instanceof IMob || living instanceof EntityIronGolem;
        return hostile ? HOSTILE.getValue() : PASSIVE.getValue();
    }
}
