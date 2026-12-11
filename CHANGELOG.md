# Changelog

## 1.6.0-beta

The author's modular direction, implemented: toggleable modules, bank,
loans and authentication with chest GUIs.

### Added
- Module toggles in config (`modules.economy/bank/loans/auth.enabled`).
  Auth defaults OFF so upgrading never locks existing players out;
  bank/loans default on and degrade gracefully (loans work without
  bank; both need the economy wallet).
- Authentication module (also for offline-mode servers): register/login
  tied to name+UUID in `accounts.yml`, PBKDF2-SHA256 hashes with random
  salts, never plain text. `auth.method: ask|normal|visual` — with
  `ask`, new players choose in a GUI between a typed password and a
  visual combination of 5–6 item clicks (repeat-to-confirm, progress
  bar that hides the sequence). Login timeout kick, max attempts with
  temporary lockout, optional same-IP session. Unauthenticated players
  cannot move/chat/use other commands/interact/fight/drop/pick up.
  `/changepassword` (also switches method), `/unregister`,
  `/authreset <player>` admin reset.
- Bank module: separate persisted bank balance (`bank.yml`), chest GUI
  with preset/all deposit & withdraw buttons, text commands
  `/bank deposit|withdraw|loan|repay|balance`, `/magma` hub GUI.
- Loans: one active at a time, configurable min/max and flat interest
  applied once and shown up front, partial or full repayment, GUI +
  commands, transaction-log entries for every movement.
- GUI plumbing with dedicated InventoryHolder, click/drag protection,
  EN/IT titles and lore; legacy-safe materials (1.12.2 and 1.16.5).
- Amount validation everywhere (positive, finite, capped, cents).

### Known limitations
- Legacy hybrid servers only (1.12.2–1.16.5); modern Pixelmon/NeoForge
  does not support hybrids.
- Not live-tested on a running Pixelmon server yet; compile- and
  logic-tested only.
- Visual combinations are weaker than good typed passwords; typed
  passwords appear in server logs; no self-service password recovery.

## 1.5.0-beta (unreleased, local preparation)

Cleanup of the author's unfinished 1.5 beta, same commands, permissions
and config keys as 1.4.1.

### Added
- Finished messages system: `messages_en.yml` / `messages_it.yml`,
  selectable with `language:` in config.yml, editable by admins.
- Transaction register: every balance change appended to
  `transactions.log` (configurable).
- Update check against SpigotMC at startup (configurable, log-only).
- Maven build (`pom.xml`): Spigot-API and VaultAPI as `provided`
  dependencies; Pixelmon accessed reflectively, so the project compiles
  without the Pixelmon jar.
- Permissions declared in plugin.yml with sensible defaults.
- Balances keyed by UUID, with automatic migration of legacy
  name-keyed entries.

### Fixed
- Infinite recursion in Vault `createPlayerAccount(OfflinePlayer)` and
  `hasAccount(...)` (stack overflow for Vault plugins using them).
- Vault `has(...)` always returned false.
- Vault withdraw silently zeroed short balances and reported SUCCESS;
  now reports FAILURE and changes nothing.
- Vault `getBanks()` threw ClassCastException; bank methods returned
  null in places.
- Negative amounts accepted (e.g. `/pay -100` stole from the target).
- `/pay` without a target crashed; console senders crashed on a blind
  `(Player)` cast; offline targets caused NullPointerExceptions.
- `/setbalance` printed "Wrong arguments!" even after succeeding.
- Pixelmon bridge object was constructed for every command, breaking
  commands on servers without Pixelmon.
- `plugin.yml` declared `softdepend` twice (only one was honoured).
- `printStackTrace()` error handling replaced with proper logging.
- `/convert` money→item maths simplified to one capped floor division;
  configured item id validated before reaching the console command.

### Changed
- Code reorganised into one package
  (`io.github.erposse90.magmaeconomy`) with shared command helpers
  instead of eight copies of the same argument parsing.
- Config file commented; currency names configurable.

### Known limitations
- Legacy hybrid servers only (1.12.2–1.16.5); modern Pixelmon/NeoForge
  does not support hybrids.
- Not live-tested on a running Pixelmon server yet.
