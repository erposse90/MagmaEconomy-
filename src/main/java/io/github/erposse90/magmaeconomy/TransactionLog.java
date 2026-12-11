package io.github.erposse90.magmaeconomy;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.logging.Level;

import org.bukkit.Bukkit;

/**
 * Simple append-only transaction register (transactions.log), so admins
 * can audit who moved money and when. Writes happen off the main thread.
 */
public class TransactionLog {

    private final MagmaEconomyPlugin plugin;
    private final File file;
    private final SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    public TransactionLog(MagmaEconomyPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "transactions.log");
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("transaction-log.enabled", true);
    }

    /** Records one balance change. Amount is signed (credit positive). */
    public void log(String type, String player, double amount, double newBalance, String detail) {
        if (!isEnabled()) {
            return;
        }
        final String line = format.format(new Date()) + " | " + type
                + " | player=" + player
                + " | amount=" + amount
                + " | balance=" + newBalance
                + (detail == null || detail.isEmpty() ? "" : " | " + detail);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, new Runnable() {
            @Override
            public void run() {
                synchronized (TransactionLog.this) {
                    try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
                        writer.write(line);
                        writer.newLine();
                    } catch (IOException e) {
                        plugin.getLogger().log(Level.WARNING, "Could not write transactions.log", e);
                    }
                }
            }
        });
    }
}
