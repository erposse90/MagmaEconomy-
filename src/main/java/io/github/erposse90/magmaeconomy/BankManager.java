package io.github.erposse90.magmaeconomy;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;

/**
 * Bank and loans module (toggleable). A separate bank balance persisted in
 * bank.yml, moved to/from the wallet (the Vault/Pixelmon-bridged economy
 * balance), plus one active loan at a time with a flat, transparent
 * interest percentage applied once when the loan is taken.
 *
 * Chest GUI (/bank, /magma hub) and text commands
 * (/bank deposit|withdraw|loan|repay|balance) share the same operations.
 * Loans keep working if the bank module is off (loan-only GUI/commands);
 * both need the economy module, since the wallet is the other side of
 * every transfer.
 */
public class BankManager implements Listener, CommandExecutor {

    private final MagmaEconomyPlugin plugin;
    private final EconomyService economy;
    private final TransactionLog log;
    private final Messages messages;
    private final File file;
    private FileConfiguration bank;

    public BankManager(MagmaEconomyPlugin plugin, EconomyService economy,
                       TransactionLog log, Messages messages) {
        this.plugin = plugin;
        this.economy = economy;
        this.log = log;
        this.messages = messages;
        this.file = new File(plugin.getDataFolder(), "bank.yml");
        load();
    }

    // ---- configuration ----------------------------------------------------

    public boolean economyEnabled() {
        return plugin.getConfig().getBoolean("modules.economy.enabled", true);
    }

    public boolean bankEnabled() {
        return economyEnabled()
                && plugin.getConfig().getBoolean("modules.bank.enabled", true);
    }

    public boolean loansEnabled() {
        return economyEnabled()
                && plugin.getConfig().getBoolean("modules.loans.enabled", true);
    }

    private double loanMin() {
        return Math.max(0, plugin.getConfig().getDouble("loans.min", 100.0D));
    }

    private double loanMax() {
        return Math.max(loanMin(), plugin.getConfig().getDouble("loans.max", 10000.0D));
    }

    private double loanInterest() {
        return Math.max(0, plugin.getConfig().getDouble("loans.interest-percent", 10.0D));
    }

    private List<Double> presets() {
        List<Double> result = new ArrayList<Double>();
        for (Object raw : plugin.getConfig().getList("bank.preset-amounts",
                java.util.Arrays.asList(100, 500, 1000, 5000))) {
            if (raw instanceof Number) {
                double amount = ((Number) raw).doubleValue();
                if (Amounts.isValid(amount)) {
                    result.add(Amounts.round2(amount));
                }
            }
        }
        if (result.isEmpty()) {
            result.add(100.0D);
        }
        return result.subList(0, Math.min(4, result.size()));
    }

    // ---- storage ------------------------------------------------------------

    private void load() {
        if (!file.exists()) {
            try {
                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                file.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not create bank.yml", e);
            }
        }
        bank = YamlConfiguration.loadConfiguration(file);
    }

    private void save() {
        try {
            bank.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save bank.yml", e);
        }
    }

    private String base(Player player) {
        return "Bank." + player.getUniqueId().toString();
    }

    public double bankBalance(Player player) {
        return Amounts.round2(bank.getDouble(base(player) + ".balance", 0.0D));
    }

    private void setBankBalance(Player player, double amount) {
        bank.set(base(player) + ".balance", Amounts.round2(amount));
        save();
    }

    public double loanOwed(Player player) {
        return Amounts.round2(bank.getDouble(base(player) + ".loan.owed", 0.0D));
    }

    public double loanPrincipal(Player player) {
        return Amounts.round2(bank.getDouble(base(player) + ".loan.principal", 0.0D));
    }

    public boolean hasLoan(Player player) {
        return loanOwed(player) > 0;
    }

    // ---- operations (return an error message key, or null on success) ------

