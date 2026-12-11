package io.github.erposse90.magmaeconomy;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Balance storage in data.yml.
 *
 * Balances are keyed by UUID. The original version keyed them by player
 * name, which breaks when a player renames their account; legacy
 * name-keyed entries are migrated to the UUID key the first time the
 * player is seen.
 */
public class DataStore {

    private final MagmaEconomyPlugin plugin;
    private final File file;
    private FileConfiguration data;

    public DataStore(MagmaEconomyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        load();
    }

    private void load() {
        if (!file.exists()) {
            try {
                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                file.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not create data.yml", e);
            }
        }
        data = YamlConfiguration.loadConfiguration(file);
        if (!data.isConfigurationSection("Data")) {
            data.createSection("Data");
            save();
        }
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save data.yml", e);
        }
    }

    private String key(UUID uuid) {
        return "Data." + uuid.toString();
    }

    /** True if the player has an account (UUID key or legacy name key). */
    public boolean hasAccount(OfflinePlayer player) {
        if (player == null) {
            return false;
        }
        return data.contains(key(player.getUniqueId()))
                || data.contains("Data." + player.getName());
    }

    /** Balance of the player, migrating a legacy name entry if present. */
    public double getBalance(OfflinePlayer player) {
        if (player == null) {
            return 0.0D;
        }
        String uuidKey = key(player.getUniqueId());
        if (data.contains(uuidKey)) {
            return data.getDouble(uuidKey);
        }
        String legacyKey = "Data." + player.getName();
        if (data.contains(legacyKey)) {
            double balance = data.getDouble(legacyKey);
            data.set(uuidKey, balance);
            data.set(legacyKey, null);
            save();
            plugin.getLogger().info("Migrated balance of " + player.getName() + " to UUID key.");
            return balance;
        }
        return 0.0D;
    }

    public void setBalance(OfflinePlayer player, double money) {
        if (player == null) {
            return;
        }
        data.set(key(player.getUniqueId()), money);
        save();
    }
}
