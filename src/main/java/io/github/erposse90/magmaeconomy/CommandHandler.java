package io.github.erposse90.magmaeconomy;

import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * All plugin commands. The original Executor repeated the same
 * permission/argument/parse blocks eight times; here they are shared
 * helpers, and each command is a small method.
 *
 * Behaviour fixes vs the original:
 * - console senders no longer crash on a blind (Player) cast;
 * - negative/zero amounts are rejected (the original let /pay -100
 *   steal money from the target);
 * - /pay with a missing target no longer throws ArrayIndexOutOfBounds;
 * - /setbalance no longer prints "Wrong arguments!" after succeeding;
 * - offline targets are reported instead of causing NullPointerExceptions;
 * - the Pixelmon bridge is only touched by /deposit and /withdraw, so
 *   the other commands work on servers without Pixelmon;
 * - /convert money->item maths is a single floor division capped at one
 *   stack, and the configured item id is validated before it reaches the
 *   console "give" command (the author's console-command trick, kept,
 *   but no longer injectable through a crafted config value).
 */
public class CommandHandler implements CommandExecutor {

    private final MagmaEconomyPlugin plugin;
    private final EconomyService economy;
    private final PixelmonBridge bridge;
    private final Messages messages;

    public CommandHandler(MagmaEconomyPlugin plugin, EconomyService economy,
                          PixelmonBridge bridge, Messages messages) {
        this.plugin = plugin;
        this.economy = economy;
        this.bridge = bridge;
        this.messages = messages;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.get("playersOnly"));
            return true;
        }
        Player player = (Player) sender;
        if (!plugin.isEconomyEnabled()) {
            player.sendMessage(messages.get("moduleDisabled", "module", "economy"));
            return true;
        }
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        if (!player.hasPermission("magmaeconomy." + name)) {
            player.sendMessage(messages.get("noPerms"));
            return true;
        }
        switch (name) {
            case "balance":
                return balance(player, args);
            case "setbalance":
                return setBalance(player, args);
            case "adminpay":
                return adminAdjust(player, args, true);
            case "admintake":
                return adminAdjust(player, args, false);
            case "pay":
                return pay(player, args);
            case "deposit":
                return deposit(player, args);
            case "withdraw":
                return withdraw(player, args);
            case "convert":
                return convert(player, args);
            default:
                return false;
        }
    }

    // ---- shared helpers -------------------------------------------------

    /** Parses a strictly positive amount, or null (message already sent). */
    private Double parseAmount(Player player, String raw, String usage) {
        try {
            double amount = Double.parseDouble(raw);
            if (amount <= 0 || Double.isNaN(amount) || Double.isInfinite(amount)) {
                player.sendMessage(messages.get("invalidAmount"));
                return null;
            }
            return amount;
        } catch (NumberFormatException e) {
            player.sendMessage(messages.get("wrongArgs"));
            player.sendMessage(messages.get("usage", "usage", usage));
            return null;
        }
    }

    private boolean checkArgs(Player player, String[] args, int min, int max, String usage) {
        if (args.length < min) {
            player.sendMessage(messages.get("noArgs"));
            player.sendMessage(messages.get("usage", "usage", usage));
            return false;
        }
        if (args.length > max) {
            player.sendMessage(messages.get("tooManyArgs"));
            player.sendMessage(messages.get("usage", "usage", usage));
            return false;
        }
        return true;
    }

    /** Online target with an account, or null (message already sent). */
    private Player target(Player player, String name) {
        Player target = Bukkit.getPlayerExact(name);
        if (target == null || !economy.hasAccount(target)) {
            player.sendMessage(messages.get("notFound"));
            return null;
        }
        return target;
    }

    private String money(double amount) {
        return String.valueOf(amount);
    }

    // ---- commands -------------------------------------------------------

    private boolean balance(Player player, String[] args) {
        if (!checkArgs(player, args, 0, 1, "/balance [player]")) {
            return true;
        }
        if (args.length == 1) {
            if (!player.hasPermission("magmaeconomy.balance.others")) {
                player.sendMessage(messages.get("noPerms"));
                return true;
            }
            Player target = target(player, args[0]);
            if (target == null) {
                return true;
            }
            player.sendMessage(messages.get("playerBalance",
                    "target", target.getName(), "money", money(economy.getBalance(target))));
            return true;
        }
        player.sendMessage(messages.get("yourBalance", "money", money(economy.getBalance(player))));
        return true;
    }

    private boolean setBalance(Player player, String[] args) {
        if (!checkArgs(player, args, 1, 2, "/setbalance <money> [player]")) {
            return true;
        }
        Double amount = parseAmount(player, args[0], "/setbalance <money> [player]");
        if (amount == null) {
            return true;
        }
        Player target = args.length == 2 ? target(player, args[1]) : player;
        if (target == null) {
            return true;
        }
        economy.setBalance(target, amount, "SETBALANCE", "by=" + player.getName());
        target.sendMessage(messages.get("yourNewBalance", "money", money(economy.getBalance(target))));
        if (!target.equals(player)) {
            player.sendMessage(messages.get("targetNewBalance",
                    "target", target.getName(), "money", money(economy.getBalance(target))));
        }
        return true;
    }

    private boolean adminAdjust(Player player, String[] args, boolean give) {
        String usage = give ? "/adminpay <money> [player]" : "/admintake <money> [player]";
        if (!checkArgs(player, args, 1, 2, usage)) {
            return true;
        }
        Double amount = parseAmount(player, args[0], usage);
        if (amount == null) {
            return true;
        }
        Player target = args.length == 2 ? target(player, args[1]) : player;
        if (target == null) {
            return true;
        }
        if (give) {
            economy.deposit(target, amount, "ADMINPAY", "by=" + player.getName());
            target.sendMessage(messages.get("adminReceived", "money", money(amount)));
            player.sendMessage(messages.get("adminPaid",
                    "money", money(amount), "target", target.getName()));
        } else {
            if (economy.withdraw(target, amount, "ADMINTAKE", "by=" + player.getName()) < 0) {
                player.sendMessage(messages.get("noMoney"));
                return true;
            }
            target.sendMessage(messages.get("adminRemoved", "money", money(amount)));
            player.sendMessage(messages.get("adminTook",
                    "money", money(amount), "target", target.getName()));
        }
        return true;
    }

    private boolean pay(Player player, String[] args) {
        if (!checkArgs(player, args, 2, 2, "/pay <money> <player>")) {
            return true;
        }
        Double amount = parseAmount(player, args[0], "/pay <money> <player>");
        if (amount == null) {
            return true;
        }
        Player target = target(player, args[1]);
        if (target == null) {
            return true;
        }
        if (target.equals(player)) {
            player.sendMessage(messages.get("dontPayYourself"));
            return true;
        }
        if (economy.withdraw(player, amount, "PAY", "to=" + target.getName()) < 0) {
            player.sendMessage(messages.get("noMoney"));
            return true;
        }
        economy.deposit(target, amount, "PAY_RECEIVED", "from=" + player.getName());
        target.sendMessage(messages.get("received",
                "money", money(amount), "target", player.getName()));
        player.sendMessage(messages.get("paid",
                "money", money(amount), "target", target.getName()));
        return true;
    }

    private boolean deposit(Player player, String[] args) {
        if (!checkArgs(player, args, 1, 1, "/deposit <money>")) {
            return true;
        }
        Double amount = parseAmount(player, args[0], "/deposit <money>");
        if (amount == null) {
            return true;
        }
        if (!bridge.isAvailable()) {
            player.sendMessage(messages.get("bridgeUnavailable"));
            return true;
        }
        if (!bridge.canAfford(player, amount)) {
            player.sendMessage(messages.get("noPokeMoney"));
            return true;
        }
        if (!bridge.withdraw(player, amount)) {
            player.sendMessage(messages.get("bridgeUnavailable"));
            return true;
        }
        economy.deposit(player, amount, "DEPOSIT", "from=PokeMoney");
        player.sendMessage(messages.get("deposited", "money", money(amount)));
        return true;
    }

    private boolean withdraw(Player player, String[] args) {
        if (!checkArgs(player, args, 1, 1, "/withdraw <money>")) {
            return true;
        }
        Double amount = parseAmount(player, args[0], "/withdraw <money>");
        if (amount == null) {
            return true;
        }
        if (!bridge.isAvailable()) {
            player.sendMessage(messages.get("bridgeUnavailable"));
            return true;
        }
        if (!economy.has(player, amount)) {
            player.sendMessage(messages.get("noMoney"));
            return true;
        }
        if (!bridge.deposit(player, amount)) {
            player.sendMessage(messages.get("bridgeUnavailable"));
            return true;
        }
        economy.withdraw(player, amount, "WITHDRAW", "to=PokeMoney");
        player.sendMessage(messages.get("withdrew", "money", money(amount)));
        return true;
    }

    private boolean convert(Player player, String[] args) {
        if (!checkArgs(player, args, 0, 1, "/convert [money]")) {
            return true;
        }
        return args.length == 1 ? convertMoneyToItem(player, args[0]) : convertItemToMoney(player);
    }

    private boolean convertItemToMoney(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR) {
            player.sendMessage(messages.get("convertWrong"));
            return true;
        }
        String path = "convert." + hand.getType().toString();
        if (!plugin.getConfig().contains(path)) {
            player.sendMessage(messages.get("convertWrong"));
            return true;
        }
        double total = plugin.getConfig().getDouble(path) * hand.getAmount();
        economy.deposit(player, total, "CONVERT_ITEM", "item=" + hand.getType());
        player.getInventory().setItemInMainHand(null);
        player.sendMessage(messages.get("convertSuccess", "money", money(economy.getBalance(player))));
        return true;
    }

    private boolean convertMoneyToItem(Player player, String raw) {
        Double amount = parseAmount(player, raw, "/convert <money>");
        if (amount == null) {
            return true;
        }
        if (player.getInventory().firstEmpty() == -1) {
            player.sendMessage(messages.get("fullInventory"));
            return true;
        }
        String obj = plugin.getConfig().getString("reconvert.obj", "");
        double coin = plugin.getConfig().getDouble("reconvert.coin", 0);
        if (coin <= 0 || obj == null || !obj.matches("[A-Za-z0-9_:\\-]+")) {
            plugin.getLogger().warning("Invalid reconvert.obj / reconvert.coin in config.yml; /convert disabled.");
            player.sendMessage(messages.get("convertWrong"));
            return true;
        }
        if (amount < coin) {
            player.sendMessage(messages.get("convertMinCost", "money", money(coin)));
            return true;
        }
        int stack = (int) Math.floor(amount / coin);
        boolean capped = stack > 64;
        if (capped) {
            stack = 64;
        }
        double cost = stack * coin;
        if (economy.withdraw(player, cost, "CONVERT_MONEY", "item=" + obj + " x" + stack) < 0) {
            player.sendMessage(messages.get("noMoney"));
            return true;
        }
        // The author's original trick, kept: mod items cannot be created
        // through the Bukkit API, so the item is given by a console command.
        String command = "give " + player.getName() + " " + obj + " " + stack;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        player.sendMessage(messages.get("objReceived",
                "amount", String.valueOf(stack), "obj", obj, "money", money(cost)));
        if (capped) {
            player.sendMessage(messages.get("convertStackCap"));
        }
        return true;
    }
}
