package com.twocrit.command;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraftforge.fml.client.FMLClientHandler;

/**
 * Leaves the current server and connects to it again.
 *
 * <p>The server entry is read before the world is torn down; {@code currentServerData} is not
 * reliable once the connection has been closed, so it has to be captured first. Commands are
 * typed in chat, which means this always runs with a world present; a singleplayer world has
 * no server entry to rejoin.</p>
 */
public class RejoinCommand extends ChatCommand {

    private final Minecraft mc = Minecraft.getMinecraft();

    public RejoinCommand() {
        super("rejoin");
    }

    @Override
    public String getUsage() {
        return "%rejoin";
    }

    @Override
    public void execute(String[] args) {
        ServerData server = mc.getCurrentServerData();
        if (server == null || mc.theWorld == null) {
            CommandManager.sendMessage("\u00a7cRejoin only works while connected to a multiplayer server.");
            return;
        }

        CommandManager.sendMessage("\u00a77Rejoining \u00a7f" + server.serverName + "\u00a77...");
        mc.theWorld.sendQuittingDisconnectingPacket();
        mc.loadWorld(null);
        FMLClientHandler.instance().connectToServer(new GuiMultiplayer(new GuiMainMenu()), server);
    }
}
