# MagmaEconomy

**The economic bridge between Pixelmon and Vault** — for legacy hybrid
servers (Magma / Mohist, Minecraft **1.12.2 – 1.16.5**).

MagmaEconomy is a complete economy plugin *and* a bridge: it keeps its own
balances, exposes them to every Vault-compatible plugin, and lets players
move money back and forth between the Vault economy and their Pixelmon
bank account (PokeMoney) with `/deposit` and `/withdraw`. Items — vanilla
or mod items — can be converted to money and back with `/convert`.

On SpigotMC the original release reached **972 downloads** and a **5/5**
rating, as (in the author's words) *"the only economic bridge between
Pixelmon and Vault"*.

## How the bridge works (the trick)

Hybrid servers run Forge mods and Bukkit plugins side by side, but the two
worlds barely talk: Pixelmon keeps its own money, Vault plugins keep
theirs, and mod items cannot even be created through the Bukkit API.

The author's solution, kept in this version, is deliberately pragmatic:
where the API has no door, use the console. Converting money back into a
mod item is done by dispatching the same `give` command an admin would
type, hidden inside the plugin, so the item appears exactly as the mod
expects it. The Pixelmon bank account is reached through Pixelmon's own
economy API (`moneyManager.getBankAccount(...)`, `getMoney()`,
`changeMoney(...)`) — in this version via reflection, so the project
compiles without the Pixelmon jar (which is not published to any public
Maven repository and cannot be redistributed).

## Commands

| Command | Permission | What it does |
|---|---|---|
| `/balance [player]` | `magmaeconomy.balance` (+ `.balance.others`) | See your or another player's balance |
| `/pay <money> <player>` | `magmaeconomy.pay` | Pay another player |
| `/convert` | `magmaeconomy.convert` | Convert the item in your main hand into money |
| `/convert <money>` | `magmaeconomy.convert` | Buy the configured item with money (max one stack) |
| `/deposit <money>` | `magmaeconomy.deposit` | PokeMoney → Vault money |
| `/withdraw <money>` | `magmaeconomy.withdraw` | Vault money → PokeMoney |
| `/setbalance <money> [player]` | `magmaeconomy.setbalance` | Set a balance (admin) |
| `/adminpay <money> [player]` | `magmaeconomy.adminpay` | Give money (admin) |
| `/admintake <money> [player]` | `magmaeconomy.admintake` | Take money (admin) |
| `/magma` | `magmaeconomy.magma` | Hub GUI (wallet, bank, help) |
| `/bank` | `magmaeconomy.bank` | Bank & loans GUI |
| `/bank deposit\|withdraw\|loan\|repay <amount\|all>` | `magmaeconomy.bank` | Text form of the bank GUI |
| `/register`, `/login` | `magmaeconomy.register` / `.login` | Auth module (off by default) |
| `/changepassword`, `/unregister` | `magmaeconomy.changepassword` / `.unregister` | Change/delete your auth account |
| `/authreset <player>` | `magmaeconomy.auth.admin` | Delete a player's auth account (admin) |

Aliases: `/bal`, `/change`, `/setbal`, `/apay`, `/atake`, `/dep`, `/wit`.

## Installation

1. Use a **legacy hybrid server** (Magma/Mohist) on Minecraft 1.12.2 or
   1.16.5, with **Pixelmon** installed. **Vault** is optional but
   recommended: without it the economy and bridge still work, other
   plugins just cannot see the balances.
2. Drop `MagmaEconomy-1.6.0-beta.jar` into `plugins/` and restart.
3. Edit `plugins/MagmaEconomy/config.yml` (starting balance, conversion
   prices, language `en`/`it`) and restart or reload.
4. Balances live in `plugins/MagmaEconomy/data.yml`, keyed by UUID
   (old name-keyed entries from 1.4.x are migrated automatically).
   Every balance change is appended to `transactions.log` for auditing
   (disable with `transaction-log.enabled: false`).

## Building

```bash
mvn package
```

Requires JDK 8+ and Maven. Spigot-API and VaultAPI are `provided`
dependencies; Pixelmon is accessed reflectively at runtime, so no
Pixelmon jar is needed to compile.

## Honest limitations

- **Legacy versions only.** Modern Pixelmon (1.20+, NeoForge) does not
  support hybrid servers — the Pixelmon team states Arclight is not
  compatible with Pixelmon 9.2.4+ — so this bridge cannot work there.
  It remains useful for the many 1.12.2/1.16.5 servers still running.
- **Not live-tested.** This beta was prepared without a running
  Pixelmon server; treat the first install as a test build and report
  issues. Compile- and logic-tested only.
- Vault's own bank API is still not exposed (the bank here is the
  plugin's own module, reached via `/bank`); Vault bank methods return
  FAILURE, as before.
- Balances are stored in a flat YAML file, fine for small servers.

## Modules (1.6.0-beta)

Every module switches on/off independently in `config.yml` under
`modules.*`:

- **economy** (default on): balances, `/pay`, `/convert`, the Pixelmon
  bridge and the Vault provider. Turning it off also disables bank and
  loans (they move wallet money); authentication keeps working alone.
- **bank** (default on): a separate bank balance (`bank.yml`) with a
  chest GUI (`/bank`, hub at `/magma`) and text commands. Deposit and
  withdraw preset amounts or everything, in both directions between
  wallet and bank.
- **loans** (default on): one active loan at a time, min/max and a flat
  interest percentage in config. Interest is applied **once** when the
  loan is taken and shown before you confirm (borrow 1000 at 10%, repay
  1100 total — no compounding, no daily accrual). Repay in parts or all
  at once, from the GUI or `/bank repay`. Loans keep working if the bank
  module is off.
- **auth** (**default off**, on purpose: upgrading must never lock
  existing players out): register/login protection that also works on
  offline-mode servers. With `auth.method: ask` (default) each new player
  chooses in a GUI between a **typed password** and a **visual
  combination** — clicking 5–6 items in sequence in a chest GUI, with a
  repeat-to-confirm step and a progress bar that never reveals the
  items. `normal`/`visual` force one method. Until logged in, players
  cannot move, chat, use other commands, interact, fight, drop or pick
  up items; a login timeout kicks, repeated failures lock the name
  temporarily, and an optional same-IP session can skip re-login.
  `/changepassword` also switches method, `/unregister` deletes the
  account, `/authreset <player>` is the admin reset. Secrets are stored
  only as PBKDF2-SHA256 hashes with per-account salts in `accounts.yml`.

Honest auth limits: a 6-click combination over 12 items has about
12^6 ≈ 3 million possibilities — fine against casual guessing with the
lockout, weaker than a good typed password; typed passwords typed in
chat **appear in server logs** (the plugin warns players, and they must
never reuse a password from elsewhere); there is no self-service
password recovery — an admin resets the account with `/authreset`.

Existing servers: new config keys fall back to the defaults above even
if your old `config.yml` does not list them yet; copy the new sections
from the bundled config to customise them.

## The author's story

MagmaEconomy was written by **Erposse90 (Paolo)**, a self-taught
programmer who ran a Pixelmon server and needed its economy to talk to
Vault. He adapted a basic economy-plugin tutorial, worked out how Vault
hooked into commands, and bent the pieces until the mod's money and the
plugin's money stayed in step — even inventing a physical coin from a
useless Pixelmon item so players could hold their money. His own server
stayed small. The related plugins are
[MagmaPgT (Pixelmon Global Trading)](https://www.spigotmc.org/resources/authors/erposse90.887936/)
(568 downloads) and ConvertItems (143 downloads), the conversion piece
extracted as a standalone plugin for a wider audience.

This line finishes the author's own stated intentions for the
unfinished 1.5 beta he shared: the translatable messages system, cleaner
code, and a build anyone can run. Free to use and modify for free
distribution, as the author originally asked.

---

## Italiano

**MagmaEconomy** è un plugin di economia e un ponte tra l'economia di
Pixelmon e Vault, per server ibridi legacy (Magma/Mohist, Minecraft
1.12.2 – 1.16.5). Tiene i saldi dei giocatori, li espone a tutti i plugin
compatibili con Vault e permette di spostare denaro tra conto Vault e
conto Pixelmon (PokeMoney) con `/deposit` e `/withdraw`; con `/convert`
gli oggetti (vanilla o delle mod) si convertono in denaro e viceversa.

Il trucco originale dell'autore: dove l'API Bukkit non arriva (creare
oggetti di una mod), il plugin esegue in console, nascosto, lo stesso
comando `give` che userebbe un admin. Il conto Pixelmon viene raggiunto
tramite la sua API economica, in questa versione via reflection, così il
progetto compila senza il jar di Pixelmon.

Installazione: server ibrido legacy con Pixelmon (Vault consigliato),
jar in `plugins/`, configurazione in `config.yml` (saldo iniziale, prezzi
di conversione, lingua `en`/`it` — messaggi in `messages_it.yml`).
Limiti onesti: solo versioni vecchie (Pixelmon moderno su NeoForge non
supporta i server ibridi) e questa beta non è stata provata dal vivo su
un server Pixelmon.

Moduli attivabili/disattivabili uno per uno da `config.yml`
(`modules.*`): **economia**, **banca** con GUI a ceste (`/bank`, hub
`/magma`), **prestiti** (uno alla volta, interesse fisso applicato una
volta e mostrato prima di confermare) e **autenticazione** —
registrazione/login anche per server offline-mode, con scelta in GUI
tra password scritta e **combinazione visiva di 5–6 oggetti** cliccati
in sequenza. L'autenticazione è **disattivata di default**, così
aggiornare il server non blocca fuori i giocatori esistenti; le
password/combinazioni sono salvate solo come hash PBKDF2 in
`accounts.yml`. Limiti onesti: la combinazione visiva è più debole di
una buona password scritta, le password scritte in chat compaiono nei
log del server e non c'è recupero password fai-da-te (reset admin con
`/authreset`).

Autore: **Erposse90 (Paolo)**, programmatore autodidatta; su SpigotMC
MagmaEconomy ha raggiunto 972 download con valutazione 5/5.
