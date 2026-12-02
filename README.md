# INFINITE

An incremental generator game for **Paper 26.2** (Java 25): buy generators, grow exponential income, automate, and climb through three reset layers — **Prestige** (Energy Cores), **Ascension** (Quantum Shards) and **Singularity** (Cosmic Essence).

## Build

```bash
./gradlew build        # needs JDK 25; runs all unit tests
```
Output: `build/libs/INFINITE-1.0.0.jar`. Drop it into `plugins/`. HikariCP, SQLite and the MySQL driver are fetched by Paper's library loader on first start (listed in `plugin.yml`), so the jar itself stays small.

## The hub

Players spawn in a shared **void-world hub** (`world:` in `config.yml`). Everyone stands in the same build, but progress is personal:

- **10 generator pads** (front row, then a raised back row). Your machine on each pad is a client-side build that only you see, and it grows taller with every level (every 25 owned). Above it is a hologram only you see, showing owned count, $/s, progress to the next ×2 and the next price. **Right-click** to buy in your buy mode, **left-click** to buy 1, **sneak + right-click** to change the buy mode (x1/x10/x100/MAX).
- **Stations**: Collector (storage bar; click to collect), Upgrades, Prestige Altar (pending cores; click twice to confirm, sneak-click for all layers), Research Lab, and Automation (on/off status of each feature).
- **Your empire board** on the back wall shows cash, income, multiplier, currencies and your next goal. A shared **Top Earners** hologram stands near spawn.
- The hub is protected: no breaking, placing, damage or hunger, and falling into the void returns you to spawn. Admins in creative mode can edit the build.

Menus are only used for long lists (upgrade, research and quantum shops, automation settings, layers).

## Gameplay loop

1. Start with one Basic Generator ($1/s). Production fills **storage** (120s of income by default) — collect it from the menu, or unlock **Auto Collect**.
2. Buy generators (x1 / x10 / x100 / MAX; the last two are unlocked by upgrades). Every 25 owned of a type doubles its output.
3. Cash **upgrades** (production, economy, automation) reset on Prestige.
4. **Prestige** at $10B lifetime: earn Energy Cores = `floor(sqrt(earnings / 1e10)) − already claimed`. Each *unspent* core is +2% production, so spending them in the **Energy Shop** is a real trade-off.
5. After the first Prestige, **Research Points** accrue (rate grows with log10 of income) for a 4-branch research tree: Industrial, Economic, Automation, Quantum.
6. **Ascension** resets cores for Quantum Shards. Quantum upgrades add new mechanics: generator *synergy* chains, *momentum* (production grows with run length), generator *retention*, *prestige echo* (passively claims pending cores), keeping whole upgrade trees.
7. **Singularity** awards Cosmic Essence for **Cosmic Generators**: tier 1 makes Dark Matter, tier N builds tier N−1. Dark Matter powers the **Dimensional Multiplier** `(1 + log10(1 + DM)) ^ exponent`. Reality upgrades buff all of it.
8. **Overclock**: a temporary production surge with a cooldown. **Admin events** give a global multiplier for a set time.

## Commands

| Command | Permission |
|---|---|
| `/infinite` (`/inf`) `[menu\|generators\|upgrades\|prestige\|research\|automation\|stats\|achievements\|leaderboard\|collect\|overclock\|hud\|help]` | `infinite.play` (default: everyone) |
| `/infinite admin give\|set <player> <currency> <amount>` | `infinite.admin` (default: op) |
| `/infinite admin reset <player>` (run twice within 10s to confirm) | `infinite.admin` |
| `/infinite admin debug <player>` · `reload` · `event <mult> <minutes>` · `event stop` · `selftest` | `infinite.admin` |

Currencies: `cash, energy_cores, research_points, quantum_shards, cosmic_essence, dark_matter`. Amounts accept `1500`, `1.5M`, `3Qa` or `1e30`. Give/set works for offline players too.

`selftest` checks every configured icon against the live server's item registry, runs a gameplay smoke test and round-trips a temporary profile through the database.

## Configuration

