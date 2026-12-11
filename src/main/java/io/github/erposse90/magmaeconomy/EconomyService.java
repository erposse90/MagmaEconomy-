package io.github.erposse90.magmaeconomy;

import org.bukkit.OfflinePlayer;

/**
 * The plugin's own economy operations, in one place.
 *
 * Replaces the original Eco class, which extended the Vault economy
 * implementation and re-checked "is Vault present?" on every call.
 * Here balances always live in DataStore; Vault is only an interface
 * other plugins use to reach this same store (see VaultEconomy).
 */
public class EconomyService {

    private final MagmaEconomyPlugin plugin;
    private final DataStore data;
    private final TransactionLog log;

    public EconomyService(MagmaEconomyPlugin plugin, DataStore data, TransactionLog log) {
        this.plugin = plugin;
        this.data = data;
        this.log = log;
    }

    public double startBalance() {
        return plugin.getConfig().getDouble("startBalance", 500.0D);
    }

    public boolean hasAccount(OfflinePlayer player) {
        return data.hasAccount(player);
    }

    /** Creates the account with the starting balance if it does not exist. */
    public boolean createAccount(OfflinePlayer player) {
        if (player == null || data.hasAccount(player)) {
            return false;
        }
        data.setBalance(player, startBalance());
        log.log("CREATE", name(player), startBalance(), startBalance(), "");
        return true;
    }

    public double getBalance(OfflinePlayer player) {
        return data.getBalance(player);
    }

    public boolean has(OfflinePlayer player, double amount) {
        return amount >= 0 && getBalance(player) >= amount;
    }

    public void setBalance(OfflinePlayer player, double amount, String type, String detail) {
        double before = getBalance(player);
        data.setBalance(player, amount);
        log.log(type, name(player), amount - before, amount, detail);
    }

    /** Adds money. Returns the new balance, or -1 for an invalid amount. */
    public double deposit(OfflinePlayer player, double amount, String type, String detail) {
        if (player == null || amount < 0 || Double.isNaN(amount)) {
            return -1;
        }
        double updated = getBalance(player) + amount;
        data.setBalance(player, updated);
        log.log(type, name(player), amount, updated, detail);
        return updated;
    }

    /**
     * Removes money. Returns the new balance, or -1 if the amount is
     * invalid or the player cannot afford it (balance is left untouched,
     * unlike the original which silently zeroed it).
     */
    public double withdraw(OfflinePlayer player, double amount, String type, String detail) {
        if (player == null || amount < 0 || Double.isNaN(amount)) {
            return -1;
        }
        double balance = getBalance(player);
        if (balance < amount) {
            return -1;
        }
        double updated = balance - amount;
        data.setBalance(player, updated);
        log.log(type, name(player), -amount, updated, detail);
        return updated;
    }

    private String name(OfflinePlayer player) {
        return player == null ? "?" : String.valueOf(player.getName());
    }
}
