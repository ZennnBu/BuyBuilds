package com.zennbu.buildmarket.command;

import com.zennbu.buildmarket.BuildMarketPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.List;

/**
 * Compatibility delegate. The main plugin owns command registration and logic.
 */
public final class BuildMarketCommand implements CommandExecutor, TabCompleter {
    private final BuildMarketPlugin plugin;

    public BuildMarketCommand(BuildMarketPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return plugin.onCommand(sender, command, label, args);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return plugin.onTabComplete(sender, command, alias, args);
    }
}