| File | Contents |
|---|---|
| `config.yml` | database, tick rate, storage, core bonus, overclock, bulk-buy unlocks, offline rules, number format, HUD lines, menu item, GUI theme |
| `generators.yml` | generators (cost, growth, production, milestones, unlock), cosmic generators, dimension exponent |
| `upgrades.yml` | cash upgrades |
| `prestige.yml` | reset layers (formula, resets, keeps), Energy Shop, Quantum and Reality upgrades |
| `research.yml` | RP generation, branches, research nodes |
| `automation.yml` | automation features, unlock conditions, intervals, options |
| `achievements.yml` | 62 achievements + 12 production milestones |
| `messages.yml` | every player-facing message (MiniMessage) |

`/infinite admin reload` reloads everything atomically; if any file is invalid, **all** errors are listed and the old content stays active.

### Upgrade / research node format
```yaml
my_upgrade:
  name: '<#5CFF9D>Name'
  description: ['line']
  icon: EMERALD
  cost: 1000              # base cost
  cost-growth: 2.5
  cost-mode: EXPONENTIAL  # EXPONENTIAL base*g^lvl | POLYNOMIAL base*(lvl+1)^g | SUPEREXPONENTIAL base*g^(lvl^2)
  max-level: 10           # 0 = unlimited
  currency: CASH          # optional, defaults per tree
  effects: ['production.global MULT 1.5', 'storage.seconds ADD 60', 'unlock.bulk_max FLAG']
  requires: ['other_upgrade:3']
  unlock: 'prestige_count >= 1 & gen:steam >= 10'
```

**Effect stats:** `production.global`, `production.generators`, `production.gen.<id>`, `cost.generators`, `cost.gen.<id>`, `cost.<tree>`, `collect.bonus`, `cash.rewards`, `storage.seconds`, `offline.hours`, `offline.efficiency`, `prestige.core_bonus`, `gain.<layer>`, `research.speed`, `automation.speed`, `quantum.synergy`, `quantum.momentum`, `quantum.echo`, `retain.generators`, `overclock.power|duration|cooldown_reduction`, `cosmic.production`, `cost.cosmic`, `dimension.exponent`, and flags such as `unlock.bulk_100`, `unlock.bulk_max`, `unlock.auto_collect`, `unlock.auto_buy`, `unlock.auto_upgrade`, `unlock.smart_buy`, `unlock.auto_prestige`, `unlock.overclock`, `keep.tree.<tree>`.

**Requirement keys:** `cash`, `income`, `lifetime`, `generators`, `purchases`, `upgrades`, `achievements`, `playtime`, `cores`, `shards`, `essence`, `research_points`, `dark_matter`, `prestige_count`, `ascension_count`, `singularity_count`, `research_completed`, `gen:<id>`, `upgrade:<id>`, `flag:<stat>`, `counter:<name>`, `cosmic:<id>`, `achievement:<id>`, `research_branch:<branch>`. Combine with `&`.

### Reset layers
`reward = floor(coefficient × (metric / divisor) ^ exponent × gain) − claimed`. Metric and claimed are persistent counters, so rewards follow lifetime progress and can never be paid twice. `resets:` accepts `cash`, `uncollected`, `generators`, `run`, `overclock`, `cosmic`, `tree:<tree>`, `currency:<CURRENCY>`, `counter:<name>`. A new layer can be added purely in YAML.

## Architecture

```
com.infinite
├── Infinite                 plugin bootstrap, single game-loop task, reload
├── engine/                  ALL game rules, no Bukkit types (unit tested)
│   ├── Economy              pricing (closed-form bulk cost, exact max-affordable), production, layers, offline
│   ├── GameEngine           purchases, production tick, resets, cosmic chain, offline, achievements
│   ├── AutomationLogic      auto buy / smart buy / auto upgrade / auto prestige decisions
│   └── StatSheet            aggregated additive + multiplicative modifiers per player
├── model/  config/          immutable definitions parsed from YAML (GameContent swapped atomically)
├── data/                    PlayerData, JSON codec (validating), Database (Hikari, MySQL/SQLite, migrations), DataExecutor
├── service/                 PlayerManager (load/save pipeline), ActionService, AutomationService, LeaderboardService, SelfTest
├── gui/                     menus (InventoryHolder-based, all clicks cancelled)
├── hud/                     per-player sidebar using score custom names, changed lines only
└── listener/  command/
```

