package com.twocrit.command;

import com.twocrit.util.ClipUtil;

/** Clips the given number of blocks to the player's right. Negative values clip left. */
public class HClipCommand extends ChatCommand {

    public HClipCommand() {
        super("hclip");
    }

    @Override
    public String getUsage() {
        return "%hclip <blocks>";
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            CommandManager.sendMessage("\u00a7cUsage: " + getUsage());
            return;
        }

        double blocks;
        try {
            blocks = Double.parseDouble(args[0]);
        } catch (NumberFormatException e) {
            CommandManager.sendMessage("\u00a7cUsage: " + getUsage());
            return;
        }

        String error = ClipUtil.horizontal(blocks);
        if (error != null) {
            CommandManager.sendMessage("\u00a7c" + error);
            return;
        }
        CommandManager.sendMessage("\u00a7aClipped \u00a7f" + ClipUtil.format(Math.abs(blocks))
                + "\u00a7a blocks to the " + (blocks < 0.0D ? "left" : "right"));
    }
}
