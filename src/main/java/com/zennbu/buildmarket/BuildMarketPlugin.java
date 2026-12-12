package com.zennbu.buildmarket;

import com.zennbu.buildmarket.command.BuildMarketCommand;
import com.zennbu.buildmarket.economy.VaultHook;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

public final class BuildMarketPlugin extends JavaPlugin {
    private File schematicsFolder;
    private File buildingsFile;
    private YamlConfiguration buildingsConfig;
    private VaultHook vaultHook;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        schematicsFolder = new File(getDataFolder(), "schematics");
        if (!schematicsFolder.exists() && !schematicsFolder.mkdirs()) {
            getLogger().severe("Could not create the schematics folder.");
        }

        buildingsFile = new File(getDataFolder(), "buildings.yml");
        if (!buildingsFile.exists()) {
            saveResource("buildings.yml", false);
        }
        reloadBuildMarketFiles();

        vaultHook = new VaultHook(this);
        vaultHook.setup();

        PluginCommand command = Objects.requireNonNull(getCommand("buildmarket"),
                "buildmarket command is missing from plugin.yml");
        BuildMarketCommand executor = new BuildMarketCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);

        getLogger().info("BuildMarket enabled. Schematic directory: " + schematicsFolder.getAbsolutePath());
        if (!vaultHook.isAvailable()) {
            getLogger().warning("Vault economy is not available yet. Marketplace purchases will remain disabled.");
        }
    }

    public void reloadBuildMarketFiles() {
        reloadConfig();
        if (buildingsFile == null) {
            buildingsFile = new File(getDataFolder(), "buildings.yml");
        }
        buildingsConfig = YamlConfiguration.loadConfiguration(buildingsFile);
    }

    public void saveBuildingsConfig() throws IOException {
        if (buildingsConfig != null && buildingsFile != null) {
            buildingsConfig.save(buildingsFile);
        }
    }

    public File getSchematicsFolder() {
        return schematicsFolder;
    }

    public YamlConfiguration getBuildingsConfig() {
        return buildingsConfig;
    }

    public VaultHook getVaultHook() {
        return vaultHook;
    }
}