**Threading and safety**
- Game state is changed only on the main thread. All values are `BigDecimal` (34 significant digits, never negative).
- Profiles load in `AsyncPlayerPreLoginEvent` through a **single ordered IO thread** that also does every save, so a reconnecting player always reads their latest save. A second login while the account is online is refused.
- Saves serialize on the main thread and write asynchronously in batches (autosave for dirty profiles only, on quit, and synchronously on shutdown). Failed writes are retried at the next autosave.
- One repeating task for everything (production, automation, achievements every 2s, HUD, live menus). There are no per-player or per-generator tasks.
- Purchases are re-validated server-side and rate-limited per player. GUI items carry no meaning: actions are bound to slots in the menu object. Resets compute, reset and credit in one main-thread call, and offline earnings come from server timestamps only, use the lower of the stored and current rate, and are claimed exactly once.
- Leaderboards are cached and refreshed on a timer (never per click or per tick); sort columns are indexed, with log10 scores for huge values.

## Tests

`./gradlew test` runs 46 tests: big-number math and formatting, generator pricing and bulk/max buying (exact boundaries, 1e300 budgets), production and milestones, the upgrade cost modes, the prestige/ascension/singularity rewards and what each resets or keeps, quantum retention and keep flags, the cosmic cascade, offline caps / single claim / tampered rates / clock skew, overclock, achievements, automation decisions, JSON serialization (including corrupt data), SQLite persistence and migrations, validation of the shipped YAML, and a 6-hour simulated playthrough.

### Hub (no menus)
Everything is played in the shared void hub, built from block-display machines:
- **Generator machines** (10 pads) assemble tier by tier as you level them, per player. Right-click buy, left-click buy 1, sneak+right-click change amount.
- **Collector**, **Prestige Altar** (click twice to confirm) and **Overclock Reactor** stations.
- **Wall terminals**: Upgrades, Research Lab, Ascension Core, Control Room (automation, achievements, stats, cosmos, settings). Click rows; footer buttons switch pages/tabs.
- Personal empire board on the back wall, cycling leaderboard near spawn.

## Adding a progression layer (Transcendence, Eternity, ...)
Layers are data. To add one, append it to `prestige.yml` — no Java changes are needed except, if the layer
needs a brand-new currency, one line in `model/Currency.java`.

```yaml
layers:
  transcendence:
    name: 'Transcendence'
    color: '<#FFFFFF>'
    icon: END_PORTAL_FRAME
    description: ['Beyond the cosmos.']
    requires-layers: [singularity]        # must have performed these at least once
    unlock: 'essence_total >= 1e6'        # plus any requirement expression
    currency: EXOTIC_MATTER               # what the reset pays
    metric: essence_total                 # reward = coefficient * (metric / divisor) ^ exponent - claimed
    claimed-counter: transcend_claimed
    gain-counters: [transcend_total]
    coefficient: 1
    divisor: 1e6
    exponent: 0.5
    minimum-reward: 1
    resets: [cash, generators, 'tree:reality', 'currency:COSMIC_ESSENCE']
    keeps: ['Exotic Matter', 'Dimensional Production']
    shop: transcendent                    # optional: a shop tab on the Ascension Core
    shop-name: 'Transcendent'
    unlocks: ['A new system']             # shown on the reset screen
shops:
  transcendent:
    currency: EXOTIC_MATTER
    nodes:
      transcendent_power: {name: 'Transcendent Power', cost: 1, max-level: 3, effects: ['production.global MULT 10']}
```
The new layer automatically gets: a reset row with confirmation and a full "resets / keeps / unlocks" screen,
its shop tab, sidebar/progress handling, `<id>_count` for requirements (`transcendence_count >= 1`) and
validation errors for unknown prerequisites or empty shops. `LayerExtensibilityTest` proves this end to end.
New gameplay systems follow the same pattern: `specializations.yml`, `network.yml`, `laboratory.yml` and
`dimensions.yml` are all data-driven (systems, resources, rules, upgrade trees).
