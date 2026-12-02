package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

public final class StatsMenu extends Menu {
    public StatsMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#4FD8FF><bold>Statistics"; }
    @Override protected int rows() { return 5; }

    @Override
    protected void draw() {
        PlayerSession s = session();
        PlayerData d = s.data;
        GameEngine e = plugin.engine();
        long now = e.now();
        set(19, ItemBuilder.of("GOLD_BLOCK").name(Fmt.GOOD + "<bold>Economy").lore(
                Fmt.kv("Cash", Fmt.money(d.cash())),
                Fmt.kv("Income", Fmt.money(s.income()) + "/s"),
                Fmt.kv("Highest income", Fmt.money(d.counter(PlayerData.C_HIGHEST_INCOME)) + "/s"),
                Fmt.kv("Lifetime earnings", Fmt.money(d.counter(PlayerData.C_LIFETIME))),
                Fmt.kv("Since ascension", Fmt.money(d.counter(PlayerData.C_SINCE_ASCENSION))),
                Fmt.kv("This run", Fmt.money(d.counter(PlayerData.C_RUN))),
                Fmt.kv("Offline earnings", Fmt.money(d.counter(PlayerData.C_OFFLINE_EARNED))),
                Fmt.kv("Collects", NumberFormatter.format(d.counter(PlayerData.C_COLLECTS)))).build());
        set(21, ItemBuilder.of("BLAST_FURNACE").name(Fmt.ACCENT + "<bold>Generators").lore(
                Fmt.kv("Owned", NumberFormatter.format(d.totalOwned())),
                Fmt.kv("Purchased (all time)", NumberFormatter.format(d.counter(PlayerData.C_PURCHASES))),
                Fmt.kv("Upgrades bought", NumberFormatter.format(d.counter(PlayerData.C_UPGRADES))),
                Fmt.kv("Raw production", Fmt.money(s.rawIncome()) + "/s"),
                Fmt.kv("Global multiplier", NumberFormatter.multiplier(s.globalMultiplier()))).build());
        double perCore = (e.content().settings.coreBonusPercent() + s.stats().additive("prestige.core_bonus")) / 100.0;
        set(23, ItemBuilder.of("BEACON").name("<#4FD8FF><bold>Progression").lore(
                Fmt.kv("Prestiges", NumberFormatter.format(d.counterLong("prestige_count"))),
                Fmt.kv("Ascensions", NumberFormatter.format(d.counterLong("ascension_count"))),
                Fmt.kv("Singularities", NumberFormatter.format(d.counterLong("singularity_count"))),
                Fmt.kv("Energy Cores", Fmt.amount(Currency.ENERGY_CORES, d.balance(Currency.ENERGY_CORES))),
                Fmt.kv("Core bonus", "+" + NumberFormatter.percent(perCore) + " each"),
                Fmt.kv("Cores earned", NumberFormatter.format(d.counter("cores_total"))),
                Fmt.kv("Shards earned", NumberFormatter.format(d.counter("shards_total"))),
                Fmt.kv("Essence earned", NumberFormatter.format(d.counter("essence_total"))),
                Fmt.kv("Research Points", NumberFormatter.format(d.balance(Currency.RESEARCH_POINTS)))).build());
        set(25, ItemBuilder.of("CLOCK").name("<#C7C7C7><bold>Time").lore(
                Fmt.kv("Playtime", NumberFormatter.duration(d.counterLong(PlayerData.C_PLAYTIME))),
                Fmt.kv("Current run", NumberFormatter.duration((now - d.runStart()) / 1000)),
                Fmt.kv("Offline cap", NumberFormatter.duration(e.offlineCapSeconds(s))),
                Fmt.kv("Offline efficiency", NumberFormatter.percent(e.offlineEfficiency(s))),
                Fmt.kv("Storage", NumberFormatter.format(BigMath.of(e.content().settings.storageSeconds() + s.stats().additive("storage.seconds"))) + "s of income"),
                Fmt.kv("Achievements", d.achievements().size() + "/" + e.content().achievements.size())).build());
        back(40, () -> new MainMenu(plugin, player).open());
    }
}
