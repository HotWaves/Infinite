package com.infinite.service;

import com.infinite.Infinite;
import com.infinite.config.GameContent;
import com.infinite.data.Database;
import com.infinite.data.PlayerData;
import com.infinite.data.PlayerDataCodec;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.LayerDef;
import org.bukkit.Material;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * In-server integration check for operators: validates content against the live server registries and
 * round-trips a synthetic profile through the real async save/load pipeline. Uses a random UUID and
 * deletes the row afterwards.
 */
public final class SelfTest {
    private final Infinite plugin;

    public SelfTest(Infinite plugin) { this.plugin = plugin; }

    public void run(Consumer<String> out) {
        List<String> problems = new ArrayList<>();
        GameContent c = plugin.engine().content();
        List<String> icons = new ArrayList<>();
        c.generators.forEach(g -> icons.add("generator " + g.id() + "=" + g.icon()));
        c.cosmicGenerators.forEach(g -> icons.add("cosmic " + g.id() + "=" + g.icon()));
        c.upgradeById.values().forEach(u -> icons.add("upgrade " + u.id() + "=" + u.icon()));
        c.achievements.forEach(a -> icons.add("achievement " + a.id() + "=" + a.icon()));
        c.layers.forEach(l -> icons.add("layer " + l.id() + "=" + l.icon()));
        c.researchBranches.values().forEach(b -> icons.add("branch " + b.id() + "=" + b.icon()));
        c.automation.values().forEach(a -> icons.add("automation " + a.id() + "=" + a.icon()));
        for (String entry : icons) {
            String mat = entry.substring(entry.indexOf('=') + 1);
            Material m = Material.matchMaterial(mat);
            if (m == null || !m.isItem()) problems.add("unknown item '" + mat + "' (" + entry.substring(0, entry.indexOf('=')) + ")");
        }
        out.accept("<gray>Content: <white>" + icons.size() + "</white> icons checked, <white>" + problems.size() + "</white> problem(s).");
        problems.forEach(p -> out.accept("<red> - " + p));

        // gameplay smoke test on a synthetic session (main thread)
        UUID id = UUID.randomUUID();
        PlayerData d = new PlayerData(id, "selftest");
        GameEngine e = plugin.engine();
        e.initializeNew(d);
        PlayerSession s = new PlayerSession(d);
        e.refresh(s);
        e.earn(d, new BigDecimal("1e12"));
        boolean buy = e.buyGenerator(s, "basic", "10").status() == GameEngine.Status.OK;
        LayerDef first = c.layers.getFirst();
        boolean reset = e.performReset(s, first.id()).status() == GameEngine.Status.OK;
        out.accept("<gray>Engine: buy=" + ok(buy) + " <gray>reset=" + ok(reset) + " <gray>cores=<white>" + d.balance(first.currency()));

        // persistence round trip through the real IO executor
        Database.SaveRecord rec = plugin.players().snapshot(s);
        CompletableFuture<Void> save = plugin.players().submit(List.of(rec));
        save.thenCompose(v -> plugin.executor().io(() -> {
            try {
                String json = plugin.database().load(id).orElse(null);
                PlayerData back = PlayerDataCodec.decode(id, null, json, plugin.getLogger());
                plugin.database().delete(id);
                return back.balance(first.currency()).compareTo(d.balance(first.currency())) == 0
                        && back.owned(c.settings.startingGenerator()) == d.owned(c.settings.startingGenerator());
            } catch (Exception ex) {
                return false;
            }
        })).thenAccept(match -> plugin.getServer().getScheduler().runTask(plugin, () ->
                out.accept("<gray>Database (" + plugin.database().dialect() + ") round trip: " + ok(match))));
    }

    private static String ok(boolean b) { return b ? "<#5CFF9D>OK" : "<#FF5C5C>FAILED"; }
}
