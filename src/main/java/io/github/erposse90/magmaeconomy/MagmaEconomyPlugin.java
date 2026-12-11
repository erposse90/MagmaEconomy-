package io.github.erposse90.magmaeconomy;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import net.milkbowl.vault.economy.Economy;

/**
 * MagmaEconomy: an economy plugin and bridge between the Pixelmon
 * economy and Vault, for legacy hybrid servers (Magma/Mohist).
 *
 * Original author: Erposse90 (Paolo). 1.6.0-beta adds toggleable
 * modules on top of the cleaned-up economy: bank, loans and
 * authentication (typed or visual GUI password), each switchable in
 * config.yml under modules.*. Auth is off by default so upgrading a
 * server never locks existing players out.
 */
public class MagmaEconomyPlugin extends JavaPlugin implements Listener {

    private EconomyService economy;
    private VaultEconomy vaultEconomy;
    private AuthManager auth;
    private BankManager bank;

    public boolean isEconomyEnabled() {
        return getConfig().getBoolean("modules.economy.enabled", true);
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();

        DataStore data = new DataStore(this);
        TransactionLog log = new TransactionLog(this);
        economy = new EconomyService(this, data, log);
        Messages messages = new Messages(this);
        PixelmonBridge bridge = new PixelmonBridge(this);

        CommandHandler handler = new CommandHandler(this, economy, bridge, messages);
        String[] commands = {"balance", "setbalance", "pay", "adminpay",
                "admintake", "convert", "deposit", "withdraw"};
        for (String command : commands) {
            if (getCommand(command) != null) {
                getCommand(command).setExecutor(handler);
            }
        }

        auth = new AuthManager(this, messages);
        String[] authCommands = {"register", "login", "changepassword",
                "unregister", "authreset"};
        for (String command : authCommands) {
            if (getCommand(command) != null) {
                getCommand(command).setExecutor(auth);
            }
        }
        Bukkit.getPluginManager().registerEvents(auth, this);
        if (auth.isEnabled()) {
            getLogger().info("Authentication module enabled (method: "
                    + getConfig().getString("auth.method", "ask") + ").");
        }

        bank = new BankManager(this, economy, log, messages);
        String[] bankCommands = {"bank", "magma"};
        for (String command : bankCommands) {
            if (getCommand(command) != null) {
                getCommand(command).setExecutor(bank);
            }
        }
        Bukkit.getPluginManager().registerEvents(bank, this);
        if (!isEconomyEnabled()) {
            getLogger().warning("Economy module disabled: economy commands, Vault, "
                    + "bank and loans are off (auth still works on its own).");
        }

        if (!isEconomyEnabled()) {
            // No Vault registration while the economy module is off.
        } else if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            getLogger().warning("Vault not found: MagmaEconomy will work as a standalone economy "
                    + "and Pixelmon bridge, but other plugins will not see it through Vault.");
        } else {
            vaultEconomy = new VaultEconomy(this, economy);
            getServer().getServicesManager().register(
                    Economy.class, vaultEconomy, this, ServicePriority.Normal);
            getLogger().info("Registered as Vault economy provider.");
        }

        Bukkit.getPluginManager().registerEvents(this, this);
        new UpdateChecker(this).checkAsync();
        getLogger().info("MagmaEconomy enabled.");
    }

    @Override
    public void onDisable() {
        if (auth != null) {
            auth.shutdown();
        }
        if (vaultEconomy != null) {
            getServer().getServicesManager().unregister(Economy.class, vaultEconomy);
        }
        getLogger().info("MagmaEconomy disabled.");
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (isEconomyEnabled()) {
            economy.createAccount(player);
        }
    }
}
