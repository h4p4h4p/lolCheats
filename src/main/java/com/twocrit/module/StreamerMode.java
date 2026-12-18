package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Replaces player names in incoming chat. FDP reaches every string the game draws through a
 * font hook; this client rewrites the chat component as it arrives, which covers the same
 * visible chat lines and keeps the colours, hover and click data of each piece.
 *
 * <p>The fake name accepts &amp; colour codes. A name is only replaced as a whole word, so a
 * short name cannot match inside a longer one or inside a rank tag.</p>
 *
 * <p>This module was NameProtect before. Configs keep their saved settings under the new
 * StreamerMode name.</p>
 */
public class StreamerMode extends Module {

    private final BooleanSetting allPlayersSetting = new BooleanSetting("All Players", false);
    private final StringSetting fakeNameSetting = new StringSetting("Fake Name", "&cMe");
    private final StringSetting otherNameSetting =
            new StringSetting("Other Name", "Protected User");

    private final Minecraft mc = Minecraft.getMinecraft();

    public StreamerMode() {
        super("StreamerMode", Category.VISUALS);
        settings.add(allPlayersSetting);
        settings.add(fakeNameSetting);
        settings.add(otherNameSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == otherNameSetting) return allPlayersSetting.getValue();
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onChat(ClientChatReceivedEvent event) {
        if (!isEnabled() || event.message == null) return;
        // 2 is the action bar; names there belong to the server's own display.
        if (event.type == 2) return;
        EntityPlayer player = mc.thePlayer;
        if (player == null) return;

        List<String[]> names = new ArrayList<>();
        String self = player.getName();
        String fake = colored(fakeNameSetting.getValue());
        if (self != null && !self.isEmpty()) names.add(new String[]{self, fake});
        if (allPlayersSetting.getValue() && mc.theWorld != null) {
            String other = otherNameSetting.getValue();
            if (other == null || other.trim().isEmpty()) other = "Protected User";
            for (EntityPlayer online : mc.theWorld.playerEntities) {
                if (online == player || online.getName() == null) continue;
                names.add(new String[]{online.getName(), other});
            }
        }
        if (names.isEmpty()) return;

        IChatComponent replaced = rebuild(event.message, names);
        if (replaced != null) event.message = replaced;
    }

    /** Copies the component tree, replacing names in each piece and keeping its style. */
    private IChatComponent rebuild(IChatComponent source, List<String[]> names) {
        String own = source.getUnformattedTextForChat();
        String text = replaceWholeWords(own, names);
        boolean changed = !text.equals(own);

        ChatComponentText copy = new ChatComponentText(text);
        copy.setChatStyle(source.getChatStyle());
        for (IChatComponent child : source.getSiblings()) {
            IChatComponent replaced = rebuild(child, names);
            if (replaced != null) {
                copy.appendSibling(replaced);
                changed = true;
            } else {
                copy.appendSibling(child);
            }
        }
        return changed ? copy : null;
    }

    private static String replaceWholeWords(String text, List<String[]> names) {
        String result = text;
        for (String[] pair : names) {
            result = replaceWholeWord(result, pair[0], pair[1]);
        }
        return result;
    }

    private static String replaceWholeWord(String text, String target, String replacement) {
        if (text == null || target == null || target.isEmpty() || replacement == null) return text;
        String needle = target.toLowerCase();
        StringBuilder out = null;
        int copied = 0;
        int from = 0;
        while (true) {
            int at = text.toLowerCase().indexOf(needle, from);
            if (at < 0) break;
            int end = at + needle.length();
            boolean left = at == 0 || !isNameChar(text.charAt(at - 1));
            boolean right = end >= text.length() || !isNameChar(text.charAt(end));
            if (left && right) {
                if (out == null) out = new StringBuilder(text.length() + 16);
                out.append(text, copied, at).append(replacement);
                copied = end;
                from = end;
            } else {
                from = at + 1;
            }
        }
        if (out == null) return text;
        return out.append(text, copied, text.length()).toString();
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /** Turns &amp; colour codes into section signs and resets the colour after the name. */
    private static String colored(String value) {
        if (value == null || value.trim().isEmpty()) return "\u00a7cProtected User\u00a7r";
        char[] chars = value.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && "0123456789abcdefklmnorABCDEFKLMNOR"
                    .indexOf(chars[i + 1]) >= 0) {
                chars[i] = '\u00a7';
            }
        }
        return new String(chars) + "\u00a7r";
    }
}