    public String depositToBank(Player player, double amount) {
        if (!bankEnabled()) {
            return "moduleDisabled";
        }
        if (!Amounts.isValid(amount)) {
            return "invalidAmount";
        }
        if (economy.withdraw(player, amount, "BANK_DEPOSIT", "") < 0) {
            return "noMoney";
        }
        double updated = Amounts.round2(bankBalance(player) + amount);
        setBankBalance(player, updated);
        log.log("BANK_DEPOSITED", player.getName(), amount, updated, "");
        return null;
    }

    public String withdrawFromBank(Player player, double amount) {
        if (!bankEnabled()) {
            return "moduleDisabled";
        }
        if (!Amounts.isValid(amount)) {
            return "invalidAmount";
        }
        if (bankBalance(player) < amount) {
            return "bankNoMoney";
        }
        double updated = Amounts.round2(bankBalance(player) - amount);
        setBankBalance(player, updated);
        economy.deposit(player, amount, "BANK_WITHDRAW", "");
        log.log("BANK_WITHDRAWN", player.getName(), -amount, updated, "");
        return null;
    }

    public String takeLoan(Player player, double principal) {
        if (!loansEnabled()) {
            return "moduleDisabled";
        }
        if (!Amounts.isValid(principal)) {
            return "invalidAmount";
        }
        if (hasLoan(player)) {
            return "loanAlreadyActive";
        }
        if (principal < loanMin() || principal > loanMax()) {
            return "loanOutOfRange";
        }
        double total = Amounts.loanTotal(principal, loanInterest());
        if (total < 0) {
            return "invalidAmount";
        }
        bank.set(base(player) + ".loan.principal", Amounts.round2(principal));
        bank.set(base(player) + ".loan.owed", total);
        bank.set(base(player) + ".loan.taken", System.currentTimeMillis());
        save();
        economy.deposit(player, principal, "LOAN_TAKEN",
                "owed=" + Amounts.format(total) + " interest=" + Amounts.format(loanInterest()) + "%");
        return null;
    }

    /** Repays up to the amount owed; returns the amount actually repaid, or -1. */
    public double repayLoan(Player player, double amount) {
        if (!loansEnabled() || !Amounts.isValid(amount) || !hasLoan(player)) {
            return -1;
        }
        double paid = Math.min(amount, loanOwed(player));
        if (economy.withdraw(player, paid, "LOAN_REPAY", "") < 0) {
            return -1;
        }
        double remaining = Amounts.round2(loanOwed(player) - paid);
        if (remaining <= 0) {
            bank.set(base(player) + ".loan", null);
        } else {
            bank.set(base(player) + ".loan.owed", remaining);
        }
        save();
        log.log("LOAN_REPAID", player.getName(), -paid, remaining, "");
        return paid;
    }

