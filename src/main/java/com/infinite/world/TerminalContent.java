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
        return tabs;
    }

    private boolean rpUnlocked(PlayerSession s) { return e().meets(s, e().content().researchPoints.unlock()); }

    public List<Tab> ascensionTabs() {
        return List.of(
                new Tab("Reset Layers", null, this::layerRows),
                new Tab("Energy Shop", s -> s.data.counterLong("prestige_count") > 0 || s.data.balance(Currency.ENERGY_CORES).signum() > 0,
                        (p, s) -> withHeader(Fmt.amount(Currency.ENERGY_CORES, s.data.balance(Currency.ENERGY_CORES)) + DIM + " · unspent cores boost income",
                                treeRows(s, "prestige_shop", null, null)), s -> treeMaxed(s, "prestige_shop", null)),
                new Tab("Quantum", s -> s.data.counterLong("ascension_count") > 0 || s.data.balance(Currency.QUANTUM_SHARDS).signum() > 0,
                        (p, s) -> withHeader(Fmt.amount(Currency.QUANTUM_SHARDS, s.data.balance(Currency.QUANTUM_SHARDS)), treeRows(s, "quantum", null, null)), s -> treeMaxed(s, "quantum", null)),
                new Tab("Reality", s -> s.data.counterLong("singularity_count") > 0,
                        (p, s) -> withHeader(Fmt.amount(Currency.COSMIC_ESSENCE, s.data.balance(Currency.COSMIC_ESSENCE)), treeRows(s, "reality", null, null)), s -> treeMaxed(s, "reality", null)));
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
            if (!unlocked) text = DIM + "🔒 " + Text.strip(l.name()) + " " + DIM + String.join(", ", l.unlock().describe());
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
        out.add(LABEL + "Earn " + l.currency().color + l.currency().display + LABEL + " by resetting.");
        out.add(LINE);
        if (!e().layerUnlocked(s, l)) {
            for (String req : l.unlock().describe()) out.add(BAD + "✖ " + LABEL + req);
            return out;
        }
        out.add(LABEL + "Reward " + l.currency().color + "+" + NumberFormatter.format(e().pendingReward(s, l)) + " " + l.currency().symbol);
        out.add(LABEL + "Next +1 at <white>" + NumberFormatter.format(e().nextRewardAt(s, l)));
        out.add(LABEL + "Done <white>" + s.data.counterLong(l.id() + "_count") + LABEL + " times");
        List<String> resets = new ArrayList<>();
        for (String r : l.resets()) resets.add(r.replace("tree:", "").replace("currency:", "").replace("counter:", "").replace('_', ' ').toLowerCase(Locale.ROOT));
        out.add(BAD + "Resets " + LABEL + String.join(", ", resets));
        if (!l.keeps().isEmpty()) out.add(GOOD + "Keeps " + LABEL + String.join(", ", l.keeps()));
        out.add(LINE);
        out.add(GOOD + "▶ Right-click twice to reset");
        return out;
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
