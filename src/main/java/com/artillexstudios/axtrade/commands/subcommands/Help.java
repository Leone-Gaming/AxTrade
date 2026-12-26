package com.artillexstudios.axtrade.commands.subcommands;

import com.artillexstudios.axtrade.utils.StringUtils;
import org.bukkit.command.CommandSender;

import static com.artillexstudios.axtrade.AxTrade.LANG;

public enum Help {
    INSTANCE;

    public void execute(CommandSender sender) {
        if (sender.hasPermission("axtrade.admin")) {
            for (String m : LANG.getStringList("admin-help")) {
                sender.sendMessage(StringUtils.format(m));
            }
        } else {
            for (String m : LANG.getStringList("player-help")) {
                sender.sendMessage(StringUtils.format(m));
            }
        }
    }
}