    // ---- commands -----------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.get("playersOnly"));
            return true;
        }
        Player player = (Player) sender;
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        if (!player.hasPermission("magmaeconomy." + name)) {
            player.sendMessage(messages.get("noPerms"));
            return true;
        }
        if ("magma".equals(name)) {
            openHub(player);
            return true;
        }
        // /bank
        if (args.length == 0) {
            if (!bankEnabled() && !loansEnabled()) {
                player.sendMessage(messages.get("moduleDisabled", "module", "bank"));
                return true;
            }
            openBankGui(player);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("balance".equals(sub) || "info".equals(sub)) {
            sendInfo(player);
            return true;
        }
        if (!"deposit".equals(sub) && !"withdraw".equals(sub)
                && !"loan".equals(sub) && !"repay".equals(sub)) {
            player.sendMessage(messages.get("usage",
                    "usage", "/bank [deposit|withdraw|loan|repay|balance] [amount]"));
            return true;
        }
        if (args.length != 2) {
            player.sendMessage(messages.get("usage", "usage", "/bank " + sub + " <amount>"));
            return true;
        }
        Double amount = "all".equalsIgnoreCase(args[1])
                ? allAmount(player, sub) : Amounts.parsePositive(args[1]);
        if (amount == null || amount <= 0) {
            player.sendMessage(messages.get("invalidAmount"));
            return true;
        }
        applyOperation(player, sub, amount);
        return true;
    }

    private Double allAmount(Player player, String sub) {
        if ("deposit".equals(sub)) {
            return Amounts.round2(economy.getBalance(player));
        }
        if ("withdraw".equals(sub)) {
            return bankBalance(player);
        }
        if ("repay".equals(sub)) {
            return loanOwed(player);
        }
        return null;
    }

    private void applyOperation(Player player, String sub, double amount) {
        String error;
        if ("deposit".equals(sub)) {
            error = depositToBank(player, amount);
            if (error == null) {
                player.sendMessage(messages.get("bankDeposited",
                        "money", Amounts.format(amount),
                        "balance", Amounts.format(bankBalance(player))));
            }
        } else if ("withdraw".equals(sub)) {
            error = withdrawFromBank(player, amount);
            if (error == null) {
                player.sendMessage(messages.get("bankWithdrew",
                        "money", Amounts.format(amount),
                        "balance", Amounts.format(bankBalance(player))));
            }
        } else if ("loan".equals(sub)) {
            error = takeLoan(player, amount);
            if (error == null) {
                player.sendMessage(messages.get("loanTaken",
                        "money", Amounts.format(amount),
                        "owed", Amounts.format(loanOwed(player)),
                        "interest", Amounts.format(loanInterest())));
            }
        } else {
            double paid = repayLoan(player, amount);
            error = paid < 0 ? (hasLoan(player) ? "noMoney" : "loanNone") : null;
            if (error == null) {
                player.sendMessage(messages.get(hasLoan(player) ? "loanRepaid" : "loanCleared",
                        "money", Amounts.format(paid),
                        "owed", Amounts.format(loanOwed(player))));
            }
        }
        if (error != null) {
            player.sendMessage(errorMessage(error));
        }
    }

    private String errorMessage(String key) {
        if ("loanOutOfRange".equals(key)) {
            return messages.get(key,
                    "min", Amounts.format(loanMin()), "max", Amounts.format(loanMax()));
        }
        if ("moduleDisabled".equals(key)) {
            return messages.get(key, "module", "bank/loans");
        }
        return messages.get(key);
    }

    private void sendInfo(Player player) {
        player.sendMessage(messages.get("bankInfo",
                "wallet", Amounts.format(economy.getBalance(player)),
                "balance", Amounts.format(bankBalance(player)),
                "owed", Amounts.format(loanOwed(player))));
    }

    // ---- GUI ------------------------------------------------------------------

    public void openHub(Player player) {
        Gui.MagmaGui holder = new Gui.MagmaGui("hub");
        Inventory inv = Gui.create(holder, 27, messages.get("hubTitle"));
        inv.setItem(11, Gui.item("GOLD_INGOT", messages.get("hubWallet"),
                messages.get("hubWalletLore",
                        "wallet", Amounts.format(economy.getBalance(player)))));
        if (bankEnabled() || loansEnabled()) {
            inv.setItem(13, Gui.item("CHEST", messages.get("hubBank"),
                    messages.get("hubBankLore",
                            "balance", Amounts.format(bankBalance(player)),
                            "owed", Amounts.format(loanOwed(player)))));
            holder.setAction(13, "open-bank");
        }
        inv.setItem(15, Gui.item("BOOK", messages.get("hubHelp"),
                messages.get("hubHelpLore")));
        Gui.fill(inv);
        Gui.open(player, inv);
    }

    public void openBankGui(Player player) {
        Gui.MagmaGui holder = new Gui.MagmaGui("bank");
        Inventory inv = Gui.create(holder, 54, messages.get("bankTitle"));
        inv.setItem(4, Gui.item("CHEST", messages.get("bankInfoItem"),
                messages.get("bankInfoLore",
                        "wallet", Amounts.format(economy.getBalance(player)),
                        "balance", Amounts.format(bankBalance(player)),
                        "owed", Amounts.format(loanOwed(player)),
                        "interest", Amounts.format(loanInterest()))));
        List<Double> presets = presets();
        if (bankEnabled()) {
            inv.setItem(9, Gui.item("EMERALD", messages.get("bankDepositTitle")));
            for (int i = 0; i < presets.size(); i++) {
                int slot = 10 + i;
                inv.setItem(slot, Gui.item("EMERALD",
                        messages.get("bankDepositButton", "money", Amounts.format(presets.get(i)))));
                holder.setAction(slot, "deposit:" + presets.get(i));
            }
            inv.setItem(14, Gui.item("EMERALD_BLOCK", messages.get("bankDepositAll")));
            holder.setAction(14, "deposit:all");

            inv.setItem(18, Gui.item("GOLD_INGOT", messages.get("bankWithdrawTitle")));
            for (int i = 0; i < presets.size(); i++) {
                int slot = 19 + i;
                inv.setItem(slot, Gui.item("GOLD_INGOT",
                        messages.get("bankWithdrawButton", "money", Amounts.format(presets.get(i)))));
                holder.setAction(slot, "withdraw:" + presets.get(i));
            }
            inv.setItem(23, Gui.item("GOLD_BLOCK", messages.get("bankWithdrawAll")));
            holder.setAction(23, "withdraw:all");
        }
        if (loansEnabled()) {
            inv.setItem(27, Gui.item("PAPER", messages.get("loanTitle"),
                    messages.get("loanInfoLore",
                            "min", Amounts.format(loanMin()),
                            "max", Amounts.format(loanMax()),
                            "interest", Amounts.format(loanInterest()),
                            "owed", Amounts.format(loanOwed(player)))));
            double[] loanPresets = {loanMin(),
                    Amounts.round2((loanMin() + loanMax()) / 2.0D), loanMax()};
            for (int i = 0; i < loanPresets.length; i++) {
                int slot = 28 + i;
                inv.setItem(slot, Gui.item("PAPER",
                        messages.get("loanButton",
                                "money", Amounts.format(loanPresets[i]),
                                "owed", Amounts.format(Amounts.loanTotal(loanPresets[i], loanInterest())))));
                holder.setAction(slot, "loan:" + loanPresets[i]);
            }
            inv.setItem(36, Gui.item("BOOK", messages.get("loanRepayTitle")));
            for (int i = 0; i < presets.size(); i++) {
                int slot = 37 + i;
                inv.setItem(slot, Gui.item("BOOK",
                        messages.get("loanRepayButton", "money", Amounts.format(presets.get(i)))));
                holder.setAction(slot, "repay:" + presets.get(i));
            }
            inv.setItem(41, Gui.item("DIAMOND", messages.get("loanRepayAll"),
                    messages.get("loanRepayAllLore", "owed", Amounts.format(loanOwed(player)))));
            holder.setAction(41, "repay:all");
        }
        inv.setItem(49, Gui.item("ARROW", messages.get("guiBack")));
        holder.setAction(49, "open-hub");
        Gui.fill(inv);
        Gui.open(player, inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!Gui.isOurs(event.getInventory())
                || !(event.getWhoClicked() instanceof Player)) {
            return;
        }
        Gui.MagmaGui holder = Gui.holderOf(event.getInventory());
        if (holder == null || (!"bank".equals(holder.kind()) && !"hub".equals(holder.kind()))) {
            return;
        }
        event.setCancelled(true);
        if (event.getRawSlot() < 0 || event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        String action = holder.actionAt(event.getRawSlot());
        if (action == null) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        if ("open-bank".equals(action)) {
            openBankGui(player);
            return;
        }
        if ("open-hub".equals(action)) {
            openHub(player);
            return;
        }
        int colon = action.indexOf(':');
        if (colon < 0) {
            return;
        }
        String sub = action.substring(0, colon);
        String raw = action.substring(colon + 1);
        Double amount = "all".equals(raw) ? allAmount(player, sub) : Amounts.parsePositive(raw);
        if (amount == null || amount <= 0) {
            player.sendMessage(messages.get("invalidAmount"));
            return;
        }
        applyOperation(player, sub, amount);
        openBankGui(player);
    }
}
