package com.zennbu.buildmarket.command;

import com.zennbu.buildmarket.BuildMarketPlugin;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class BuildMarketCommand implements CommandExecutor, TabCompleter {
    private final BuildMarketPlugin plugin;

    public BuildMarketCommand(BuildMarketPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(color("&6&lBuildMarket &8- &7Building marketplace"));
            sender.sendMessage(color("&e/buildmarket &7- Open the building marketplace (coming in the next build)"));
            if (sender.hasPermission("buildmarket.admin")) {
                sender.sendMessage(color("&e/buildmarket reload &7- Reload configuration"));
                sender.sendMessage(color("&e/buildmarket status &7- Show plugin status"));
                sender.sendMessage(color("&e/buildmarket wand &7- Get the placement selection wand (next module)"));
            }
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("buildmarket.admin")) {
                sender.sendMessage(message("no-permission"));
                return true;
            }
            plugin.reloadBuildMarketFiles();
            boolean economy = plugin.getVaultHook().setup();
            sender.sendMessage(color("&6&lBuildMarket &8» &aConfiguration reloaded. Economy: "
                    + (economy ? "&aHooked" : "&cUnavailable")));
            return true;
        }

        if (args[0].equalsIgnoreCase("status")) {
            if (!sender.hasPermission("buildmarket.admin")) {
                sender.sendMessage(message("no-permission"));
                return true;
            }
            int entries = plugin.getBuildingsConfig().getConfigurationSection("buildings") == null
                    ? 0 : plugin.getBuildingsConfig().getConfigurationSection("buildings").getKeys(false).size();
            sender.sendMessage(color("&6&lBuildMarket Status"));
            sender.sendMessage(color("&7Schematic folder: &f" + plugin.getSchematicsFolder().getName()));
            sender.sendMessage(color("&7Configured listings: &f" + entries));
            sender.sendMessage(color("&7Vault economy: " + (plugin.getVaultHook().isAvailable() ? "&aConnected" : "&cNot connected")));
            return true;
        }

        if (args[0].equalsIgnoreCase("wand")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(message("player-only"));
                return true;
            }
            if (!player.hasPermission("buildmarket.admin")) {
                player.sendMessage(message("no-permission"));
                return true;
            }
            player.sendMessage(color("&6&lBuildMarket &8» &eSelection wand is part of the placement module and will be enabled in a later build."));
            return true;
        }

        sender.sendMessage(color("&cUnknown subcommand. Use /buildmarket for help."));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("buildmarket.admin")) {
            List<String> options = List.of("reload", "status", "wand");
            List<String> matches = new ArrayList<>();
            for (String option : options) {
                if (option.startsWith(args[0].toLowerCase())) matches.add(option);
            }
            return matches;
        }
        return List.of();
    }

    private String message(String key) {
        String prefix = plugin.getConfig().getString("messages.prefix", "&6&lBuildMarket &8» &r");
        String value = plugin.getConfig().getString("messages." + key, "&c" + key);
        return color(prefix + value);
    }

    private String color(String input) {
        return ChatColor.translateAlternateColorCodes('&', input);
    }
}
