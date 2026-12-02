package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.AchievementDef;
import com.infinite.model.CosmicGeneratorDef;
import com.infinite.model.Currency;
import com.infinite.model.Effect;
import com.infinite.model.LayerDef;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import com.infinite.world.Terminal.Row;
import com.infinite.world.Terminal.Tab;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Builds the tabs and rows shown on the hub's holographic terminals. */
public final class TerminalContent {
    private static final String DIM = "<#5A6072>", LABEL = "<#A3AEC7>", GOOD = "<#7FE8B6>", BAD = "<#FF8E8E>", GOLD = "<#FFD98A>";
    private final Infinite plugin;
    private final Map<UUID, String> armed = new HashMap<>();
    private final Map<UUID, Long> armedUntil = new HashMap<>();

    public TerminalContent(Infinite plugin) { this.plugin = plugin; }

    private GameEngine e() { return plugin.engine(); }

    public void forget(UUID id) { armed.remove(id); armedUntil.remove(id); viewingSince.remove(id); viewingTab.remove(id); }

    private void info(Player p, String mm) { p.sendActionBar(Text.mm(mm)); }

    // ================================================================== upgrade rows (any tree)

    private List<Row> treeRows(PlayerSession s, String tree, String branch, String category) {
        List<Row> rows = new ArrayList<>();
        // during the tutorial the cash board only shows the upgrade the current step asks for
        String focus = tree.equals("upgrades") && plugin.hub().tutorial() != null ? plugin.hub().tutorial().focusUpgrade(s) : null;
        int hidden = 0, maxedHidden = 0;
        for (UpgradeDef u : e().content().tree(tree)) {
            if (branch != null && !branch.equals(u.branch())) continue;
            if (category != null && !category.equalsIgnoreCase(u.category())) continue;
            if (focus != null && !u.id().equals(focus) && s.data.level(u.id()) == 0) continue;
            GameEngine.Status st = e().upgradeStatus(s, u);
            if (st == GameEngine.Status.LOCKED || st == GameEngine.Status.PREREQUISITE) { hidden++; continue; }
            if (e().autoCollectActive(s) && st != GameEngine.Status.MAXED && collectorOnly(u)) continue;   // useless with auto-collect
            if (st == GameEngine.Status.MAXED && s.data.settingBool("hide.maxed", false)) { maxedHidden++; continue; }
            rows.add(upgradeRow(s, u));
        }
        if (rows.isEmpty()) rows.add(Row.info(LABEL + (focus != null ? "Follow the tutorial to unlock this board." : maxedHidden > 0 ? GOOD + "✔ Everything here is maxed" : "Nothing here yet.")));
        if (hidden > 0 && focus == null) rows.add(Row.info(DIM + "+" + hidden + " more unlock as you progress"));
        if (maxedHidden > 0) rows.add(Row.info(DIM + maxedHidden + " maxed hidden " + LABEL + "(Control Room → Settings)"));
        return rows;
    }

    /** Upgrades that only improve the Collector (storage size, manual-collect bonus). */
    private boolean collectorOnly(UpgradeDef u) {
        // only cash upgrades are hidden, and never one that another node needs as a prerequisite
        if (!u.tree().equals("upgrades") || u.effects().isEmpty()) return false;
        for (UpgradeDef o : e().content().upgradeById.values()) if (o.prerequisites().containsKey(u.id())) return false;
        for (Effect ef : u.effects()) if (!ef.stat().startsWith("storage.") && !ef.stat().startsWith("collect.")) return false;
        return true;
    }

    private Row upgradeRow(PlayerSession s, UpgradeDef u) {
        int lvl = s.data.level(u.id());
        GameEngine.Status st = e().upgradeStatus(s, u);
        boolean locked = st == GameEngine.Status.LOCKED || st == GameEngine.Status.PREREQUISITE;
        String icon = switch (st) {
            case MAXED -> GOOD + "✔";
            case OK -> GOOD + "◆";
            case NOT_ENOUGH -> "<#6B7488>◇";
            default -> DIM + "🔒";
        };
        String name = locked ? DIM + Text.strip(u.name()) : st == GameEngine.Status.NOT_ENOUGH ? "<#C9D2E3>" + Text.strip(u.name()) : u.name();
        String cost = switch (st) {
            case MAXED -> GOOD + (e().grantedElsewhere(s, u) != null ? "UNLOCKED" : "MAXED");
            case LOCKED, PREREQUISITE -> DIM + "locked";
            default -> (st == GameEngine.Status.OK ? GOLD : BAD) + u.currency().symbol + NumberFormatter.format(e().upgradeCost(s, u));
        };
        boolean hl = u.id().equals(plugin.hub().recommendedUpgrade(s));
        String fresh = isNew(s, u) ? "  <#FF9EE6><bold>NEW</bold>" : "";
        return new Row(icon + " " + name + "  " + pips(lvl, u.maxLevel(), locked) + "  " + cost + fresh,
                (p, left, sneak) -> plugin.actions().buyUpgrade(p, u.id()), () -> upgradeLore(s, u), hl);
    }

    /** Level as pips (●●●○○) for short tracks, "7/15" for long ones. */
    static String pips(int lvl, int max, boolean locked) {
        if (max <= 1) return "";
        if (max > 10) return (locked ? DIM : LABEL) + lvl + DIM + "/" + max;
        return (locked ? DIM : "<#7FD4FF>") + "●".repeat(Math.min(lvl, max)) + "<#3A4152>" + "●".repeat(Math.max(0, max - lvl));
    }

    static final String LINE = "<#343B4D>────────────────";

