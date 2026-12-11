package io.github.erposse90.magmaeconomy;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Customisable plugin messages, loaded from messages_&lt;language&gt;.yml
 * in the plugin folder (copied there on first run so admins can edit them).
 * Missing keys fall back to the bundled English file, then to the key name.
 */
public class Messages {

    private final MagmaEconomyPlugin plugin;
    private FileConfiguration messages;
    private FileConfiguration fallback;

    public Messages(MagmaEconomyPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        String language = plugin.getConfig().getString("language", "en");
        if (!"en".equals(language) && !"it".equals(language)) {
            plugin.getLogger().warning("Unknown language '" + language + "' in config.yml, using 'en'.");
            language = "en";
        }
        messages = loadFile("messages_" + language + ".yml");
        fallback = loadBundled("messages_en.yml");
    }

    private FileConfiguration loadFile(String name) {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            try {
                plugin.saveResource(name, false);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().log(Level.WARNING, "Bundled resource missing: " + name, e);
            }
        }
        return YamlConfiguration.loadConfiguration(file);
    }

    private FileConfiguration loadBundled(String name) {
        InputStream stream = plugin.getResource(name);
        if (stream == null) {
            return new YamlConfiguration();
        }
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not read bundled " + name, e);
            return new YamlConfiguration();
        }
    }

    /**
     * Message for the given key, with %placeholder% pairs replaced.
     * Usage: get("paid", "money", "100", "target", "Steve")
     */
    public String get(String key, String... placeholders) {
        String text = messages.getString(key);
        if (text == null) {
            text = fallback.getString(key);
        }
        if (text == null) {
            plugin.getLogger().warning("Missing message key: " + key);
            return key;
        }
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            text = text.replace("%" + placeholders[i] + "%", placeholders[i + 1]);
        }
        return text;
    }
}
