package com.zennbu.buildmarket.economy;

import com.zennbu.buildmarket.BuildMarketPlugin;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

public final class VaultHook {
    private final BuildMarketPlugin plugin;
    private Economy economy;

    public VaultHook(BuildMarketPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean setup() {
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
            economy = null;
            return false;
        }
        RegisteredServiceProvider<Economy> registration = plugin.getServer()
                .getServicesManager().getRegistration(Economy.class);
        economy = registration == null ? null : registration.getProvider();
        return economy != null;
    }

    public boolean isAvailable() {
        return economy != null || setup();
    }

    public double getBalance(OfflinePlayer player) {
        return isAvailable() ? economy.getBalance(player) : 0.0D;
    }

    public boolean has(OfflinePlayer player, double amount) {
        return isAvailable() && amount >= 0.0D && economy.has(player, amount);
    }

    public boolean withdraw(OfflinePlayer player, double amount) {
        return isAvailable() && amount >= 0.0D && economy.withdrawPlayer(player, amount).transactionSuccess();
    }

    public boolean deposit(OfflinePlayer player, double amount) {
        return isAvailable() && amount >= 0.0D && economy.depositPlayer(player, amount).transactionSuccess();
    }

    public String format(double amount) {
        return isAvailable() ? economy.format(amount) : String.format("%.2f", amount);
    }
}
