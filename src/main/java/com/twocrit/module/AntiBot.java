package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AntiBot: identifies NPCs and fake players so target, ESP and backtrack modules can skip them.
 *
 * <p>The Custom check set and the Watchdog preset follow Rise 5.99's AntiBot. Its checks write a
 * shared bot flag in a fixed order, so a later check can clear an earlier one; that order is
 * kept here. The differences are deliberate: the flags are rebuilt from scratch every client
 * tick instead of latching across ticks, because a player who is briefly missing from the tab
 * list while a server populates it must not stay a bot forever, and enabling the module starts
 * with nobody flagged instead of flagging everyone.</p>
 *
 * <p>The three checks the module already had (tab list, UUID, name) are kept and default on,
 * so existing configs behave as before. They are evaluated separately from Rise's pipeline:
 * its clear-type checks (No Move, Distance) must not wipe a definitive tab-list or UUID flag.</p>
 */
public class AntiBot extends Module {

    public static final String MODE_CUSTOM = "Custom";
    public static final String MODE_WATCHDOG = "Watchdog";

    /** Every character a vanilla account name may contain. */
    private static final String VALID_NAME_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_";
    /** Rise's Distance check compares this squared distance, i.e. about 14 blocks. */
    private static final double DISTANCE_CHECK_SQ = 200.0D;

