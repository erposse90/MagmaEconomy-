package io.github.erposse90.magmaeconomy;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;

import org.bukkit.Bukkit;

/**
 * One-shot update check against SpigotMC at startup. Only logs a notice;
 * never downloads anything. Can be disabled in config.yml
 * (update-check.enabled: false), which also removes the outgoing request.
 */
public class UpdateChecker {

    private final MagmaEconomyPlugin plugin;

    public UpdateChecker(MagmaEconomyPlugin plugin) {
        this.plugin = plugin;
    }

    public void checkAsync() {
        if (!plugin.getConfig().getBoolean("update-check.enabled", true)) {
            return;
        }
        final String url = plugin.getConfig().getString("update-check.url", "");
        if (url == null || url.isEmpty()) {
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(url).openConnection();
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(5000);
                    connection.setRequestProperty("User-Agent", "MagmaEconomy/" + plugin.getDescription().getVersion());
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                        String latest = reader.readLine();
                        String current = plugin.getDescription().getVersion();
                        if (latest != null && !latest.trim().isEmpty()
                                && !latest.trim().equalsIgnoreCase(current)) {
                            plugin.getLogger().info("A newer MagmaEconomy version is available: "
                                    + latest.trim() + " (you run " + current + ").");
                        }
                    }
                } catch (Exception e) {
                    // A failed update check must never break startup.
                    plugin.getLogger().log(Level.FINE, "Update check failed", e);
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }
        });
    }
}
