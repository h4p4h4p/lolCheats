package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Says a toxic message in public chat when a player dies shortly after being hit.
 *
 * <p>The server never says which hit was the killing blow to the game, so a kill is
 * credited when a player dies within {@link #KILL_WINDOW_TICKS} of our own attack. That
 * catches aura, clicker and manual hits alike, while a death from an unrelated fight later
 * on is ignored.</p>
 *
 * <p>On servers such as Hypixel a killed player is respawned or teleported before the
 * client ever sees their health reach zero, so the death animation path never fires.
 * Their kill message is still broadcast in chat with the victim and the killer in it, so
 * that line is used as the second signal. It is matched only inside the hit window, one
 * message is sent per kill, and private chat lines are skipped so our own message echo
 * cannot trigger another one.</p>
 */
public class KillMessage extends Module {

    /** How long after our hit a death still counts as our kill, in ticks. */
    private static final int KILL_WINDOW_TICKS = 100;

    private static final String[] MESSAGES = {
            "{target}, did you really try to bring a ghost client to an HvH? Turn your reach past 3.2 before you queue again.",
            "Wow, {target}, did you pull that client off a YouTube MediaFire link with the password in the description?",
            "lolCheats on top — free & open source at github.com/h4p4h4p/lolCheats",
            "stop dying to lolCheats, {target}, make a better cfg already.",
            "Erm, what the sigma? — github.com/h4p4h4p/lolCheats.",
            "Nice paid client {target}, go clone h4p4h4p/lolCheats and take notes.",
            "lolcheats by AL3XMABAH0 > whatever pasted jar {target} is running.",
            "You just got folded by a free client, get lolCheats now for free.",
            "Losing on 2020 Watchdog with a paid client? Config issue, {target}",
            "{target}, log off, delete your .minecraft folder, and stop donating free wins to me.",
            "Don't buy Augustus and try to beat me {target}, lolCheats is free.",
            "Paste Paste Paste Paste Paste, good job {target} at pasting. Now get lolCheats already.",
            "{target}, your client is so bad even legit players could beat you."
    };

    /** Special toggle messages; only these are used while Special is on. */
    private static final String[] SPECIAL_MESSAGES = {
            "Heh, it's my Aura!",
            "Heh, it's my Scaffold!",
            "Blingo blizzard!",
            "{random_module}!!",
            "Ten feet 20 the lolCheats man, is waiting for a good config, straightening Aura without a plan, like the every hour.",
            "Uuuu, I think you just died!",
            "You're dead, mew~"
    };

    /** Secret built-in messages; they apply even when Special is off. */
    private static final String SECRET_BILLIONAIRE = "The_Bi11iona1re";
    private static final String SECRET_BRAYHAX = "BrayHax";
    private static final String SECRET_BILLIONAIRE_MESSAGE =
            "Wow The_Bi11iona1re, you are so bad I made this custom message for you. Log out, delete Minecraft and go back to Roblox. GG, no re";
    private static final String SECRET_BRAYHAX_MESSAGE =
            "You died to a free client, BrayHax. I made this custom message for you. Please go back to Steal a Brainrot, ok?";

    private final BooleanSetting specialSetting = new BooleanSetting("Special", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Random random = new Random();
    /** Victim name to the tick we last hit them. */
    private final Map<String, Integer> hitTicks = new HashMap<>();
    /** Player name to whether they were dead on the previous tick. */
    private final Map<String, Boolean> deadPlayers = new HashMap<>();
    private World world;
    private int lastMessageIndex = -1;
    private int lastSpecialIndex = -1;
    /** Echo of the last line we sent, so it cannot be matched as someone else's kill. */
    private String lastSentMessage;

    public KillMessage() {
        super("KillMessage", Category.COMBAT);
        settings.add(specialSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled() || mc.thePlayer == null) return;
        if (event.entityPlayer != mc.thePlayer) return;
        Entity target = event.target;
        if (!(target instanceof EntityPlayer) || target == mc.thePlayer) return;
        String name = target.getName();
        if (name == null || name.isEmpty()) return;
        hitTicks.put(name, mc.thePlayer.ticksExisted);
    }

    /**
     * Hypixel-style kill message: the line names the victim and either us or "You",
     * with the cosmetic verb varying by game. Anything that looks like player chat is
     * skipped, which also covers the echo of the message this module just sent.
     */
    @SubscribeEvent
    public void onChat(ClientChatReceivedEvent event) {
        if (!isEnabled() || mc.thePlayer == null || event.message == null) return;
        String text = event.message.getUnformattedText();
        if (text == null || text.isEmpty()) return;
        // Our own message comes back through the same event with a chat prefix.
        if (lastSentMessage != null && text.contains(lastSentMessage)) return;
        String line = text.toLowerCase(Locale.ROOT);

        // Player and party chat have a "Name: message" prefix; system kill messages do not.
        if (line.contains(": ")) return;
        if (line.contains("killed you") || line.contains("slain you")
                || line.contains("shot you") || line.contains("defeated you")
                || line.contains("you were") || line.contains("you died")
                || line.contains("you fell") || line.contains("you burned")
                || line.contains("you drowned") || line.contains("you suffocated")
                || line.contains("you starved") || line.contains("you withered")) {
            return;
        }

        int now = mc.thePlayer.ticksExisted;
        String self = mc.thePlayer.getName();
        Iterator<Map.Entry<String, Integer>> iterator = hitTicks.entrySet().iterator();
        String victim = null;
        while (iterator.hasNext()) {
            Map.Entry<String, Integer> entry = iterator.next();
            if (now - entry.getValue() > KILL_WINDOW_TICKS) {
                iterator.remove();
                continue;
            }
            if (!containsName(line, entry.getKey())) continue;
            if (!containsName(line, self) && !containsName(line, "you")) continue;
            victim = entry.getKey();
            iterator.remove();
            break;
        }
        if (victim != null) sendKillMessage(victim);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (mc.theWorld != world) {
            world = mc.theWorld;
            hitTicks.clear();
            deadPlayers.clear();
        }
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) return;

        int now = mc.thePlayer.ticksExisted;
        Set<String> present = new HashSet<>();
        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (player == mc.thePlayer || player.getName() == null) continue;
            present.add(player.getName());

            boolean dead = player.getHealth() <= 0.0F || player.deathTime > 0;
            Boolean wasDead = deadPlayers.put(player.getName(), dead);
            // Only the tick that crosses from alive to dead is a kill; the death animation
            // keeps the entity around for a while longer.
            if (!dead || Boolean.TRUE.equals(wasDead)) continue;

            Integer hitTick = hitTicks.get(player.getName());
            if (hitTick != null && now - hitTick <= KILL_WINDOW_TICKS) {
                hitTicks.remove(player.getName());
                sendKillMessage(player.getName());
            }
        }
        deadPlayers.keySet().retainAll(present);
        hitTicks.entrySet().removeIf(entry -> now - entry.getValue() > KILL_WINDOW_TICKS);
    }

    /** Sends the secret message for its victim, or a random message from the active pool. */
    private void sendKillMessage(String name) {
        String secret = secretMessage(name);
        if (secret != null) {
            queueMessage(secret);
            return;
        }
        boolean special = specialSetting.getValue();
        String[] pool = special ? SPECIAL_MESSAGES : MESSAGES;
        int last = special ? lastSpecialIndex : lastMessageIndex;
        int index = random.nextInt(pool.length);
        if (pool.length > 1 && index == last) {
            index = (index + 1 + random.nextInt(pool.length - 1)) % pool.length;
        }
        if (special) {
            lastSpecialIndex = index;
        } else {
            lastMessageIndex = index;
        }
        String message = pool[index].replace("{target}", name)
                .replace("{random_module}", randomModuleName());
        queueMessage(message);
    }

    /** Secret messages are keyed to the exact victim name and ignore the Special toggle. */
    private static String secretMessage(String name) {
        if (SECRET_BILLIONAIRE.equalsIgnoreCase(name)) return SECRET_BILLIONAIRE_MESSAGE;
        if (SECRET_BRAYHAX.equalsIgnoreCase(name)) return SECRET_BRAYHAX_MESSAGE;
        return null;
    }

    /** Picks an enabled module name for {random_module}, avoiding KillMessage itself. */
    private String randomModuleName() {
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) {
            return "lolCheats";
        }
        List<String> enabled = new ArrayList<>();
        List<String> all = new ArrayList<>();
        for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
            if (module == this || module.getName() == null) continue;
            all.add(module.getName());
            if (module.isEnabled()) enabled.add(module.getName());
        }
        List<String> pool = enabled.isEmpty() ? all : enabled;
        return pool.isEmpty() ? "lolCheats" : pool.get(random.nextInt(pool.size()));
    }

    private void queueMessage(String message) {
        lastSentMessage = message;
        // The chat event can arrive on the network thread; send on the client thread.
        mc.addScheduledTask(() -> {
            if (mc.thePlayer != null) mc.thePlayer.sendChatMessage(message);
        });
    }

    /**
     * Whole-name match, so a short username cannot match inside a rank, a guild tag or
     * another player's longer name. Underscore counts as part of a Minecraft name.
     */
    private static boolean containsName(String line, String name) {
        if (name == null || name.isEmpty()) return false;
        String lower = line.toLowerCase(Locale.ROOT);
        String target = name.toLowerCase(Locale.ROOT);
        int from = 0;
        while (true) {
            int at = lower.indexOf(target, from);
            if (at < 0) return false;
            int end = at + target.length();
            boolean left = at == 0 || !isNameChar(lower.charAt(at - 1));
            boolean right = end >= lower.length() || !isNameChar(lower.charAt(end));
            if (left && right) return true;
            from = at + 1;
        }
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    @Override
    public void onEnable() {
        hitTicks.clear();
        deadPlayers.clear();
        lastMessageIndex = -1;
        lastSpecialIndex = -1;
        lastSentMessage = null;
    }

    @Override
    public void onDisable() {
        hitTicks.clear();
        deadPlayers.clear();
        lastSentMessage = null;
    }
}