    private List<String> upgradeLore(PlayerSession s, UpgradeDef u) {
        int lvl = s.data.level(u.id());
        GameEngine.Status st = e().upgradeStatus(s, u);
        List<String> l = new ArrayList<>();
        l.add(u.name());
        for (String d : u.description()) l.add(LABEL + d);
        l.add(LINE);
        l.add(LABEL + "Level <white>" + lvl + DIM + " / " + (u.maxLevel() > 0 ? u.maxLevel() : "∞")
                + (u.maxLevel() > 1 ? " " + Holo.bar(lvl / (double) u.maxLevel(), 10) : ""));
        if (!u.effects().isEmpty()) {
            if (lvl > 0) l.add(LABEL + "Now  <white>" + effects(u, lvl));
            if (u.maxLevel() == 0 || lvl < u.maxLevel()) l.add(LABEL + "Next " + GOOD + effects(u, lvl + 1));
        }
        if (!u.prerequisites().isEmpty()) {
            for (var pre : u.prerequisites().entrySet()) {
                UpgradeDef pd = e().content().upgradeById.get(pre.getKey());
                boolean ok = s.data.level(pre.getKey()) >= pre.getValue() || (pd != null && pd.maxLevel() == 1 && e().grantedElsewhere(s, pd) != null);
                l.add((ok ? GOOD + "✔ " : BAD + "✖ ") + LABEL + "Needs " + (pd == null ? pre.getKey() : Text.strip(pd.name()))
                        + (pre.getValue() > 1 ? DIM + " Lv " + pre.getValue() : ""));
            }
        }
        if (!u.unlock().isEmpty() && !e().meets(s, u.unlock()))
            for (String req : u.unlock().describe()) l.add(BAD + "✖ " + LABEL + req);
        l.add(LINE);
        switch (st) {
            case MAXED -> {
                UpgradeDef src = e().grantedElsewhere(s, u);
                l.add(src == null ? GOOD + "✔ Fully upgraded" : GOOD + "✔ Already unlocked by " + src.name());
            }
            case LOCKED, PREREQUISITE -> l.add(BAD + "🔒 Locked — meet the requirements");
            default -> {
                l.add(LABEL + "Cost " + u.currency().color + u.currency().symbol + NumberFormatter.format(e().upgradeCost(s, u)));
                l.add(st == GameEngine.Status.OK ? GOOD + "◆ Right-click to buy" : BAD + "◇ You can't afford this yet");
            }
        }
        return l;
    }

    private static String effects(UpgradeDef u, int level) {
        List<String> out = new ArrayList<>();
        for (Effect ef : u.effects()) {
            String stat = ef.stat().replace("production.gen.", "").replace('_', ' ').replace('.', ' ');
            out.add(switch (ef.mode()) {
                case FLAG -> "unlocks " + stat;
                case MULT -> "x" + NumberFormatter.format(BigMath.pow(BigMath.of(ef.value()), level)) + " " + stat;
                case ADD -> {
                    double v = ef.value() * level;
                    boolean pct = !(ef.stat().startsWith("storage") || ef.stat().startsWith("offline.hours") || ef.stat().startsWith("overclock.") || ef.stat().startsWith("dimension"));
                    yield "+" + (pct ? NumberFormatter.percent(v) : NumberFormatter.format(BigMath.of(v))) + " " + stat;
                }
            });
        }
        return String.join(DIM + ", <reset>", out);
    }

    // ================================================================== terminals

    public List<Tab> upgradeTabs() {
        return List.of(
                new Tab("Production", null, (p, s) -> treeRows(s, "upgrades", null, "production"), s -> allMaxed(s, "production"), s -> freshCount(s, "production"), s -> markViewed(s, "production")),
                new Tab("Economy", null, (p, s) -> treeRows(s, "upgrades", null, "economy"), s -> allMaxed(s, "economy"), s -> freshCount(s, "economy"), s -> markViewed(s, "economy")),
                new Tab("Automation", null, (p, s) -> treeRows(s, "upgrades", null, "automation"), s -> allMaxed(s, "automation"), s -> freshCount(s, "automation"), s -> markViewed(s, "automation")));
    }

    // ---------------------------------------------------------------- "NEW" badges
    // An upgrade is NEW from the moment it becomes buyable until its tab has been open for a few seconds.
    // Seen ids are saved in the player's settings ("seen-upgrades").

    private final Map<UUID, Long> viewingSince = new HashMap<>();
    private final Map<UUID, String> viewingTab = new HashMap<>();

    private java.util.Set<String> seen(PlayerSession s) {
        String v = s.data.settingOr("seen-upgrades", "");
        return v.isEmpty() ? new java.util.HashSet<>() : new java.util.HashSet<>(List.of(v.split(",")));
    }

    boolean isNew(PlayerSession s, UpgradeDef u) {
        if (!u.tree().equals("upgrades") || s.data.level(u.id()) > 0) return false;
        GameEngine.Status st = e().upgradeStatus(s, u);
        // nothing to buy: locked, maxed / already unlocked by another layer, or hidden (collector-only under auto-collect)
        if (st == GameEngine.Status.LOCKED || st == GameEngine.Status.PREREQUISITE || st == GameEngine.Status.MAXED) return false;
        if (e().autoCollectActive(s) && collectorOnly(u)) return false;
        if (plugin.hub().tutorial() != null && plugin.hub().tutorial().active(s)) return false;
        return !seen(s).contains(u.id());
    }

    private int freshCount(PlayerSession s, String category) {
        int n = 0;
        for (UpgradeDef u : e().content().tree("upgrades"))
            if (category.equalsIgnoreCase(u.category()) && isNew(s, u)) n++;
        return n;
    }

    private void markViewed(PlayerSession s, String category) {
        UUID id = s.data.uuid();
        long now = System.currentTimeMillis();
        if (!category.equals(viewingTab.get(id))) { viewingTab.put(id, category); viewingSince.put(id, now); return; }
        if (now - viewingSince.getOrDefault(id, now) < 4000) return;
        java.util.Set<String> seen = seen(s);
        boolean changed = false;
        for (UpgradeDef u : e().content().tree("upgrades"))
            if (category.equalsIgnoreCase(u.category()) && isNew(s, u)) { seen.add(u.id()); changed = true; }
        if (changed) s.data.setting("seen-upgrades", String.join(",", seen));
    }

    /** True when every visible node of a tree (optionally one branch) is maxed: the tab name turns lime. */
    private boolean treeMaxed(PlayerSession s, String tree, String branch) {
        boolean any = false;
        for (UpgradeDef u : e().content().tree(tree)) {
            if (branch != null && !branch.equals(u.branch())) continue;
            any = true;
            if (e().upgradeStatus(s, u) != GameEngine.Status.MAXED) return false;
        }
        return any;
    }

