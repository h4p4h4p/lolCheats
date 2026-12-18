package com.twocrit.command;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.client.Minecraft;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.List;

public class CommandManager {

    public static final String PREFIX = "%";
    public static boolean rainbow = false;
    /** How far each generated rainbow channel is mixed toward white. */
    private static final int RAINBOW_WHITEN_PERCENT = 20;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<ChatCommand> commands = new ArrayList<>();
    private Channel boundChannel;

    public CommandManager() {
        commands.add(new ColorCommand());
        commands.add(new ClickGuiCommand());
        commands.add(new ToggleCommand());
        commands.add(new DisableCommand());
        commands.add(new BindCommand());
        commands.add(new BindListCommand());
        commands.add(new FriendCommand());
        commands.add(new ConfigCommand());
        commands.add(new HClipCommand());
        commands.add(new VClipCommand());
        commands.add(new RejoinCommand());
        commands.add(new HelpCommand(this));
        MinecraftForge.EVENT_BUS.register(this);
    }

    public List<ChatCommand> getCommands() {
        return commands;
    }

    public static void sendMessage(String text) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.thePlayer == null || mc.theWorld == null || mc.ingameGUI == null) return;
            mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(text));
        });
    }

    public static void setAccent(int rgb) {
        com.twocrit.gui.Theme.ACCENT = 0xFF000000 | (rgb & 0xFFFFFF);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (rainbow) {
            int hue = (int) ((System.currentTimeMillis() / 5) % 360);
            setAccent(whiten(hsvToRgb(hue, 1.0f, 1.0f), RAINBOW_WHITEN_PERCENT));
        }
        arm();
    }

    private void arm() {
        if (mc.getNetHandler() == null) return;
        NetworkManager manager = mc.getNetHandler().getNetworkManager();
        if (manager == null) return;
        Channel channel = manager.channel();
        if (channel == null || !channel.isActive()) return;

        if (boundChannel == channel) return;

        if (boundChannel != null && boundChannel.isActive()) {
            try {
                boundChannel.pipeline().remove("lolcheats_chat");
            } catch (Exception ignored) {
            }
        }
        boundChannel = channel;
        if (channel.pipeline().get("lolcheats_chat") != null) return;
        try {
            channel.pipeline().addBefore("packet_handler", "lolcheats_chat", new MessageInterceptHandler());
        } catch (Exception ignored) {
        }
    }

    private void handleChat(String message) {
        if (!message.startsWith(PREFIX)) return;
        String body = message.substring(PREFIX.length()).trim();
        if (body.isEmpty()) return;

        String[] parts = body.split("\\s+");
        String name = parts[0].toLowerCase();
        String[] args = new String[parts.length - 1];
        System.arraycopy(parts, 1, args, 0, parts.length - 1);

        for (ChatCommand command : commands) {
            for (String alias : command.getAliases()) {
                if (alias.equalsIgnoreCase(name) || command.getName().equalsIgnoreCase(name)) {
                    command.execute(args);
                    return;
                }
            }
        }
        sendMessage("\u00a7cUnknown command '\u00a7f" + name + "\u00a7c'. Type \u00a7f%help");
    }

    /**
     * Mixes each channel the given percentage toward white in linear light. A plain sRGB
     * blend barely lifts the weak channels of a saturated hue, so the rainbow still looked
     * neon; converting first makes the same 20% mix visibly pastel.
     */
    private static int whiten(int rgb, int percent) {
        double amount = percent / 100.0D;
        int r = whitenChannel((rgb >> 16) & 0xFF, amount);
        int g = whitenChannel((rgb >> 8) & 0xFF, amount);
        int b = whitenChannel(rgb & 0xFF, amount);
        return (r << 16) | (g << 8) | b;
    }

    private static int whitenChannel(int channel, double amount) {
        double linear = Math.pow(channel / 255.0D, 2.2D);
        double mixed = linear + (1.0D - linear) * amount;
        return (int) Math.round(Math.pow(mixed, 1.0D / 2.2D) * 255.0D);
    }

    private static int hsvToRgb(float h, float s, float v) {
        float c = v * s;
        float x = c * (1.0f - Math.abs((h / 60.0f) % 2 - 1.0f));
        float m = v - c;
        float r, g, b;
        int hi = (int) (h / 60) % 6;
        switch (hi) {
            case 0: r = c; g = x; b = 0; break;
            case 1: r = x; g = c; b = 0; break;
            case 2: r = 0; g = c; b = x; break;
            case 3: r = 0; g = x; b = c; break;
            case 4: r = x; g = 0; b = c; break;
            default: r = c; g = 0; b = x; break;
        }
        return ((int) ((r + m) * 255) << 16) | ((int) ((g + m) * 255) << 8) | (int) ((b + m) * 255);
    }

    private class MessageInterceptHandler extends ChannelDuplexHandler {

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (msg instanceof C01PacketChatMessage) {
                String text = ((C01PacketChatMessage) msg).getMessage();
                if (text != null && text.startsWith(PREFIX)) {
                    promise.setSuccess();
                    mc.addScheduledTask(() -> handleChat(text));
                    return;
                }
            }
            ctx.write(msg, promise);
        }
    }
}