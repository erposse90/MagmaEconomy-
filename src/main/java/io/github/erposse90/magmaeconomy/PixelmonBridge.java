package io.github.erposse90.magmaeconomy;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Bridge to the Pixelmon bank account (PokeMoney), accessed reflectively.
 *
 * Why reflection: the Pixelmon jar is not published to a public Maven
 * repository and cannot be redistributed, so a direct compile dependency
 * would make this project unbuildable for everyone else. The reflective
 * calls below are exactly the ones the original code made directly:
 *   Pixelmon.moneyManager.getBankAccount(uuid) -> Optional<IPixelmonBankAccount>
 *   account.getMoney() / account.changeMoney(int)
 *
 * If Pixelmon is absent or its API changed, every method fails soft
 * (returns false / -1) and logs once, instead of crashing commands.
 */
public class PixelmonBridge {

    /** Pixelmon caps a single change; the original clamped to this range. */
    private static final int MAX_CHANGE = 999999;

    private final MagmaEconomyPlugin plugin;
    private boolean available;
    private boolean warned;
    private Object moneyManager;
    private Method getBankAccount;

    public PixelmonBridge(MagmaEconomyPlugin plugin) {
        this.plugin = plugin;
        init();
    }

    private void init() {
        if (Bukkit.getPluginManager().getPlugin("Pixelmon") == null) {
            plugin.getLogger().warning("Pixelmon not found: /deposit and /withdraw are disabled, "
                    + "the Vault economy still works.");
            available = false;
            return;
        }
        try {
            Class<?> pixelmon = Class.forName("com.pixelmonmod.pixelmon.Pixelmon");
            Field field = pixelmon.getField("moneyManager");
            moneyManager = field.get(null);
            getBankAccount = moneyManager.getClass().getMethod("getBankAccount", UUID.class);
            available = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING,
                    "Pixelmon is present but its economy API could not be hooked; bridge disabled.", e);
            available = false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    private Object account(Player player) {
        if (!available || player == null) {
            return null;
        }
        try {
            Object result = getBankAccount.invoke(moneyManager, player.getUniqueId());
            if (result instanceof Optional) {
                return ((Optional<?>) result).orElse(null);
            }
            return result;
        } catch (ReflectiveOperationException | LinkageError e) {
            warnOnce(e);
            return null;
        }
    }

    /** Current PokeMoney balance, or -1 if unavailable. */
    public int getBalance(Player player) {
        Object account = account(player);
        if (account == null) {
            return -1;
        }
        try {
            Method getMoney = account.getClass().getMethod("getMoney");
            return ((Number) getMoney.invoke(account)).intValue();
        } catch (ReflectiveOperationException | LinkageError e) {
            warnOnce(e);
            return -1;
        }
    }

    public boolean canAfford(Player player, double amount) {
        int balance = getBalance(player);
        return balance >= 0 && balance >= amount;
    }

    /** Adds PokeMoney. Returns false if the bridge could not do it. */
    public boolean deposit(Player player, double amount) {
        return change(player, clamp((int) amount, 0, MAX_CHANGE));
    }

    /** Removes PokeMoney. Returns false if the bridge could not do it. */
    public boolean withdraw(Player player, double amount) {
        return change(player, -clamp((int) amount, 0, MAX_CHANGE));
    }

    private boolean change(Player player, int delta) {
        Object account = account(player);
        if (account == null || delta == 0) {
            return false;
        }
        try {
            Method getMoney = account.getClass().getMethod("getMoney");
            Method changeMoney = account.getClass().getMethod("changeMoney", int.class);
            int before = ((Number) getMoney.invoke(account)).intValue();
            int after = ((Number) changeMoney.invoke(account, clamp(delta, -MAX_CHANGE, MAX_CHANGE))).intValue();
            return after != before;
        } catch (ReflectiveOperationException | LinkageError e) {
            warnOnce(e);
            return false;
        }
    }

    private void warnOnce(Throwable e) {
        if (!warned) {
            warned = true;
            plugin.getLogger().log(Level.WARNING, "Pixelmon bridge call failed; further errors suppressed.", e);
        }
    }

    static int clamp(int num, int min, int max) {
        return num < min ? min : Math.min(num, max);
    }
}
