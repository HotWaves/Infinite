package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import com.infinite.model.LayerDef;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class MainMenu extends Menu {
    public MainMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <gradient:#4FD8FF:#B98CFF><bold>INFINITE</bold></gradient>"; }
    @Override protected int rows() { return 6; }

    @Override
    protected void draw() {
        PlayerSession s = session();
        PlayerData d = s.data;
        GameEngine e = plugin.engine();
        List<String> head = new ArrayList<>();
        if (!d.title().isEmpty()) head.add(Fmt.kv("Title", "<#FFD45C>" + d.title()));
        head.add(Fmt.LINE);
        head.add(Fmt.kv("Cash", Fmt.money(d.cash())));
        head.add(Fmt.kv("Income", Fmt.money(s.income()) + "/s"));
        head.add(Fmt.kv("Multiplier", NumberFormatter.multiplier(s.globalMultiplier())));
        head.add(Fmt.kv("Generators", NumberFormatter.format(d.totalOwned())));
        for (Currency c : new Currency[]{Currency.ENERGY_CORES, Currency.RESEARCH_POINTS, Currency.QUANTUM_SHARDS, Currency.COSMIC_ESSENCE, Currency.DARK_MATTER}) {
            if (d.balance(c).signum() > 0) head.add(Fmt.kv(c.display, c.color + c.symbol + " " + NumberFormatter.format(d.balance(c))));
        }
        if (e.eventMultiplier().compareTo(java.math.BigDecimal.ONE) > 0)
            head.add("<gradient:#FFD45C:#FF6BE6>EVENT x" + NumberFormatter.format(e.eventMultiplier()) + "</gradient> " + Fmt.DIM + NumberFormatter.duration(e.eventRemainingMs() / 1000));
        set(4, ItemBuilder.of("NETHER_STAR").name("<gradient:#4FD8FF:#B98CFF><bold>" + player.getName() + "</bold></gradient>").lore(head).glow(true).build());

        set(10, ItemBuilder.of("BLAST_FURNACE").name(Fmt.ACCENT + "<bold>Generators").lore(
                Fmt.LABEL + "Buy and expand your generators.", "", Fmt.kv("Owned", NumberFormatter.format(d.totalOwned())),
                "", Fmt.GOOD + "▶ Click to open").build(), c -> new GeneratorsMenu(plugin, player).open());
        set(12, ItemBuilder.of("ANVIL").name(Fmt.ACCENT + "<bold>Upgrades").lore(
                Fmt.LABEL + "Production, economy and", Fmt.LABEL + "automation upgrades.", "", Fmt.GOOD + "▶ Click to open").build(),
                c -> new UpgradeTreeMenu(plugin, player, "upgrades", null, "production").open());
        boolean rpUnlocked = e.meets(s, e.content().researchPoints.unlock());
        set(14, ItemBuilder.of(rpUnlocked ? "ENCHANTING_TABLE" : "BARRIER").name("<#B98CFF><bold>Research").lore(rpUnlocked
                ? List.of(Fmt.LABEL + "Permanent research tree.", "", Fmt.kv("Research Points", "<#B98CFF>✎ " + NumberFormatter.format(d.balance(Currency.RESEARCH_POINTS))),
                Fmt.kv("Rate", NumberFormatter.format(s.researchRate()) + "/s"), "", Fmt.GOOD + "▶ Click to open")
                : List.of(Fmt.BAD + "Locked", Fmt.LABEL + "Requires: " + String.join(", ", e.content().researchPoints.unlock().describe()))).build(),
                rpUnlocked ? c -> new ResearchMenu(plugin, player).open() : null);
        set(16, ItemBuilder.of("OBSERVER").name(Fmt.ACCENT + "<bold>Automation").lore(
                Fmt.LABEL + "Toggle unlocked automation.", "", Fmt.GOOD + "▶ Click to open").build(), c -> new AutomationMenu(plugin, player).open());

        // collect
        double fill = s.storageCap().signum() > 0 ? BigMath.div(d.uncollected(), s.storageCap()).doubleValue() : 0;
        boolean auto = e.autoCollectActive(s);
        set(20, ItemBuilder.of(auto ? "HOPPER" : (fill >= 1 ? "RED_SHULKER_BOX" : "LIME_SHULKER_BOX")).name(Fmt.GOOD + "<bold>Collect Earnings").lore(auto
                ? List.of(Fmt.LABEL + "Auto Collect is active.", Fmt.LABEL + "Income flows straight to your balance.")
                : List.of(Fmt.kv("Stored", Fmt.money(d.uncollected())), Fmt.kv("Capacity", Fmt.money(s.storageCap())), Fmt.bar(fill),
                "", fill >= 1 ? Fmt.BAD + "Storage full — production is wasted!" : Fmt.LABEL + "Storage fills while you play.",
                "", Fmt.GOOD + "▶ Click to collect")).glow(fill >= 1).build(), c -> {
            plugin.actions().collect(player);
            redraw();
        });
        LayerDef first = e.content().layers.getFirst();
        set(22, ItemBuilder.of("BEACON").name(first.color() + "<bold>Prestige & Layers").lore(
                Fmt.kv("Pending " + first.currency().display, first.currency().color + NumberFormatter.format(e.pendingReward(s, first))),
                Fmt.kv("Prestiges", NumberFormatter.format(d.counterLong("prestige_count"))),
                "", Fmt.GOOD + "▶ Click to open").glow(e.pendingReward(s, first).signum() > 0 && e.layerUnlocked(s, first)).build(),
                c -> new LayersMenu(plugin, player).open());
        boolean ocUnlocked = s.stats().has("unlock.overclock");
        long now = e.now();
        List<String> oc = new ArrayList<>();
        if (!ocUnlocked) oc.add(Fmt.BAD + "Locked " + Fmt.DIM + "(Energy Shop: Overclock Core)");
        else if (now < d.overclockUntil()) oc.add(Fmt.GOOD + "ACTIVE " + Fmt.VALUE + NumberFormatter.duration((d.overclockUntil() - now) / 1000));
        else if (now < d.overclockReadyAt()) oc.add(Fmt.LABEL + "Recharging " + Fmt.VALUE + NumberFormatter.duration((d.overclockReadyAt() - now) / 1000));
        else { oc.add(Fmt.GOOD + "READY"); oc.add(""); oc.add(Fmt.GOOD + "▶ Click to activate"); }
        oc.addFirst(Fmt.LABEL + "Temporary x" + NumberFormatter.format(BigMath.of(e.overclockMultiplier(s))) + " production surge.");
        set(24, ItemBuilder.of(ocUnlocked ? "FIRE_CHARGE" : "GRAY_DYE").name("<#FF5C5C><bold>Overclock").lore(oc).build(),
                c -> { plugin.actions().overclock(player); redraw(); });

        set(28, ItemBuilder.of("HEART_OF_THE_SEA").name("<#4FD8FF><bold>Energy Shop").lore(
                Fmt.kv("Energy Cores", "<#4FD8FF>⚡ " + NumberFormatter.format(d.balance(Currency.ENERGY_CORES))),
                Fmt.LABEL + "Unspent cores boost production!", "", Fmt.GOOD + "▶ Click to open").build(),
                c -> new UpgradeTreeMenu(plugin, player, "prestige_shop", null, null).open());
        boolean asc = e.layerUnlocked(s, e.content().layer("ascension")) || d.counterLong("ascension_count") > 0;
        set(30, ItemBuilder.of(asc ? "AMETHYST_CLUSTER" : "BARRIER").name("<#FF6BE6><bold>Quantum Upgrades").lore(asc
                ? List.of(Fmt.kv("Quantum Shards", "<#FF6BE6>◆ " + NumberFormatter.format(d.balance(Currency.QUANTUM_SHARDS))), "", Fmt.GOOD + "▶ Click to open")
                : List.of(Fmt.BAD + "Unlocked by Ascension")).build(),
                asc ? c -> new UpgradeTreeMenu(plugin, player, "quantum", null, null).open() : null);
        boolean sing = d.counterLong("singularity_count") > 0;
        set(32, ItemBuilder.of(sing ? "DRAGON_EGG" : "BARRIER").name("<#FFD45C><bold>Cosmos").lore(sing
                ? List.of(Fmt.kv("Cosmic Essence", "<#FFD45C>✦ " + NumberFormatter.format(d.balance(Currency.COSMIC_ESSENCE))),
                Fmt.kv("Dimensional Multiplier", NumberFormatter.multiplier(e.dimensionalMultiplier(s))), "", Fmt.GOOD + "▶ Click to open")
                : List.of(Fmt.BAD + "Unlocked by Singularity")).build(),
                sing ? c -> new CosmicMenu(plugin, player).open() : null);
        if (d.offlinePending().signum() > 0) {
            set(34, ItemBuilder.of("RECOVERY_COMPASS").name("<#B98CFF><bold>Offline Earnings").lore(
                    Fmt.kv("Earned", Fmt.money(d.offlinePending())), Fmt.kv("Time counted", NumberFormatter.duration(d.offlinePendingSeconds())),
                    "", Fmt.GOOD + "▶ Click to collect").glow(true).build(), c -> { plugin.actions().claimOffline(player); redraw(); });
        } else {
            set(34, ItemBuilder.of("COMPASS").name("<#B98CFF><bold>Offline Earnings").lore(
                    Fmt.kv("Cap", NumberFormatter.duration(e.offlineCapSeconds(s))),
                    Fmt.kv("Efficiency", NumberFormatter.percent(e.offlineEfficiency(s))), Fmt.LABEL + "Nothing to collect.").build());
        }
        set(38, ItemBuilder.of("BOOK").name(Fmt.ACCENT + "<bold>Statistics").lore(Fmt.GOOD + "▶ Click to open").build(),
                c -> new StatsMenu(plugin, player).open());
        set(40, ItemBuilder.of("GOLD_INGOT").name("<#FFD45C><bold>Achievements").lore(
                Fmt.kv("Completed", d.achievements().size() + "/" + e.content().achievements.size()),
                Fmt.bar(d.achievements().size() / (double) Math.max(1, e.content().achievements.size())), "", Fmt.GOOD + "▶ Click to open").build(),
                c -> new AchievementsMenu(plugin, player).open());
        set(42, ItemBuilder.of("OAK_SIGN").name(Fmt.ACCENT + "<bold>Leaderboards").lore(Fmt.GOOD + "▶ Click to open").build(),
                c -> new LeaderboardMenu(plugin, player).open());
        set(49, ItemBuilder.of("BARRIER").name(Fmt.BAD + "Close").build(), c -> player.closeInventory());
    }
}
