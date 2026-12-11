package io.github.erposse90.magmaeconomy;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.scheduler.BukkitTask;

/**
 * Authentication module (toggleable, off by default so upgrading a server
 * never locks existing players out). Works on offline-mode servers too:
 * accounts are keyed by lowercase name, bound to the UUID seen at
 * registration, and protected by a typed password or a visual item
 * combination (5-6 clicks in a chest GUI), chosen by the player when
 * auth.method is "ask". Secrets are stored only as PBKDF2 hashes in
 * accounts.yml.
 *
 * Until authenticated a player cannot move (looking around is allowed),
 * chat, run commands other than /login and /register, interact, fight,
 * drop or pick up items. A login timeout kicks, repeated failures lock
 * the account name temporarily.
 */
public class AuthManager implements Listener, CommandExecutor {

    private enum PendingMode {
        CHOOSE_REGISTER, REGISTER_VISUAL, LOGIN_VISUAL, CHANGE_VISUAL, UNREGISTER_VISUAL
    }

    private static class Pending {
        PendingMode mode;
        final List<String> sequence = new ArrayList<String>();
        List<String> firstSequence;
    }

    /** Items offered in the visual combination GUI (1.12.2 + 1.16.5 safe). */
    private static final String[] PALETTE = {
            "DIAMOND", "EMERALD", "GOLD_INGOT", "IRON_INGOT",
            "REDSTONE", "COAL", "APPLE", "BREAD",
            "EGG", "FEATHER", "ENDER_PEARL", "NETHER_STAR"
    };

    private final MagmaEconomyPlugin plugin;
    private final Messages messages;
    private final File file;
    private FileConfiguration accounts;

    private final Set<UUID> authenticated = new HashSet<UUID>();
    private final Map<UUID, Pending> pending = new HashMap<UUID, Pending>();
    private final Map<UUID, Long> joinTimes = new HashMap<UUID, Long>();
    private final Set<UUID> suppressReopen = new HashSet<UUID>();
    /** name -> [failedAttempts, lockUntilMillis] */
    private final Map<String, long[]> attempts = new HashMap<String, long[]>();
    /** name -> [ip, expiryMillis] */
    private final Map<String, Object[]> sessions = new HashMap<String, Object[]>();
    private BukkitTask timeoutTask;

