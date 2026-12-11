package io.github.erposse90.magmaeconomy;

import java.text.DecimalFormat;
import java.util.Collections;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;

/**
 * Vault Economy implementation backed by EconomyService.
 *
 * Fixes over the original VEconomy:
 * - createPlayerAccount(OfflinePlayer) and hasAccount(...) called
 *   themselves recursively (stack overflow for any Vault plugin using them).
 * - has(...) always returned false, so other plugins thought nobody
 *   could ever afford anything.
 * - withdrawPlayer silently zeroed the balance when funds were short
 *   and still reported SUCCESS; it now reports FAILURE and changes nothing.
 * - getBanks() cast the default config section to List (ClassCastException);
 *   banks are unsupported, so it returns an empty list.
 * - bank* methods returned null in places; they now return FAILURE responses.
 * - offline/unknown players no longer cause NullPointerExceptions.
 */
public class VaultEconomy implements Economy {

    private final MagmaEconomyPlugin plugin;
    private final EconomyService economy;
    private final DecimalFormat format = new DecimalFormat("#,###.##");

    public VaultEconomy(MagmaEconomyPlugin plugin, EconomyService economy) {
        this.plugin = plugin;
        this.economy = economy;
    }

    private OfflinePlayer resolve(String name) {
        if (name == null) {
            return null;
        }
        OfflinePlayer online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        // Vault's name-based API is legacy; this matches the original behaviour
        // of looking the player up by name, without the NPE when offline.
        @SuppressWarnings("deprecation")
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline : null;
    }

    private EconomyResponse failure(String message) {
        return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, message);
    }

    private EconomyResponse bankUnsupported() {
        return failure("Banks are not supported by MagmaEconomy.");
    }

    @Override
    public boolean isEnabled() {
        return plugin.isEnabled();
    }

    @Override
    public String getName() {
        return "MagmaEconomy";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return 2;
    }

    @Override
    public String format(double amount) {
        return format.format(amount);
    }

    @Override
    public String currencyNamePlural() {
        return plugin.getConfig().getString("currency.plural", "Money");
    }

    @Override
    public String currencyNameSingular() {
        return plugin.getConfig().getString("currency.singular", "Money");
    }

    @Override
    public boolean hasAccount(String playerName) {
        OfflinePlayer player = resolve(playerName);
        return player != null && economy.hasAccount(player);
    }

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return player != null && economy.hasAccount(player);
    }

    @Override
    public boolean hasAccount(String playerName, String worldName) {
        return hasAccount(playerName);
    }

    @Override
    public boolean hasAccount(OfflinePlayer player, String worldName) {
        return hasAccount(player);
    }

    @Override
    public double getBalance(String playerName) {
        OfflinePlayer player = resolve(playerName);
        return player == null ? 0.0D : economy.getBalance(player);
    }

    @Override
    public double getBalance(OfflinePlayer player) {
        return player == null ? 0.0D : economy.getBalance(player);
    }

    @Override
    public double getBalance(String playerName, String world) {
        return getBalance(playerName);
    }

    @Override
    public double getBalance(OfflinePlayer player, String world) {
        return getBalance(player);
    }

    @Override
    public boolean has(String playerName, double amount) {
        OfflinePlayer player = resolve(playerName);
        return player != null && economy.has(player, amount);
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return player != null && economy.has(player, amount);
    }

    @Override
    public boolean has(String playerName, String worldName, double amount) {
        return has(playerName, amount);
    }

    @Override
    public boolean has(OfflinePlayer player, String worldName, double amount) {
        return has(player, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(String playerName, double amount) {
        OfflinePlayer player = resolve(playerName);
        if (player == null) {
            return failure("Player not found.");
        }
        double updated = economy.withdraw(player, amount, "VAULT_WITHDRAW", "");
        if (updated < 0) {
            return new EconomyResponse(amount, economy.getBalance(player),
                    EconomyResponse.ResponseType.FAILURE, "Insufficient funds.");
        }
        return new EconomyResponse(amount, updated, EconomyResponse.ResponseType.SUCCESS, null);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        if (player == null) {
            return failure("Player not found.");
        }
        double updated = economy.withdraw(player, amount, "VAULT_WITHDRAW", "");
        if (updated < 0) {
            return new EconomyResponse(amount, economy.getBalance(player),
                    EconomyResponse.ResponseType.FAILURE, "Insufficient funds.");
        }
        return new EconomyResponse(amount, updated, EconomyResponse.ResponseType.SUCCESS, null);
    }

    @Override
    public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) {
        return withdrawPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) {
        return withdrawPlayer(player, amount);
    }

    @Override
    public EconomyResponse depositPlayer(String playerName, double amount) {
        OfflinePlayer player = resolve(playerName);
        if (player == null) {
            return failure("Player not found.");
        }
        double updated = economy.deposit(player, amount, "VAULT_DEPOSIT", "");
        if (updated < 0) {
            return failure("Invalid amount.");
        }
        return new EconomyResponse(amount, updated, EconomyResponse.ResponseType.SUCCESS, null);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        if (player == null) {
            return failure("Player not found.");
        }
        double updated = economy.deposit(player, amount, "VAULT_DEPOSIT", "");
        if (updated < 0) {
            return failure("Invalid amount.");
        }
        return new EconomyResponse(amount, updated, EconomyResponse.ResponseType.SUCCESS, null);
    }

    @Override
    public EconomyResponse depositPlayer(String playerName, String worldName, double amount) {
        return depositPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) {
        return depositPlayer(player, amount);
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse isBankOwner(String name, String playerName) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse isBankMember(String name, String playerName) {
        return bankUnsupported();
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        return bankUnsupported();
    }

    @Override
    public List<String> getBanks() {
        return Collections.emptyList();
    }

    @Override
    public boolean createPlayerAccount(String playerName) {
        OfflinePlayer player = resolve(playerName);
        return player != null && economy.createAccount(player);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        return player != null && economy.createAccount(player);
    }

    @Override
    public boolean createPlayerAccount(String playerName, String worldName) {
        return createPlayerAccount(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player, String worldName) {
        return createPlayerAccount(player);
    }
}