    private boolean allMaxed(PlayerSession s, String category) {
        boolean any = false;
        for (UpgradeDef u : e().content().tree("upgrades")) {
            if (!category.equalsIgnoreCase(u.category())) continue;
            // same rule as treeRows: collector-only upgrades are hidden (and don't matter) once auto-collect is on
            if (e().autoCollectActive(s) && !u.isMaxed(s.data.level(u.id())) && collectorOnly(u)) continue;
            any = true;
            if (e().upgradeStatus(s, u) != GameEngine.Status.MAXED) return false;
        }
        return any;
    }

    public List<Tab> researchTabs() {
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab("Locked", s -> !rpUnlocked(s), (p, s) -> {
            LayerDef first = e().content().layers.getFirst();
            boolean altarOpen = e().layerUnlocked(s, first);
            double f = e().progress(s, first.unlock());
            List<Row> rows = new ArrayList<>();
            rows.add(Row.info(BAD + "🔒 Research unlocks after your first " + first.name()));
            if (!altarOpen) {
                rows.add(Row.info(LABEL + "The " + first.name() + " Altar (centre of the hub) opens at"));
                rows.add(Row.info("<white>" + String.join(", ", first.unlock().describe())));
                rows.add(Row.info(Holo.bar(f, 18) + " <white>" + Math.round(f * 100) + "%"));
            } else {
                rows.add(Row.info(GOOD + "The " + first.name() + " Altar is open!"));
                rows.add(Row.info(LABEL + "Click it in the centre of the hub."));
            }
            return rows;
        }));
        for (var b : e().content().researchBranches.values()) {
            tabs.add(new Tab(b.name(), this::rpUnlocked, (p, s) -> {
                List<Row> rows = new ArrayList<>();
                rows.add(Row.info("<#B98CFF>✎ " + NumberFormatter.format(s.data.balance(Currency.RESEARCH_POINTS))
                        + DIM + " (+" + NumberFormatter.format(s.researchRate()) + "/s)" + (e().branchComplete(s.data, b.id()) ? GOOD + "  ✔ complete" : "")));
                rows.addAll(treeRows(s, "research", b.id(), null));
                return rows;
            }, s -> treeMaxed(s, "research", b.id())));
        }
        tabs.add(new Tab("Experiments", s -> e().lab.unlocked(s) || s.data.counterLong("prestige_count") >= 3, this::experimentRows));
        tabs.add(new Tab("Lab Research", e().lab::unlocked, (p, s) -> withHeader(Fmt.amount(Currency.QUANTUM_PARTICLES, s.data.balance(Currency.QUANTUM_PARTICLES)),
                treeRows(s, "lab", null, null)), s -> treeMaxed(s, "lab", null)));
        return tabs;
    }

    // ---------------------------------------------------------------- quantum laboratory

    private List<Row> experimentRows(Player viewer, PlayerSession s) {
        var lab = e().lab;
        List<Row> rows = new ArrayList<>();
        if (!lab.unlocked(s)) {
            double f = e().progress(s, e().content().lab.unlock());
            rows.add(Row.info(BAD + "🔒 Quantum Laboratory"));
            rows.add(Row.info(LABEL + "Unlocks with your first " + e().content().layers.get(1).name()));
            rows.add(Row.info(Holo.bar(f, 18) + " <white>" + Math.round(f * 100) + "%"));
            rows.add(Row.info(DIM + "Run experiments with strange rules"));
            rows.add(Row.info(DIM + "to earn Quantum Particles and discoveries."));
            return rows;
        }
        var act = lab.active(s);
        rows.add(Row.info(act == null ? Fmt.amount(Currency.QUANTUM_PARTICLES, s.data.balance(Currency.QUANTUM_PARTICLES)) + DIM + " · pick an experiment"
                : "<#C79CFF><bold>RUNNING</bold> " + act.name() + " " + Holo.bar(lab.progress(s, act), 12) + " <white>" + Math.round(lab.progress(s, act) * 100) + "%"));
        for (var x : e().content().experiments) {
            boolean un = lab.experimentUnlocked(s, x);
            String key = "exp:" + x.id();
            boolean isArmed = key.equals(armed.get(viewer.getUniqueId())) && armedUntil.getOrDefault(viewer.getUniqueId(), 0L) > e().now();
            long done = lab.completions(s, x);
            String stars = "<#FFD45C>" + "★".repeat(Math.max(1, x.difficulty())) + DIM + "☆".repeat(Math.max(0, 4 - x.difficulty()));
            String text;
            if (!un) text = DIM + "🔒 " + Text.strip(x.name()) + DIM + " · " + String.join(", ", x.unlock().describe());
            else if (isArmed) text = BAD + "<bold>CLICK AGAIN: " + (act == x ? "abandon" : "start (restarts your run)") + "</bold>";
            else if (act == x) text = "<#C79CFF>◉ " + x.name() + " " + Holo.bar(lab.progress(s, x), 8) + " <white>" + Math.round(lab.progress(s, x) * 100) + "%";
            else text = (done > 0 ? GOOD + "✔" + done + " " : "<#C9D2E3>○ ") + x.name() + " " + stars + DIM + " · <#C79CFF>+" + NumberFormatter.format(lab.reward(s, x)) + "◇";
            rows.add(new Row(text, un ? (p, left, sneak) -> experimentClick(p, s, x) : null, () -> {
                List<String> l = new ArrayList<>();
                l.add(x.name() + " " + stars);
                for (String d : x.description()) l.add(LABEL + "<italic>" + d);
                l.add(LINE);
                for (String r : x.rulesText()) l.add(LABEL + "• " + r);
                l.add(LABEL + "Goal <white>" + new com.infinite.model.Requirement.Condition(x.goalMetric(), ">=", lab.goal(s, x)).describe());
                l.add(LABEL + "Reward <#C79CFF>+" + NumberFormatter.format(lab.reward(s, x)) + " ◇");
                l.add(LABEL + "Completed <white>" + lab.completions(s, x) + DIM + " (goal & reward grow)");
                e().content().tree("lab").stream().filter(u -> u.unlock().toString().contains("exp_" + x.id())).findFirst()
                        .ifPresent(u -> l.add((lab.completions(s, x) > 0 ? GOOD + "✔ " : "<#FFD98A>? ") + LABEL + "Discovery: " + Text.strip(u.name()).replace("Discovery: ", "")));
                l.add(LINE);
                if (lab.active(s) == x) l.add(BAD + "▶ Right-click twice to abandon (no reward)");
                else if (lab.active(s) != null) l.add(DIM + "Another experiment is running");
                else { l.add(BAD + "Starting restarts your run (no reward)"); l.add(GOOD + "▶ Right-click twice to start"); }
                return l;
            }));
        }
        rows.add(Row.info(DIM + "Any Prestige/Ascension ends a running experiment."));
        return rows;
    }

    private void experimentClick(Player p, PlayerSession s, com.infinite.config.GameContent.ExperimentDef x) {
        var lab = e().lab;
        var act = lab.active(s);
        if (act != null && act != x) { info(p, BAD + "Finish or abandon " + Text.strip(act.name()) + " first."); return; }
        UUID id = p.getUniqueId();
        String key = "exp:" + x.id();
        if (!(key.equals(armed.get(id)) && armedUntil.getOrDefault(id, 0L) > e().now())) {
            armed.put(id, key);
            armedUntil.put(id, e().now() + 5000);
            info(p, BAD + (act == x ? "Click again within 5s to abandon (no reward)" : "Click again within 5s: your run restarts with these rules"));
            plugin.actions().sound(p, "minecraft:block.note_block.bass");
            return;
        }
        armed.remove(id);
        armedUntil.remove(id);
        if (act == x) {
            lab.abandon(s);
            p.sendMessage(Text.mm("<#C79CFF>◇ <gray>Experiment abandoned: " + x.name()));
        } else if (lab.start(s, x.id()) == com.infinite.engine.GameEngine.Status.OK) {
            p.showTitle(net.kyori.adventure.title.Title.title(Text.mm("<#C79CFF><bold>EXPERIMENT STARTED"), Text.mm(x.name())));
            p.sendMessage(Text.mm("<#C79CFF>◇ <white>" + x.name() + " <gray>— goal: <white>"
                    + new com.infinite.model.Requirement.Condition(x.goalMetric(), ">=", lab.goal(s, x)).describe()));
            plugin.actions().sound(p, "minecraft:block.beacon.activate");
        }
    }

    private boolean rpUnlocked(PlayerSession s) { return e().meets(s, e().content().researchPoints.unlock()); }

    public List<Tab> ascensionTabs() {
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab("Reset Layers", null, this::layerRows));
        // one shop tab per layer that defines a shop (future layers appear automatically)
        for (LayerDef l : e().content().layers) {
            if (!l.hasShop()) continue;
            String name = l.shopName().isEmpty() ? l.name() + " Shop" : l.shopName();
            boolean cores = l.currency() == Currency.ENERGY_CORES;
            tabs.add(new Tab(name, s -> e().layerReached(s, l), (p, s) -> withHeader(Fmt.amount(l.currency(), s.data.balance(l.currency()))
                    + (cores ? DIM + " · unspent cores boost income" : ""), treeRows(s, l.shop(), null, null)), s -> treeMaxed(s, l.shop(), null)));
        }
        return tabs;
    }

    /** Specializations board: focus choice + one tab per path. */
    public List<Tab> specializationTabs() {
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab("Focus", e()::specUnlocked, this::specRows, s -> e().specFocus(s) != null));
        for (String path : e().content().specPaths.keySet()) tabs.add(specPathTab(path));
        return tabs;
    }

    /** Production board: Production Network and Dimensional Production. */
    public List<Tab> productionTabs() {
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab("Network", s -> true, this::networkRows));
        tabs.add(new Tab("Systems", e().network::unlocked, (p, s) -> systemRows(p, s, false)));
        tabs.add(new Tab("Net Upgrades", e().network::unlocked, (p, s) -> treeRows(s, "network", null, null), s -> treeMaxed(s, "network", null)));
        tabs.add(new Tab("Dimensions", e().network::dimensionsUnlocked, (p, s) -> systemRows(p, s, true)));
        tabs.add(new Tab("Dim. Research", e().network::dimensionsUnlocked, (p, s) -> withHeader(Fmt.amount(Currency.COSMIC_ENERGY, s.data.balance(Currency.COSMIC_ENERGY))
                + "  " + Fmt.amount(Currency.EXOTIC_MATTER, s.data.balance(Currency.EXOTIC_MATTER)), treeRows(s, "dimension", null, null)), s -> treeMaxed(s, "dimension", null)));
        return tabs;
    }

    // ---------------------------------------------------------------- specializations

    private Tab specPathTab(String path) {
        var def = e().content().specPaths.get(path);
        String name = def == null ? path : def.name();
        return new Tab(name, s -> def != null && e().specUnlocked(s) && e().specFocus(s) != null, (p, s) -> {
            boolean focus = path.equals(e().specFocus(s));
            String head = Fmt.amount(Currency.ENERGY_CORES, s.data.balance(Currency.ENERGY_CORES)) + DIM + " · "
                    + (focus ? GOOD + "★ Focus path: +" + Math.round(e().content().specSettings.focusBonus() * 100) + "% stronger"
                             : BAD + "Off-path: costs x" + NumberFormatter.format(BigMath.of(e().content().specSettings.offPathCost())));
            return withHeader(head, treeRows(s, GameEngine.SPEC_TREE, path, null));
        }, s -> treeMaxed(s, GameEngine.SPEC_TREE, path));
    }

    private List<Row> specRows(Player viewer, PlayerSession s) {
        List<Row> rows = new ArrayList<>();
        String focus = e().specFocus(s);
        rows.add(Row.info(focus == null ? "<#FFD98A>Choose a focus path to start specializing"
                : LABEL + "Focus: " + e().content().specPaths.get(focus).color() + e().content().specPaths.get(focus).name()
                  + DIM + " · refocus refund " + Fmt.amount(Currency.ENERGY_CORES, e().refocusRefund(s))));
        for (var path : e().content().specPaths.values()) {
            boolean isFocus = path.id().equals(focus);
            String key = "spec:" + path.id();
            boolean isArmed = key.equals(armed.get(viewer.getUniqueId())) && armedUntil.getOrDefault(viewer.getUniqueId(), 0L) > e().now();
            String text = isFocus ? GOOD + "★ " + path.color() + "<bold>" + path.name() + "</bold> " + GOOD + "FOCUS"
                    : isArmed ? BAD + "<bold>CLICK AGAIN: refocus to " + path.name() + "</bold>"
                    : "<#C9D2E3>○ " + path.color() + path.name() + DIM + " · " + LABEL + path.perk();
            rows.add(new Row(text, (p, left, sneak) -> specClick(p, s, path.id()), () -> {
                List<String> l = new ArrayList<>();
                l.add(path.color() + "<bold>" + path.name() + "</bold>");
                for (String d : path.description()) l.add(LABEL + d);
                l.add(LINE);
                l.add(GOOD + "Focus perk " + LABEL + path.perk());
                l.add(BAD + "Other paths " + LABEL + "cost x" + NumberFormatter.format(BigMath.of(e().content().specSettings.offPathCost())));
                l.add(LINE);
                String cur = e().specFocus(s);
                if (path.id().equals(cur)) l.add(GOOD + "★ This is your focus");
                else if (cur == null) l.add(GOOD + "▶ Right-click to choose (free)");
                else {
                    l.add(BAD + "Refocusing resets ALL specialization upgrades");
                    l.add(LABEL + "Refund " + Fmt.amount(Currency.ENERGY_CORES, e().refocusRefund(s)));
                    l.add(GOOD + "▶ Right-click twice to refocus");
                }
                return l;
            }));
        }
        rows.add(Row.info(DIM + "Specializations reset on Ascension; your focus is kept."));
        return rows;
    }

    private void specClick(Player p, PlayerSession s, String path) {
        String cur = e().specFocus(s);
        if (path.equals(cur)) return;
        UUID id = p.getUniqueId();
        String key = "spec:" + path;
        if (cur != null && !(key.equals(armed.get(id)) && armedUntil.getOrDefault(id, 0L) > e().now())) {
            armed.put(id, key);
            armedUntil.put(id, e().now() + 5000);
            info(p, BAD + "Click again within 5s: resets your specializations, refunds " + Fmt.amount(Currency.ENERGY_CORES, e().refocusRefund(s)));
            plugin.actions().sound(p, "minecraft:block.note_block.bass");
            return;
        }
        armed.remove(id);
        armedUntil.remove(id);
        BigDecimal refund = e().refocusRefund(s);
        if (e().setSpecFocus(s, path) == GameEngine.Status.OK) {
            var def = e().content().specPaths.get(path);
            p.sendMessage(Text.mm("<#FFD98A>★ <white>Specialization focus: " + def.color() + "<bold>" + def.name() + "</bold>"
                    + (cur == null ? "" : " <#5A6072>(+" + NumberFormatter.format(refund) + " ⚡ refunded)")));
            plugin.actions().sound(p, "minecraft:block.beacon.power_select");
        }
    }

    private static List<Row> withHeader(String header, List<Row> rows) {
        List<Row> out = new ArrayList<>();
        out.add(Row.info(header));
        out.addAll(rows);
        return out;
    }

    private List<Row> layerRows(Player viewer, PlayerSession s) {
        List<Row> rows = new ArrayList<>();
        boolean shownLocked = false;
        for (LayerDef l : e().content().layers) {
            boolean unlocked = e().layerUnlocked(s, l);
            if (!unlocked) { if (shownLocked) continue; shownLocked = true; }
            BigDecimal pending = e().pendingReward(s, l);
            boolean ready = unlocked && pending.signum() > 0 && pending.compareTo(l.minimumReward()) >= 0;
            boolean isArmed = l.id().equals(armed.get(viewer.getUniqueId())) && armedUntil.getOrDefault(viewer.getUniqueId(), 0L) > e().now();
            String text;
            if (!unlocked) text = DIM + "🔒 " + Text.strip(l.name()) + " " + DIM + (e().prerequisiteLayersMet(s, l)
                    ? String.join(", ", l.unlock().describe()) : "after " + String.join(", ", l.requiresLayers()));
            else if (isArmed) text = BAD + "<bold>CLICK AGAIN: " + l.name().toUpperCase(Locale.ROOT) + " +" + NumberFormatter.format(pending) + "</bold>";
            else text = (ready ? GOOD + "▶ " : BAD + "✖ ") + l.color() + l.name() + " " + l.currency().color + "+" + NumberFormatter.format(pending)
                    + " " + l.currency().symbol + DIM + " ×" + s.data.counterLong(l.id() + "_count");
            rows.add(new Row(text, (p, left, sneak) -> layerClick(p, s, l, left), () -> layerLore(s, l)));
        }
        return rows;
    }

    private List<String> layerLore(PlayerSession s, LayerDef l) {
        List<String> out = new ArrayList<>();
        out.add(l.color() + "<bold>" + l.name() + "</bold>");
        for (String d : l.description()) out.add(LABEL + "<italic>" + d);
        out.add(LINE);
        if (!e().layerUnlocked(s, l)) {
            for (String pre : l.requiresLayers()) {
                LayerDef pl = e().content().layer(pre);
                boolean ok = s.data.counter(pre + "_count").signum() > 0;
                out.add((ok ? GOOD + "✔ " : BAD + "✖ ") + LABEL + (pl == null ? pre : Text.strip(pl.name())) + " once");
            }
            for (String req : l.unlock().describe()) out.add(BAD + "✖ " + LABEL + req);
            if (!l.unlocksText().isEmpty()) out.add(LABEL + "Unlocks " + "<#FFD98A>" + String.join(LABEL + ", <#FFD98A>", l.unlocksText()));
            return out;
        }
        out.add(LABEL + "Reward " + l.currency().color + "+" + NumberFormatter.format(e().pendingReward(s, l)) + " " + l.currency().symbol + " " + l.currency().display);
        out.add(LABEL + "Next +1 at <white>" + NumberFormatter.format(e().nextRewardAt(s, l)) + DIM + " · done " + s.data.counterLong(l.countKey()) + "x");
        out.add(BAD + "Resets " + LABEL + String.join(", ", friendlyResets(l)));
        if (!l.keeps().isEmpty()) out.add(GOOD + "Keeps " + LABEL + String.join(", ", l.keeps()));
        if (!l.unlocksText().isEmpty()) out.add("<#FFD98A>Unlocks " + LABEL + String.join(", ", l.unlocksText()));
        out.add(LINE);
        out.add(GOOD + "▶ Right-click twice to reset");
        return out;
    }

    /** Human-readable reset list (internal counters hidden, duplicates merged). */
    private List<String> friendlyResets(LayerDef l) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String raw : l.resets()) {
            String r = raw.trim().toLowerCase(Locale.ROOT);
            if (r.startsWith("counter:") || r.equals("run") || r.equals("overclock") || r.equals("uncollected")) continue;
            if (r.equals("cash")) out.add("cash");
            else if (r.equals("generators")) out.add("generators");
            else if (r.equals("cosmic")) out.add("cosmic generators");
            else if (r.startsWith("currency:")) {
                Currency c = Currency.parse(raw.trim().substring(9));
                boolean network = c == Currency.ORE || c == Currency.CRYSTAL || c == Currency.ALLOY || c == Currency.COMPONENTS || c == Currency.ENERGY_CELLS;
                out.add(network ? "network resources" : c.display);
            } else if (r.startsWith("tree:")) out.add(treeName(r.substring(5)));
        }
        return List.copyOf(out);
    }

    private String treeName(String tree) {
        for (LayerDef l : e().content().layers) if (tree.equals(l.shop())) return l.shopName().isEmpty() ? l.name() + " Shop" : l.shopName();
        return switch (tree) {
            case "upgrades" -> "cash upgrades";
            case "research" -> "Research";
            case "specialization" -> "Specializations";
            case "network" -> "Net Upgrades";
            case "lab" -> "Lab Research";
            case "dimension" -> "Dimensional Research";
            default -> tree;
        };
    }

    private void layerClick(Player p, PlayerSession s, LayerDef l, boolean left) {
        if (left) return;
        BigDecimal pending = e().pendingReward(s, l);
        if (!e().layerUnlocked(s, l) || pending.signum() <= 0 || pending.compareTo(l.minimumReward()) < 0) {
            plugin.actions().error(p, "reset-not-ready", "layer", l.name());
            return;
        }
        UUID id = p.getUniqueId();
        if (l.id().equals(armed.get(id)) && armedUntil.getOrDefault(id, 0L) > e().now()) {
            armed.remove(id);
            armedUntil.remove(id);
            plugin.actions().reset(p, l.id(), false);
        } else {
            armed.put(id, l.id());
            armedUntil.put(id, e().now() + 5000);
            info(p, BAD + "Click again within 5s to " + l.name() + " for " + l.currency().color + "+" + NumberFormatter.format(pending) + " " + l.currency().display);
            plugin.actions().sound(p, "minecraft:block.beacon.activate");
        }
    }

    /** Arms/confirms the first layer (used by the Prestige Altar). */
    public void altarClick(Player p, PlayerSession s) {
        layerClick(p, s, e().content().layers.getFirst(), false);
    }

    public boolean altarArmed(Player p) {
        return e().content().layers.getFirst().id().equals(armed.get(p.getUniqueId())) && armedUntil.getOrDefault(p.getUniqueId(), 0L) > e().now();
    }

    public List<Tab> controlTabs() {
        return List.of(
                new Tab("Automation", null, this::automationRows),
                new Tab("Achievements", null, this::achievementRows),
                new Tab("Statistics", null, (p, s) -> statRows(s)),
                new Tab("Cosmos", s -> s.data.counterLong("singularity_count") > 0, (p, s) -> cosmicRows(s)),
                new Tab("Settings", null, (p, s) -> List.of(
                        new Row((s.data.settingBool("hud", true) ? GOOD + "● " : BAD + "○ ") + LABEL + "Sidebar HUD", (pl, left, sneak) -> { if (!left) plugin.hud().toggle(pl); }),
                        new Row((s.data.settingBool("chat.purchases", false) ? GOOD + "● " : BAD + "○ ") + LABEL + "Purchase messages in chat",
                                (pl, left, sneak) -> { if (!left) s.data.setting("chat.purchases", Boolean.toString(!s.data.settingBool("chat.purchases", false))); }),
                        new Row((s.data.settingBool("hide.maxed", false) ? GOOD + "● " : BAD + "○ ") + LABEL + "Hide maxed upgrades",
                                (pl, left, sneak) -> { if (!left) s.data.setting("hide.maxed", Boolean.toString(!s.data.settingBool("hide.maxed", false))); }))));
    }

    // ---------------------------------------------------------------- production network

    private static final Currency[] NET_RES = {Currency.ORE, Currency.CRYSTAL, Currency.ALLOY, Currency.COMPONENTS, Currency.ENERGY_CELLS};

    private String res(PlayerSession s, Currency c) {
        double rate = s.netRates.getOrDefault(c, 0d);
        String r = Math.abs(rate) < 1e-6 ? "" : (rate > 0 ? GOOD + " +" : BAD + " ") + NumberFormatter.format(BigMath.of(rate)) + "/s";
        return c.color + c.symbol + " " + NumberFormatter.format(s.data.balance(c)) + " " + LABEL + c.display + r;
    }

    private List<Row> networkRows(Player viewer, PlayerSession s) {
        var net = e().network;
        List<Row> rows = new ArrayList<>();
        if (!net.unlocked(s)) {
            double f = e().progress(s, e().content().network.unlock());
            rows.add(Row.info(BAD + "🔒 Production Network"));
            rows.add(Row.info(LABEL + "Unlocks at " + String.join(", ", e().content().network.unlock().describe())));
            rows.add(Row.info(Holo.bar(f, 18) + " <white>" + Math.round(f * 100) + "%"));
            rows.add(Row.info(DIM + "Turn part of your production into materials,"));
            rows.add(Row.info(DIM + "refine them and build Energy Cells."));
            return rows;
        }
        double div = net.divert(s);
        double step = e().content().network.divertStep(), max = e().content().network.maxDivert();
        rows.add(new Row("<#FFD98A>Diversion <white><bold>" + Math.round(div * 100) + "%</bold> " + Holo.bar(div / max, 10)
                + DIM + "  right +" + Math.round(step * 100) + "% · left −" + Math.round(step * 100) + "%",
                (p, left, sneak) -> {
                    double v = net.setDivert(s, net.divert(s) + (left ? -step : step) * (sneak ? 2 : 1));
                    info(p, "<#FFD98A>Diversion " + Math.round(v * 100) + "% " + DIM + "of cash production goes to extractors");
                }, () -> List.of("<#FFD98A><bold>Diversion</bold>", LABEL + "Share of your cash production sent", LABEL + "to the extractors instead of cash.", LINE,
                        LABEL + "Cash income <white>−" + Math.round(net.divert(s) * 100) + "%",
                        LABEL + "Raw Ore comes from Basic, Steam, Nuclear", LABEL + "Crystal comes from Plasma and above", LINE,
                        GOOD + "Right-click +" + Math.round(step * 100) + "%" + LABEL + " · left-click −" + Math.round(step * 100) + "%", LABEL + "Sneak for double steps")));
        for (Currency c : NET_RES) {
            if (c == Currency.ENERGY_CELLS) {
                rows.add(Row.info(res(s, c) + DIM + " · " + GOOD + "x" + NumberFormatter.format(BigMath.of(net.cellMultiplier(s))) + " production"));
            } else rows.add(Row.info(res(s, c)));
        }
        return rows;
    }

    private List<Row> systemRows(Player viewer, PlayerSession s, boolean dimensional) {
        var net = e().network;
        List<Row> rows = new ArrayList<>();
        if (dimensional) {
            StringBuilder held = new StringBuilder();
            for (Currency c : new Currency[]{Currency.DARK_MATTER, Currency.COSMIC_ENERGY, Currency.EXOTIC_MATTER})
                held.append(c.color).append(c.symbol).append(' ').append(NumberFormatter.format(s.data.balance(c))).append("  ");
            rows.add(Row.info(held.toString().trim() + DIM + " · " + GOOD + "x" + NumberFormatter.format(BigMath.of(net.holdingMultiplier(s, "production"))) + " production"));
        }
        for (var sys : e().content().systems) {
            if (sys.dimensional() != dimensional) continue;
            boolean un = net.systemUnlocked(s, sys);
            if (!un) { rows.add(new Row(DIM + "🔒 " + Text.strip(sys.name()) + DIM + " · " + String.join(", ", sys.unlock().describe()), null)); continue; }
            var mode = net.mode(s, sys);
            double crafts = s.netCrafts.getOrDefault(sys.id(), 0d);
            String state = mode == com.infinite.engine.Network.Mode.OFF ? BAD + "OFF"
                    : crafts > 0 ? GOOD + (mode == com.infinite.engine.Network.Mode.AUTO ? "AUTO" : "ON") + DIM + " " + NumberFormatter.format(BigMath.of(crafts)) + "/s"
                    : "<#FFD98A>" + (mode == com.infinite.engine.Network.Mode.AUTO ? "AUTO idle" : "starved");
            rows.add(new Row(sys.name() + "  " + recipe(sys) + "  " + state, (p, left, sneak) -> {
                var m = net.cycleMode(s, sys);
                info(p, sys.name() + DIM + " → " + LABEL + m.name() + (m == com.infinite.engine.Network.Mode.AUTO ? DIM + " (runs while output < " + e().content().network.autoTarget() + ")" : ""));
            }, () -> {
                List<String> l = new ArrayList<>();
                l.add(sys.name());
                for (String d : sys.description()) l.add(LABEL + d);
                l.add(LINE);
                l.add(LABEL + "Recipe " + recipe(sys));
                l.add(LABEL + "Speed <white>" + NumberFormatter.format(BigMath.of(net.speed(s, sys))) + DIM + " crafts/s");
                l.add(LABEL + "Efficiency <white>" + Math.round(net.efficiency(s, sys) * 100) + "%"
                        + (!sys.efficiencyFlag().isEmpty() && !s.stats().has(sys.efficiencyFlag()) ? BAD + " (unstable: needs research)" : ""));
                if (net.cap(s, sys) > 0) l.add(LABEL + "Limit <white>" + NumberFormatter.format(BigMath.of(net.cap(s, sys))) + DIM + " crafts/s max");
                if (!sys.synergy().isEmpty()) l.add(LABEL + "Synergy " + (net.synergyActive(s, sys) ? GOOD + "ACTIVE" : DIM + "inactive") + DIM + " +"
                        + Math.round(sys.synergyBonus() * 100) + "% while " + String.join(", ", sys.synergy()) + " runs");
                l.add(LABEL + "Running <white>" + NumberFormatter.format(BigMath.of(s.netCrafts.getOrDefault(sys.id(), 0d))) + DIM + " crafts/s");
                l.add(LABEL + "Mode <white>" + net.mode(s, sys).name());
                l.add(LINE);
                l.add(GOOD + "▶ Right-click: ON → OFF" + (s.stats().has("unlock.network_auto") ? " → AUTO" : ""));
                if (!s.stats().has("unlock.network_auto")) l.add(DIM + "AUTO mode: Logistics AI (Net Upgrades)");
                return l;
            }));
        }
        return rows;
    }

    private static String recipe(com.infinite.config.GameContent.NetworkSystem sys) {
        StringBuilder sb = new StringBuilder();
        for (var in : sys.inputs().entrySet()) sb.append(sb.isEmpty() ? "" : "+").append(in.getKey().color).append(NumberFormatter.format(in.getValue())).append(in.getKey().symbol);
        sb.append(DIM).append("→");
        for (var out : sys.outputs().entrySet()) sb.append(out.getKey().color).append(NumberFormatter.format(out.getValue())).append(out.getKey().symbol);
        return sb.toString();
    }

    private List<Row> automationRows(Player viewer, PlayerSession s) {
        List<Row> rows = new ArrayList<>();
        for (var def : e().content().automation.values()) {
            boolean un = e().automationUnlocked(s, def.id());
            boolean on = un && plugin.automation().enabled(s, def.id());
            String setting = un ? plugin.automation().settingDescription(s, def.id()) : null;
            String text = !un ? DIM + "🔒 " + Text.strip(def.name())
                    : (on ? GOOD + "● " : BAD + "○ ") + def.name() + (on ? GOOD + " ON" : BAD + " OFF") + (setting != null ? DIM + " · " + setting : "");
            rows.add(new Row(text, (p, left, sneak) -> {
                if (!un) plugin.actions().error(p, "automation-locked");
                else if (sneak) plugin.automation().cycleSetting(s, def.id());
                else plugin.actions().toggleAutomation(p, def.id());
            }, () -> {
                List<String> l = new ArrayList<>();
                l.add(def.name());
                for (String d : def.description()) l.add(LABEL + d);
                l.add(LINE);
                if (!e().automationUnlocked(s, def.id())) { l.add(BAD + "🔒 Unlock it with upgrades or research"); return l; }
                boolean nowOn = plugin.automation().enabled(s, def.id());
                l.add(LABEL + "Status " + (nowOn ? GOOD + "ON" : BAD + "OFF"));
                String set = plugin.automation().settingDescription(s, def.id());
                if (set != null) l.add(LABEL + "Mode <white>" + set);
                l.add(LINE);
                l.add(GOOD + "▶ Right-click to turn " + (nowOn ? "off" : "on"));
                if (set != null) l.add(LABEL + "Sneak + right-click: change mode");
                return l;
            }));
        }
        return rows;
    }

    private List<Row> achievementRows(Player viewer, PlayerSession s) {
        List<Row> rows = new ArrayList<>();
        rows.add(Row.info("<#FFD45C>" + s.data.achievements().size() + "/" + e().content().achievements.size() + " completed "
                + Holo.bar(s.data.achievements().size() / (double) Math.max(1, e().content().achievements.size()), 12)));
        List<AchievementDef> list = new ArrayList<>(e().content().achievements);
        list.sort((a, b) -> Boolean.compare(s.data.hasAchievement(b.id()), s.data.hasAchievement(a.id())));
        for (AchievementDef a : list) {
            boolean done = s.data.hasAchievement(a.id());
            if (a.hidden() && !done) { rows.add(Row.info(DIM + "??? Secret achievement")); continue; }
            String text = (done ? GOOD + "✔ " : DIM + "○ ") + (done ? a.name() : LABEL + Text.strip(a.name()));
            rows.add(new Row(text, null, () -> List.of(a.name(), LABEL + a.description(), LINE,
                    done ? GOOD + "✔ Completed" : DIM + "○ Not completed yet")));
        }
        return rows;
    }

    private List<Row> statRows(PlayerSession s) {
        PlayerData d = s.data;
        GameEngine e = e();
        List<Row> r = new ArrayList<>();
        r.add(Row.info(LABEL + "Lifetime " + GOOD + "$" + NumberFormatter.format(d.counter(PlayerData.C_LIFETIME))));
        r.add(Row.info(LABEL + "This run " + GOOD + "$" + NumberFormatter.format(d.counter(PlayerData.C_RUN)) + DIM + " · "
                + NumberFormatter.duration((e.now() - d.runStart()) / 1000)));
        r.add(Row.info(LABEL + "Best income " + GOOD + "$" + NumberFormatter.format(d.counter(PlayerData.C_HIGHEST_INCOME)) + "/s"));
        r.add(Row.info(LABEL + "Multiplier <white>" + NumberFormatter.multiplier(s.globalMultiplier())));
        r.add(Row.info(LABEL + "Purchases <white>" + NumberFormatter.format(d.counter(PlayerData.C_PURCHASES)) + LABEL + " · upgrades <white>" + NumberFormatter.format(d.counter(PlayerData.C_UPGRADES))));
        r.add(Row.info(LABEL + "Playtime <white>" + NumberFormatter.duration(d.counterLong(PlayerData.C_PLAYTIME))));
        r.add(Row.info(LABEL + "Prestiges <white>" + d.counterLong("prestige_count") + LABEL + " · Ascensions <white>" + d.counterLong("ascension_count")
                + LABEL + " · Singularities <white>" + d.counterLong("singularity_count")));
        r.add(Row.info(LABEL + "Cores earned <#4FD8FF>" + NumberFormatter.format(d.counter("cores_total")) + LABEL + " · shards <#FF6BE6>" + NumberFormatter.format(d.counter("shards_total"))));
        r.add(Row.info(LABEL + "Offline cap <white>" + NumberFormatter.duration(e.offlineCapSeconds(s)) + LABEL + " · efficiency <white>" + NumberFormatter.percent(e.offlineEfficiency(s))));
        r.add(Row.info(LABEL + "Storage <white>" + NumberFormatter.format(BigMath.of(e.content().settings.storageSeconds() + s.stats().additive("storage.seconds"))) + "s of income"));
        r.add(Row.info(LABEL + "Offline earned " + GOOD + "$" + NumberFormatter.format(d.counter(PlayerData.C_OFFLINE_EARNED))));
        return r;
    }

    private List<Row> cosmicRows(PlayerSession s) {
        List<Row> rows = new ArrayList<>();
        rows.add(Row.info("<#FFD45C>Dimensional " + NumberFormatter.multiplier(e().dimensionalMultiplier(s)) + DIM + " · <#8A7BFF>● "
                + NumberFormatter.format(s.data.balance(Currency.DARK_MATTER)) + DIM + " · <#FFD45C>✦ " + NumberFormatter.format(s.data.balance(Currency.COSMIC_ESSENCE))));
        for (CosmicGeneratorDef g : e().content().cosmicGenerators) {
            boolean un = e().meets(s, g.unlock());
            BigDecimal cost = e().cosmicCost(s, g, 1);
            String text = !un ? DIM + "🔒 " + Text.strip(g.name())
                    : g.name() + " <white>" + NumberFormatter.format(s.data.cosmicAmount(g.id())) + (s.data.balance(Currency.COSMIC_ESSENCE).compareTo(cost) >= 0 ? GOOD : BAD)
                    + " ✦" + NumberFormatter.format(cost);
            rows.add(new Row(text, (p, left, sneak) -> plugin.actions().buyCosmic(p, g.id(), sneak ? 10 : 1), () -> {
                List<String> l = new ArrayList<>();
                l.add(g.name());
                for (String d : g.description()) l.add(LABEL + d);
                l.add(LINE);
                if (!e().meets(s, g.unlock())) { for (String req : g.unlock().describe()) l.add(BAD + "✖ " + LABEL + req); return l; }
                l.add(LABEL + "Owned <white>" + NumberFormatter.format(s.data.cosmicAmount(g.id())));
                l.add(LABEL + "Cost <#FFD45C>✦" + NumberFormatter.format(e().cosmicCost(s, g, 1)));
                l.add(LINE);
                l.add(GOOD + "▶ Right-click buy 1" + LABEL + " · sneak: buy 10");
                return l;
            }));
        }
        return rows;
    }

    /** Small formatting helper shared with rows. */
    static final class Fmt {
        static String amount(Currency c, BigDecimal v) { return c.color + c.symbol + " " + NumberFormatter.format(v) + " " + c.display; }
    }

}