    public AuthManager(MagmaEconomyPlugin plugin, Messages messages) {
        this.plugin = plugin;
        this.messages = messages;
        this.file = new File(plugin.getDataFolder(), "accounts.yml");
        load();
        timeoutTask = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override
            public void run() {
                checkTimeouts();
            }
        }, 20L, 20L);
    }

    public void shutdown() {
        if (timeoutTask != null) {
            timeoutTask.cancel();
        }
    }

    // ---- configuration --------------------------------------------------

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("modules.auth.enabled", false);
    }

    private String method() {
        String method = plugin.getConfig().getString("auth.method", "ask");
        if (method == null) {
            return "ask";
        }
        method = method.toLowerCase(Locale.ROOT);
        return ("normal".equals(method) || "visual".equals(method)) ? method : "ask";
    }

    private int visualLength() {
        int length = plugin.getConfig().getInt("auth.visual-length", 6);
        return (length == 5 || length == 6) ? length : 6;
    }

    private int iterations() {
        return Math.max(1000, plugin.getConfig().getInt("auth.hash-iterations", 60000));
    }

    // ---- storage --------------------------------------------------------

    private void load() {
        if (!file.exists()) {
            try {
                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                file.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not create accounts.yml", e);
            }
        }
        accounts = YamlConfiguration.loadConfiguration(file);
    }

    private void save() {
        try {
            accounts.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save accounts.yml", e);
        }
    }

    private String key(Player player) {
        return key(player.getName());
    }

    private String key(String name) {
        return "Accounts." + name.toLowerCase(Locale.ROOT);
    }

    public boolean isRegistered(String name) {
        return accounts.contains(key(name) + ".hash");
    }

    private String accountMethod(String name) {
        String method = accounts.getString(key(name) + ".method", "normal");
        return "visual".equals(method) ? "visual" : "normal";
    }

    private void createAccount(Player player, String method, String secret) {
        String base = key(player);
        accounts.set(base + ".uuid", player.getUniqueId().toString());
        accounts.set(base + ".method", method);
        accounts.set(base + ".hash", Passwords.hash(secret, iterations()));
        accounts.set(base + ".created", System.currentTimeMillis());
        save();
    }

    private boolean verify(Player player, String secret) {
        return Passwords.verify(secret, accounts.getString(key(player) + ".hash"));
    }

    public boolean isAuthenticated(Player player) {
        return !isEnabled() || authenticated.contains(player.getUniqueId());
    }

    // ---- session / attempts / timeout -----------------------------------

    private void markAuthenticated(Player player) {
        authenticated.add(player.getUniqueId());
        pending.remove(player.getUniqueId());
        joinTimes.remove(player.getUniqueId());
        attempts.remove(player.getName().toLowerCase(Locale.ROOT));
        int sessionMinutes = plugin.getConfig().getInt("auth.session-minutes", 0);
        if (sessionMinutes > 0 && player.getAddress() != null) {
            sessions.put(player.getName().toLowerCase(Locale.ROOT), new Object[]{
                    player.getAddress().getAddress().getHostAddress(),
                    System.currentTimeMillis() + sessionMinutes * 60000L});
        }
        accounts.set(key(player) + ".uuid", player.getUniqueId().toString());
        accounts.set(key(player) + ".last-login", System.currentTimeMillis());
        save();
    }

    private boolean hasValidSession(Player player) {
        Object[] session = sessions.get(player.getName().toLowerCase(Locale.ROOT));
        if (session == null || player.getAddress() == null) {
            return false;
        }
        boolean valid = session[0].equals(player.getAddress().getAddress().getHostAddress())
                && (Long) session[1] > System.currentTimeMillis();
        if (!valid) {
            sessions.remove(player.getName().toLowerCase(Locale.ROOT));
        }
        return valid;
    }

    private long lockRemainingSeconds(String name) {
        long[] state = attempts.get(name.toLowerCase(Locale.ROOT));
        if (state == null) {
            return 0;
        }
        long remaining = state[1] - System.currentTimeMillis();
        return remaining <= 0 ? 0 : (remaining + 999) / 1000;
    }

    /** Records a failure; returns true if the account is now locked. */
    private boolean recordFailure(Player player) {
        String name = player.getName().toLowerCase(Locale.ROOT);
        long[] state = attempts.get(name);
        if (state == null) {
            state = new long[]{0, 0};
            attempts.put(name, state);
        }
        state[0]++;
        int max = Math.max(1, plugin.getConfig().getInt("auth.max-attempts", 5));
        if (state[0] >= max) {
            int lockout = Math.max(1, plugin.getConfig().getInt("auth.lockout-seconds", 300));
            state[1] = System.currentTimeMillis() + lockout * 1000L;
            state[0] = 0;
            player.kickPlayer(messages.get("authLockedKick",
                    "seconds", String.valueOf(lockout)));
            return true;
        }
        player.sendMessage(messages.get("authWrong",
                "left", String.valueOf(max - state[0])));
        return false;
    }

    private void checkTimeouts() {
        if (!isEnabled()) {
            return;
        }
        int timeout = plugin.getConfig().getInt("auth.timeout-seconds", 60);
        if (timeout <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Long> entry : new HashMap<UUID, Long>(joinTimes).entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || authenticated.contains(entry.getKey())) {
                joinTimes.remove(entry.getKey());
            } else if (now - entry.getValue() > timeout * 1000L) {
                joinTimes.remove(entry.getKey());
                player.kickPlayer(messages.get("authTimeoutKick"));
            }
        }
    }

    // ---- join / quit ------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!isEnabled()) {
            return;
        }
        final Player player = event.getPlayer();
        long locked = lockRemainingSeconds(player.getName());
        if (locked > 0) {
            player.kickPlayer(messages.get("authLockedKick",
                    "seconds", String.valueOf(locked)));
            return;
        }
        if (isRegistered(player.getName()) && hasValidSession(player)) {
            markAuthenticated(player);
            player.sendMessage(messages.get("authSessionRestored"));
            return;
        }
        joinTimes.put(player.getUniqueId(), System.currentTimeMillis());
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline() && !authenticated.contains(player.getUniqueId())) {
                    prompt(player);
                }
            }
        }, 10L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        authenticated.remove(uuid);
        pending.remove(uuid);
        joinTimes.remove(uuid);
        suppressReopen.remove(uuid);
    }

    /** Shows the right registration/login prompt for this player. */
    private void prompt(Player player) {
        if (!isRegistered(player.getName())) {
            String method = method();
            if ("ask".equals(method)) {
                player.sendMessage(messages.get("authChoosePrompt"));
                openChooseGui(player);
            } else if ("visual".equals(method)) {
                player.sendMessage(messages.get("authRegisterVisualPrompt",
                        "length", String.valueOf(visualLength())));
                openVisualGui(player, PendingMode.REGISTER_VISUAL);
            } else {
                player.sendMessage(messages.get("authRegisterPrompt"));
            }
        } else if ("visual".equals(accountMethod(player.getName()))) {
            player.sendMessage(messages.get("authLoginVisualPrompt"));
            openVisualGui(player, PendingMode.LOGIN_VISUAL);
        } else {
            player.sendMessage(messages.get("authLoginPrompt"));
        }
    }

    // ---- GUI --------------------------------------------------------------

    private void openChooseGui(Player player) {
        Pending state = new Pending();
        state.mode = PendingMode.CHOOSE_REGISTER;
        pending.put(player.getUniqueId(), state);
        Gui.MagmaGui holder = new Gui.MagmaGui("auth-choose");
        Inventory inv = Gui.create(holder, 27, messages.get("authChooseTitle"));
        inv.setItem(11, Gui.item("BOOK", messages.get("authChooseNormal"),
                messages.get("authChooseNormalLore")));
        holder.setAction(11, "choose-normal");
        inv.setItem(15, Gui.item("DIAMOND", messages.get("authChooseVisual"),
                messages.get("authChooseVisualLore",
                        "length", String.valueOf(visualLength()))));
        holder.setAction(15, "choose-visual");
        inv.setItem(22, Gui.item("PAPER", messages.get("authChooseInfo"),
                messages.get("authChooseInfoLore")));
        Gui.fill(inv);
        Gui.open(player, inv);
    }

    private void openVisualGui(Player player, PendingMode mode) {
        Pending state = pending.get(player.getUniqueId());
        if (state == null || state.mode != mode) {
            state = new Pending();
            state.mode = mode;
            pending.put(player.getUniqueId(), state);
        }
        renderVisualGui(player, state);
    }

    private void renderVisualGui(Player player, Pending state) {
        boolean confirming = state.firstSequence != null;
        String title;
        switch (state.mode) {
            case REGISTER_VISUAL:
                title = messages.get(confirming ? "authVisualConfirmTitle" : "authVisualRegisterTitle");
                break;
            case CHANGE_VISUAL:
                title = messages.get(confirming ? "authVisualConfirmTitle" : "authVisualChangeTitle");
                break;
            case UNREGISTER_VISUAL:
                title = messages.get("authVisualUnregisterTitle");
                break;
            default:
                title = messages.get("authVisualLoginTitle");
                break;
        }
        Gui.MagmaGui holder = new Gui.MagmaGui("auth-visual");
        Inventory inv = Gui.create(holder, 54, title);
        int length = visualLength();
        for (int i = 0; i < length; i++) {
            boolean filled = i < state.sequence.size();
            inv.setItem(4 - length / 2 + i, Gui.item(filled ? "GOLD_INGOT" : "GLASS_PANE",
                    messages.get("authVisualProgress",
                            "done", String.valueOf(state.sequence.size()),
                            "length", String.valueOf(length))));
        }
        for (int i = 0; i < PALETTE.length; i++) {
            int slot = 18 + i + (i >= 6 ? 3 : 0);
            inv.setItem(slot, Gui.item(PALETTE[i],
                    messages.get("authVisualItem", "item", pretty(PALETTE[i]))));
            holder.setAction(slot, "item:" + PALETTE[i]);
        }
        inv.setItem(36, Gui.item("ARROW", messages.get("guiBack")));
        holder.setAction(36, "back");
        inv.setItem(40, Gui.item("BARRIER", messages.get("authVisualClear")));
        holder.setAction(40, "clear");
        inv.setItem(44, Gui.item("PAPER", messages.get("authVisualInfo"),
                messages.get("authVisualInfoLore", "length", String.valueOf(length))));
        Gui.fill(inv);
        Gui.open(player, inv);
    }

    private String pretty(String material) {
        return material.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private void closeQuietly(Player player) {
        suppressReopen.add(player.getUniqueId());
        player.closeInventory();
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!Gui.isOurs(event.getInventory())) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        if (event.getRawSlot() < 0 || event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        Gui.MagmaGui holder = Gui.holderOf(event.getInventory());
        String action = holder == null ? null : holder.actionAt(event.getRawSlot());
        if (action == null) {
            return;
        }
        if ("auth-choose".equals(holder.kind())) {
            handleChoose(player, action);
        } else if ("auth-visual".equals(holder.kind())) {
            handleVisualClick(player, action);
        }
    }

    @EventHandler
    public void onGuiDrag(InventoryDragEvent event) {
        if (Gui.isOurs(event.getInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onGuiClose(InventoryCloseEvent event) {
        if (!isEnabled() || !(event.getPlayer() instanceof Player)) {
            return;
        }
        final Player player = (Player) event.getPlayer();
        if (suppressReopen.remove(player.getUniqueId())
                || authenticated.contains(player.getUniqueId())) {
            return;
        }
        Pending state = pending.get(player.getUniqueId());
        if (state == null || state.mode == PendingMode.CHANGE_VISUAL
                || state.mode == PendingMode.UNREGISTER_VISUAL) {
            return;
        }
        // Unauthenticated players must finish auth: reopen the prompt.
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline() && !authenticated.contains(player.getUniqueId())
                        && !Gui.isOurs(player.getOpenInventory().getTopInventory())) {
                    prompt(player);
                }
            }
        }, 2L);
    }

    private void handleChoose(Player player, String action) {
        if ("choose-normal".equals(action)) {
            pending.remove(player.getUniqueId());
            closeQuietly(player);
            player.sendMessage(messages.get("authRegisterPrompt"));
            player.sendMessage(messages.get("authPasswordInChatWarning"));
        } else if ("choose-visual".equals(action)) {
            player.sendMessage(messages.get("authRegisterVisualPrompt",
                    "length", String.valueOf(visualLength())));
            openVisualGui(player, PendingMode.REGISTER_VISUAL);
        }
    }

    private void handleVisualClick(Player player, String action) {
        Pending state = pending.get(player.getUniqueId());
        if (state == null) {
            closeQuietly(player);
            return;
        }
        if ("clear".equals(action)) {
            state.sequence.clear();
            renderVisualGui(player, state);
            return;
        }
        if ("back".equals(action)) {
            if (!state.sequence.isEmpty()) {
                state.sequence.remove(state.sequence.size() - 1);
                renderVisualGui(player, state);
            } else if (state.mode == PendingMode.REGISTER_VISUAL && "ask".equals(method())) {
                state.firstSequence = null;
                openChooseGui(player);
            } else {
                renderVisualGui(player, state);
            }
            return;
        }
        if (!action.startsWith("item:")) {
            return;
        }
        state.sequence.add(action.substring("item:".length()));
        if (state.sequence.size() < visualLength()) {
            renderVisualGui(player, state);
            return;
        }
        String secret = joinSequence(state.sequence);
        switch (state.mode) {
            case LOGIN_VISUAL:
                state.sequence.clear();
                if (verify(player, secret)) {
                    succeed(player, "authLoginSuccess");
                } else if (!recordFailure(player)) {
                    renderVisualGui(player, state);
                }
                break;
            case UNREGISTER_VISUAL:
                state.sequence.clear();
                if (verify(player, secret)) {
                    deleteAccount(player);
                } else if (!recordFailure(player)) {
                    renderVisualGui(player, state);
                }
                break;
            case REGISTER_VISUAL:
            case CHANGE_VISUAL:
                if (state.firstSequence == null) {
                    state.firstSequence = new ArrayList<String>(state.sequence);
                    state.sequence.clear();
                    player.sendMessage(messages.get("authVisualRepeat"));
                    renderVisualGui(player, state);
                } else if (joinSequence(state.firstSequence).equals(secret)) {
                    boolean registering = state.mode == PendingMode.REGISTER_VISUAL;
                    createAccount(player, "visual", secret);
                    if (registering) {
                        succeed(player, "authRegisterSuccess");
                    } else {
                        pending.remove(player.getUniqueId());
                        closeQuietly(player);
                        player.sendMessage(messages.get("authPasswordChanged"));
                    }
                } else {
                    state.firstSequence = null;
                    state.sequence.clear();
                    player.sendMessage(messages.get("authVisualMismatch"));
                    renderVisualGui(player, state);
                }
                break;
            default:
                break;
        }
    }

    private String joinSequence(List<String> sequence) {
        StringBuilder builder = new StringBuilder("visual:");
        for (String item : sequence) {
            builder.append(item).append('.');
        }
        return builder.toString();
    }

    private void succeed(Player player, String messageKey) {
        markAuthenticated(player);
        closeQuietly(player);
        player.sendMessage(messages.get(messageKey));
    }

    private void deleteAccount(Player player) {
        accounts.set(key(player), null);
        save();
        sessions.remove(player.getName().toLowerCase(Locale.ROOT));
        pending.remove(player.getUniqueId());
        authenticated.remove(player.getUniqueId());
        player.kickPlayer(messages.get("authUnregisteredKick"));
    }

    // ---- commands ---------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        if ("authreset".equals(name)) {
            return authReset(sender, args);
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.get("playersOnly"));
            return true;
        }
        Player player = (Player) sender;
        if (!isEnabled()) {
            player.sendMessage(messages.get("moduleDisabled", "module", "auth"));
            return true;
        }
        if (!player.hasPermission("magmaeconomy." + name)) {
            player.sendMessage(messages.get("noPerms"));
            return true;
        }
        switch (name) {
            case "register":
                return register(player, args);
            case "login":
                return login(player, args);
            case "changepassword":
                return changePassword(player, args);
            case "unregister":
                return unregister(player, args);
            default:
                return false;
        }
    }

    private boolean register(Player player, String[] args) {
        if (authenticated.contains(player.getUniqueId())) {
            player.sendMessage(messages.get("authAlreadyLoggedIn"));
            return true;
        }
        if (isRegistered(player.getName())) {
            player.sendMessage(messages.get("authAlreadyRegistered"));
            return true;
        }
        if ("visual".equals(method()) && args.length == 0) {
            openVisualGui(player, PendingMode.REGISTER_VISUAL);
            return true;
        }
        if (args.length == 0 && "ask".equals(method())) {
            openChooseGui(player);
            return true;
        }
        if (args.length != 2) {
            player.sendMessage(messages.get("usage", "usage", "/register <password> <password>"));
            return true;
        }
        if (!validPassword(player, args[0], args[1])) {
            return true;
        }
        createAccount(player, "normal", args[0]);
        succeed(player, "authRegisterSuccess");
        return true;
    }

    private boolean login(Player player, String[] args) {
        if (authenticated.contains(player.getUniqueId())) {
            player.sendMessage(messages.get("authAlreadyLoggedIn"));
            return true;
        }
        if (!isRegistered(player.getName())) {
            player.sendMessage(messages.get("authNotRegistered"));
            prompt(player);
            return true;
        }
        long locked = lockRemainingSeconds(player.getName());
        if (locked > 0) {
            player.sendMessage(messages.get("authLocked", "seconds", String.valueOf(locked)));
            return true;
        }
        if ("visual".equals(accountMethod(player.getName()))) {
            openVisualGui(player, PendingMode.LOGIN_VISUAL);
            return true;
        }
        if (args.length != 1) {
            player.sendMessage(messages.get("usage", "usage", "/login <password>"));
            return true;
        }
        if (verify(player, args[0])) {
            succeed(player, "authLoginSuccess");
        } else {
            recordFailure(player);
        }
        return true;
    }

    private boolean changePassword(Player player, String[] args) {
        if (!authenticated.contains(player.getUniqueId())) {
            player.sendMessage(messages.get("authMustLoginFirst"));
            return true;
        }
        String current = accountMethod(player.getName());
        if (args.length == 1 && "visual".equalsIgnoreCase(args[0])) {
            openVisualGui(player, PendingMode.CHANGE_VISUAL);
            return true;
        }
        if (args.length == 3 && "normal".equalsIgnoreCase(args[0])) {
            // Switch to a typed password while authenticated.
            if (!validPassword(player, args[1], args[2])) {
                return true;
            }
            createAccount(player, "normal", args[1]);
            player.sendMessage(messages.get("authPasswordChanged"));
            return true;
        }
        if ("visual".equals(current)) {
            if (args.length == 0) {
                openVisualGui(player, PendingMode.CHANGE_VISUAL);
            } else {
                player.sendMessage(messages.get("usage",
                        "usage", "/changepassword [visual|normal <new> <new>]"));
            }
            return true;
        }
        if (args.length != 3) {
            player.sendMessage(messages.get("usage",
                    "usage", "/changepassword <old> <new> <new>"));
            return true;
        }
        if (!verify(player, args[0])) {
            recordFailure(player);
            return true;
        }
        if (!validPassword(player, args[1], args[2])) {
            return true;
        }
        createAccount(player, "normal", args[1]);
        player.sendMessage(messages.get("authPasswordChanged"));
        return true;
    }

    private boolean unregister(Player player, String[] args) {
        if (!authenticated.contains(player.getUniqueId())) {
            player.sendMessage(messages.get("authMustLoginFirst"));
            return true;
        }
        if ("visual".equals(accountMethod(player.getName()))) {
            openVisualGui(player, PendingMode.UNREGISTER_VISUAL);
            return true;
        }
        if (args.length != 1) {
            player.sendMessage(messages.get("usage", "usage", "/unregister <password>"));
            return true;
        }
        if (!verify(player, args[0])) {
            recordFailure(player);
            return true;
        }
        deleteAccount(player);
        return true;
    }

    private boolean authReset(CommandSender sender, String[] args) {
        if (sender instanceof Player
                && !sender.hasPermission("magmaeconomy.auth.admin")) {
            sender.sendMessage(messages.get("noPerms"));
            return true;
        }
        if (args.length != 1) {
            sender.sendMessage(messages.get("usage", "usage", "/authreset <player>"));
            return true;
        }
        if (!isRegistered(args[0])) {
            sender.sendMessage(messages.get("authNotRegistered"));
            return true;
        }
        accounts.set(key(args[0]), null);
        save();
        sessions.remove(args[0].toLowerCase(Locale.ROOT));
        attempts.remove(args[0].toLowerCase(Locale.ROOT));
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target != null) {
            authenticated.remove(target.getUniqueId());
            target.kickPlayer(messages.get("authResetKick"));
        }
        sender.sendMessage(messages.get("authResetDone", "target", args[0]));
        return true;
    }

    private boolean validPassword(Player player, String password, String confirm) {
        int min = Math.max(1, plugin.getConfig().getInt("auth.min-password-length", 6));
        if (password.length() < min) {
            player.sendMessage(messages.get("authPasswordTooShort",
                    "length", String.valueOf(min)));
            return false;
        }
        if (!password.equals(confirm)) {
            player.sendMessage(messages.get("authPasswordMismatch"));
            return false;
        }
        return true;
    }

    // ---- blocking unauthenticated players ---------------------------------

    private boolean blocked(Player player) {
        return isEnabled() && !authenticated.contains(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!blocked(event.getPlayer()) || event.getTo() == null) {
            return;
        }
        if (event.getFrom().getX() != event.getTo().getX()
                || event.getFrom().getY() != event.getTo().getY()
                || event.getFrom().getZ() != event.getTo().getZ()) {
            org.bukkit.Location to = event.getFrom().clone();
            to.setYaw(event.getTo().getYaw());
            to.setPitch(event.getTo().getPitch());
            event.setTo(to);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(messages.get("authMustLoginFirst"));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        if (!blocked(event.getPlayer())) {
            return;
        }
        String message = event.getMessage().toLowerCase(Locale.ROOT);
        if (message.startsWith("/login") || message.startsWith("/l ")
                || message.equals("/l") || message.startsWith("/register")
                || message.startsWith("/reg ") || message.equals("/reg")) {
            return;
        }
        event.setCancelled(true);
        event.getPlayer().sendMessage(messages.get("authMustLoginFirst"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player && blocked((Player) event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player && blocked((Player) event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player && blocked((Player) event.getDamager())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player
                && blocked((Player) event.getWhoClicked())
                && !Gui.isOurs(event.getInventory())) {
            event.setCancelled(true);
        }
    }
}