    private static AntiBot instance;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_CUSTOM, MODE_WATCHDOG}, 0);
    private final BooleanSetting tabListSetting = new BooleanSetting("Tab List", true);
    private final BooleanSetting uuidSetting = new BooleanSetting("UUID Check", true);
    private final BooleanSetting nameSetting = new BooleanSetting("Name Check", true);
    // Rise's nine Custom checks.
    private final BooleanSetting noMoveSetting = new BooleanSetting("No Move Check", false);
    private final BooleanSetting duplicateNameSetting =
            new BooleanSetting("Duplicate Name Check", false);
    private final BooleanSetting ticksExistedSetting =
            new BooleanSetting("Ticks Existed Check", false);
    private final BooleanSetting ticksVisibleSetting =
            new BooleanSetting("Ticks Visible Check", false);
    private final BooleanSetting invalidNameSetting =
            new BooleanSetting("Invalid Name Check", false);
    private final BooleanSetting duplicateIdSetting =
            new BooleanSetting("Duplicate ID Check", false);
    private final BooleanSetting negativeIdSetting =
            new BooleanSetting("Negative ID Check", false);
    private final BooleanSetting distanceSetting = new BooleanSetting("Distance Check", false);
    private final BooleanSetting pingSetting = new BooleanSetting("Ping Check", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Entity ids flagged by the last tick; replaced whole so the render thread reads one set. */
    private volatile Set<Integer> botIds = Collections.emptySet();
    /** Rise's {@code ticksVisible} counter, per entity id, rebuilt every tick. */
    private final Map<Integer, Integer> visibleTicks = new HashMap<>();

    public AntiBot() {
        super("AntiBot", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(tabListSetting);
        settings.add(uuidSetting);
        settings.add(nameSetting);
        settings.add(noMoveSetting);
        settings.add(duplicateNameSetting);
        settings.add(ticksExistedSetting);
        settings.add(ticksVisibleSetting);
        settings.add(invalidNameSetting);
        settings.add(duplicateIdSetting);
        settings.add(negativeIdSetting);
        settings.add(distanceSetting);
        settings.add(pingSetting);
        instance = this;
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == modeSetting) return true;
        return MODE_CUSTOM.equals(modeSetting.getValue());
    }

    private boolean watchdog() {
        return MODE_WATCHDOG.equals(modeSetting.getValue());
    }

    /** True only while AntiBot is enabled and the entity is in the last tick's flagged set. */
    public static boolean isBot(Entity entity) {
        AntiBot module = instance;
        if (module == null || !module.isEnabled() || entity == null) return false;
        Set<Integer> flagged = module.botIds;
        return flagged.contains(entity.getEntityId());
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled() || mc.theWorld == null || mc.thePlayer == null) {
            botIds = Collections.emptySet();
            visibleTicks.clear();
            return;
        }

        boolean watchdog = watchdog();
        Set<Integer> flagged = new HashSet<>();
        Set<String> names = new HashSet<>();
        Set<Integer> ids = new HashSet<>();
        Map<Integer, Integer> nextVisible = new HashMap<>();

        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (player == mc.thePlayer) continue;
            // The definitive checks and the heuristics are kept apart: Rise's clear-type
            // checks run inside the heuristic pipeline and must not erase a tab-list flag.
            boolean bot = watchdog ? watchdogBot(player)
                    : definiteBot(player) | customHeuristics(player, names, ids, nextVisible);
            if (bot) flagged.add(player.getEntityId());
        }

        visibleTicks.clear();
        visibleTicks.putAll(nextVisible);
        botIds = flagged;
    }

    // ---- Carried-over checks -------------------------------------------------

    /** Checks that identify an NPC by itself, without any per-tick heuristics. */
    private boolean definiteBot(EntityPlayer player) {
        UUID uuid = player.getUniqueID();
        if (uuidSetting.getValue()) {
            if (uuid == null) return true;
            if (uuid.version() == 2) return true;
            if (player.getGameProfile() == null || player.getGameProfile().getId() == null) {
                return true;
            }
        }

        if (nameSetting.getValue() && isBotName(player.getName())) return true;

        if (tabListSetting.getValue() && mc.getNetHandler() != null) {
            if (uuid != null && mc.getNetHandler().getPlayerInfo(uuid) == null) return true;
        }

        return false;
    }

    // ---- Rise's Custom pipeline ---------------------------------------------

    /**
     * Rise's checks in its order: each one may set or clear the shared flag, so No Move can
     * clear what Ticks Visible set and Distance can clear both.
     */
    private boolean customHeuristics(EntityPlayer player, Set<String> names, Set<Integer> ids,
                                     Map<Integer, Integer> nextVisible) {
        int entityId = player.getEntityId();
        boolean bot = false;

        if (ticksVisibleSetting.getValue()) {
            int visible = nextVisible.getOrDefault(entityId, 0);
            if (player.ticksExisted <= 160 || visible <= 160) {
                bot = true;
                if (player.isInvisibleToPlayer(mc.thePlayer) || player.isInvisible()) visible = 0;
                else visible++;
            } else {
                bot = false;
            }
            nextVisible.put(entityId, visible);
        }

        if (noMoveSetting.getValue()) {
            if (player.ticksExisted <= 10) {
                bot = true;
            } else if (player.lastTickPosX != player.posX || player.lastTickPosZ != player.posZ) {
                bot = false;
            }
        }

        if (duplicateNameSetting.getValue()) {
            String name = player.getName();
            if (names.contains(name)) bot = true;
            names.add(name);
        }

        if (invalidNameSetting.getValue() && isInvalidName(player.getName())) bot = true;

        if (ticksExistedSetting.getValue() && player.ticksExisted <= 0) bot = true;

        if (duplicateIdSetting.getValue()) {
            if (ids.contains(entityId)) bot = true;
            ids.add(entityId);
        }

        if (negativeIdSetting.getValue() && entityId < 0) bot = true;

        if (distanceSetting.getValue()) {
            if (mc.thePlayer.getDistanceSq(player.posX, mc.thePlayer.posY, player.posZ)
                    > DISTANCE_CHECK_SQ) {
                bot = false;
            }
            if (player.ticksExisted < 5) bot = true;
        }

        if (pingSetting.getValue() && mc.getNetHandler() != null) {
            NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(player.getUniqueID());
            if (info != null && info.getResponseTime() < 0) bot = true;
        }

        return bot;
    }

    /** Its Watchdog preset: invisible bots that rise into place or hover above the player. */
    private boolean watchdogBot(EntityPlayer player) {
        if (!player.isInvisible() || !player.onGround) return false;

        double rise = player.posY - player.lastTickPosY;
        if (rise > 1.5D) return true;

        double above = player.posY - mc.thePlayer.posY;
        return above > 4.0D && above < 10.0D && rise < 0.5D;
    }

    private boolean isBotName(String name) {
        if (name == null) return true;

        String clean = EnumChatFormatting.getTextWithoutFormattingCodes(name);
        if (clean == null) return true;
        clean = clean.trim().toLowerCase(Locale.ROOT);

        return clean.isEmpty()
                || clean.equals("npc")
                || clean.startsWith("npc ")
                || clean.startsWith("npc_")
                || clean.startsWith("npc-")
                || clean.contains("[npc]")
                || clean.startsWith("citizens")
                || clean.equals("bot")
                || clean.startsWith("bot ")
                || clean.startsWith("bot_")
                || clean.endsWith(" bot");
    }

    private static boolean isInvalidName(String name) {
        if (name == null) return true;
        for (int i = 0; i < name.length(); i++) {
            if (VALID_NAME_CHARS.indexOf(name.charAt(i)) < 0) return true;
        }
        return false;
    }

    @Override
    public String getTag() {
        if (watchdog()) return MODE_WATCHDOG;
        int checks = 0;
        if (tabListSetting.getValue()) checks++;
        if (uuidSetting.getValue()) checks++;
        if (nameSetting.getValue()) checks++;
        if (noMoveSetting.getValue()) checks++;
        if (duplicateNameSetting.getValue()) checks++;
        if (ticksExistedSetting.getValue()) checks++;
        if (ticksVisibleSetting.getValue()) checks++;
        if (invalidNameSetting.getValue()) checks++;
        if (duplicateIdSetting.getValue()) checks++;
        if (negativeIdSetting.getValue()) checks++;
        if (distanceSetting.getValue()) checks++;
        if (pingSetting.getValue()) checks++;
        return checks + (checks == 1 ? " check" : " checks");
    }

    @Override
    public void onEnable() {
        botIds = Collections.emptySet();
        visibleTicks.clear();
    }

    @Override
    public void onDisable() {
        botIds = Collections.emptySet();
        visibleTicks.clear();
    }
}
