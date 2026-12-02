package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.AchievementDef;
import com.infinite.model.CosmicGeneratorDef;
import com.infinite.model.Currency;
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
    private static final String DIM = "<#5A6072>", LABEL = "<#8C93A8>", GOOD = "<#5CFF9D>", BAD = "<#FF5C5C>";
    private final Infinite plugin;
    private final Map<UUID, String> armed = new HashMap<>();
    private final Map<UUID, Long> armedUntil = new HashMap<>();

    public TerminalContent(Infinite plugin) { this.plugin = plugin; }

    private GameEngine e() { return plugin.engine(); }

    private void info(Player p, String mm) { p.sendActionBar(Text.mm(mm)); }

    // ================================================================== upgrade rows (any tree)

    private List<Row> treeRows(PlayerSession s, String tree, String branch, String category) {
        List<Row> rows = new ArrayList<>();
        for (UpgradeDef u : e().content().tree(tree)) {
            if (branch != null && !branch.equals(u.branch())) continue;
            if (category != null && !category.equalsIgnoreCase(u.category())) continue;
            rows.add(upgradeRow(s, u));
        }
        if (rows.isEmpty()) rows.add(Row.info(LABEL + "Nothing here yet."));
        return rows;
    }

    private Row upgradeRow(PlayerSession s, UpgradeDef u) {
        int lvl = s.data.level(u.id());
        GameEngine.Status st = e().upgradeStatus(s, u);
        String icon = switch (st) {
            case MAXED -> GOOD + "✔";
            case OK -> GOOD + "▶";
            case NOT_ENOUGH -> BAD + "✖";
            default -> DIM + "🔒";
        };
        String lv = DIM + " " + lvl + "/" + (u.maxLevel() > 0 ? u.maxLevel() : "∞");
        String cost = switch (st) {
            case MAXED -> GOOD + " MAX";
            case LOCKED, PREREQUISITE -> DIM + " locked";
            default -> (st == GameEngine.Status.OK ? GOOD : BAD) + " " + u.currency().symbol + NumberFormatter.format(e().upgradeCost(s, u));
        };
        String name = st == GameEngine.Status.LOCKED || st == GameEngine.Status.PREREQUISITE ? DIM + Text.strip(u.name()) : u.name();
        return new Row(icon + " " + name + lv + cost, (p, left, sneak) -> {
            if (left) {
                StringBuilder sb = new StringBuilder(u.name() + DIM + " — " + LABEL + String.join(" ", u.description()));
                if (!u.prerequisites().isEmpty()) sb.append(DIM + " | needs " + LABEL + String.join(", ", u.prerequisites().keySet()));
                if (!u.unlock().isEmpty() && !e().meets(s, u.unlock())) sb.append(DIM + " | " + BAD + String.join(", ", u.unlock().describe()));
                info(p, sb.toString());
            } else plugin.actions().buyUpgrade(p, u.id());
        });
    }

    // ================================================================== terminals

    public List<Tab> upgradeTabs() {
        return List.of(
                new Tab("Production", null, (p, s) -> treeRows(s, "upgrades", null, "production")),
                new Tab("Economy", null, (p, s) -> treeRows(s, "upgrades", null, "economy")),
                new Tab("Automation", null, (p, s) -> treeRows(s, "upgrades", null, "automation")));
    }

    public List<Tab> researchTabs() {
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab("Locked", s -> !rpUnlocked(s), (p, s) -> List.of(
                Row.info(BAD + "🔒 Research is locked"),
                Row.info(LABEL + String.join(", ", e().content().researchPoints.unlock().describe())))));
        for (var b : e().content().researchBranches.values()) {
            tabs.add(new Tab(b.color() + b.name() + LABEL + " · ✎" , this::rpUnlocked, (p, s) -> {
                List<Row> rows = new ArrayList<>();
                rows.add(Row.info("<#B98CFF>✎ " + NumberFormatter.format(s.data.balance(Currency.RESEARCH_POINTS))
                        + DIM + " (+" + NumberFormatter.format(s.researchRate()) + "/s)" + (e().branchComplete(s.data, b.id()) ? GOOD + "  ✔ complete" : "")));
                rows.addAll(treeRows(s, "research", b.id(), null));
                return rows;
            }));
        }
        return tabs;
    }

    private boolean rpUnlocked(PlayerSession s) { return e().meets(s, e().content().researchPoints.unlock()); }

    public List<Tab> ascensionTabs() {
        return List.of(
                new Tab("Reset Layers", null, this::layerRows),
                new Tab("Energy Shop", s -> s.data.counterLong("prestige_count") > 0 || s.data.balance(Currency.ENERGY_CORES).signum() > 0,
                        (p, s) -> withHeader(Fmt.amount(Currency.ENERGY_CORES, s.data.balance(Currency.ENERGY_CORES)) + DIM + " · unspent cores boost income",
                                treeRows(s, "prestige_shop", null, null))),
                new Tab("Quantum", s -> s.data.counterLong("ascension_count") > 0 || s.data.balance(Currency.QUANTUM_SHARDS).signum() > 0,
                        (p, s) -> withHeader(Fmt.amount(Currency.QUANTUM_SHARDS, s.data.balance(Currency.QUANTUM_SHARDS)), treeRows(s, "quantum", null, null))),
                new Tab("Reality", s -> s.data.counterLong("singularity_count") > 0,
                        (p, s) -> withHeader(Fmt.amount(Currency.COSMIC_ESSENCE, s.data.balance(Currency.COSMIC_ESSENCE)), treeRows(s, "reality", null, null))));
    }

    private static List<Row> withHeader(String header, List<Row> rows) {
        List<Row> out = new ArrayList<>();
        out.add(Row.info(header));
        out.addAll(rows);
        return out;
    }

    private List<Row> layerRows(Player viewer, PlayerSession s) {
        List<Row> rows = new ArrayList<>();
        for (LayerDef l : e().content().layers) {
            boolean unlocked = e().layerUnlocked(s, l);
            BigDecimal pending = e().pendingReward(s, l);
            boolean ready = unlocked && pending.signum() > 0 && pending.compareTo(l.minimumReward()) >= 0;
            boolean isArmed = l.id().equals(armed.get(viewer.getUniqueId())) && armedUntil.getOrDefault(viewer.getUniqueId(), 0L) > e().now();
            String text;
            if (!unlocked) text = DIM + "🔒 " + Text.strip(l.name()) + " " + DIM + String.join(", ", l.unlock().describe());
            else if (isArmed) text = BAD + "<bold>CLICK AGAIN: " + l.name().toUpperCase(Locale.ROOT) + " +" + NumberFormatter.format(pending) + "</bold>";
            else text = (ready ? GOOD + "▶ " : BAD + "✖ ") + l.color() + l.name() + " " + l.currency().color + "+" + NumberFormatter.format(pending)
                    + " " + l.currency().symbol + DIM + " ×" + s.data.counterLong(l.id() + "_count");
            rows.add(new Row(text, (p, left, sneak) -> layerClick(p, s, l, left)));
        }
        rows.add(Row.info(DIM + "Left-click a layer to see what it resets"));
        return rows;
    }

    private void layerClick(Player p, PlayerSession s, LayerDef l, boolean left) {
        if (left) {
            List<String> resets = new ArrayList<>();
            for (String r : l.resets()) resets.add(r.replace("tree:", "").replace("currency:", "").replace("counter:", "").replace('_', ' ').toLowerCase(Locale.ROOT));
            p.sendMessage(Text.mm(l.color() + "<bold>" + l.name() + "</bold> " + DIM + "— next reward at " + LABEL + NumberFormatter.format(e().nextRewardAt(s, l))
                    + "\n" + BAD + "Resets: " + LABEL + String.join(", ", resets) + "\n" + GOOD + "Keeps: " + LABEL + String.join(", ", l.keeps())));
            return;
        }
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
                        new Row((s.data.settingBool("chat.purchases", true) ? GOOD + "● " : BAD + "○ ") + LABEL + "Purchase messages in chat",
                                (pl, left, sneak) -> { if (!left) s.data.setting("chat.purchases", Boolean.toString(!s.data.settingBool("chat.purchases", true))); }))));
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
                if (left) {
                    info(p, def.name() + DIM + " — " + LABEL + String.join(" ", def.description()) + (setting != null ? DIM + " (sneak + right-click: change setting)" : ""));
                } else if (!un) plugin.actions().error(p, "automation-locked");
                else if (sneak) plugin.automation().cycleSetting(s, def.id());
                else plugin.actions().toggleAutomation(p, def.id());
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
            boolean equipped = done && !a.rewardTitle().isEmpty() && a.rewardTitle().equals(s.data.title());
            String text = (done ? GOOD + "✔ " : DIM + "✖ ") + (done ? a.name() : LABEL + Text.strip(a.name()))
                    + (!a.rewardTitle().isEmpty() ? (equipped ? " <#FFD45C>[" + a.rewardTitle() + "]" : DIM + " [title]") : "");
            rows.add(new Row(text, (p, left, sneak) -> {
                if (left || !done || a.rewardTitle().isEmpty()) { info(p, a.name() + DIM + " — " + LABEL + a.description()); return; }
                if (equipped) { s.data.title(""); plugin.actions().send(p, "title-cleared"); }
                else { s.data.title(a.rewardTitle()); plugin.actions().send(p, "title-set", "title", a.rewardTitle()); }
            }));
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
            rows.add(new Row(text, (p, left, sneak) -> {
                if (left) info(p, g.name() + DIM + " — " + LABEL + String.join(" ", g.description()) + DIM + " (sneak: buy 10)");
                else plugin.actions().buyCosmic(p, g.id(), sneak ? 10 : 1);
            }));
        }
        return rows;
    }

    /** Small formatting helper shared with rows. */
    static final class Fmt {
        static String amount(Currency c, BigDecimal v) { return c.color + c.symbol + " " + NumberFormatter.format(v) + " " + c.display; }
    }

}
