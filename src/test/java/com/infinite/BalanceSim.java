package com.infinite;

import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.model.Currency;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.UpgradeDef;
import com.infinite.util.NumberFormatter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plays the shipped content with a reasonable active player (collects every few seconds, buys the best
 * value generator, buys upgrades/research/shop nodes when affordable, resets when the reward is worth it)
 * and prints a timeline. Asserts the pacing targets so balance regressions fail the build.
 */
class BalanceSim {
    private final StringBuilder log = new StringBuilder();
    private final TestContent.Fixture f = new TestContent.Fixture();
    private final GameEngine e = f.engine;
    private long t;   // simulated seconds

    private void note(String what) {
        log.append(String.format("%6s  %-34s mult=%-9s cash=%-9s income=%-9s cores=%-7s shards=%-5s rp=%s%n",
                NumberFormatter.duration(t), what, NumberFormatter.format(f.session.globalMultiplier()), NumberFormatter.format(f.data.cash()), NumberFormatter.format(f.session.income()),
                NumberFormatter.format(f.data.balance(Currency.ENERGY_CORES)), NumberFormatter.format(f.data.balance(Currency.QUANTUM_SHARDS)),
                NumberFormatter.format(f.data.balance(Currency.RESEARCH_POINTS))));
    }

    @Test void pacing() {
        long tenBasics = -1, firstUpgrade = -1, firstPrestige = -1, firstAscension = -1, secondAscension = -1;
        long lastPrestige = 0, lastAscension = 0;
        BigDecimal coresAtAsc = BigDecimal.ZERO;
        List<Long> prestigeGaps = new ArrayList<>();
        int prestiges = 0, ascensions = 0, researchBought = 0;
        LayerDef prestige = e.content().layers.get(0), ascension = e.content().layers.get(1);
        for (t = 1; t <= 3 * 3600; t++) {
            f.advance(1000);
            e.tick(f.session, 1);
            if (t % 3 == 0) e.collect(f.session);
            // upgrades and shops: buy anything affordable, cheapest first
            for (String tree : List.of("upgrades", "prestige_shop", "research", "quantum")) {
                List<UpgradeDef> nodes = new ArrayList<>(e.content().tree(tree));
                nodes.sort(Comparator.comparing(u -> e.upgradeCost(f.session, u)));
                for (UpgradeDef u : nodes) {
                    if (e.buyUpgrade(f.session, u.id()).status() == GameEngine.Status.OK) {
                        if (firstUpgrade < 0 && tree.equals("upgrades")) { firstUpgrade = t; note("first upgrade " + u.id()); }
                        if (tree.equals("research")) researchBought++;
                    }
                }
            }
            // generators: best income per cost, repeat while affordable
            for (int k = 0; k < 200; k++) {
                GeneratorDef best = null;
                double bestScore = 0;
                for (GeneratorDef g : e.content().generators) {
                    if (!e.generatorUnlocked(f.session, g)) continue;
                    var q = e.quote(f.session, g, "1");
                    if (q.status() != GameEngine.Status.OK) continue;
                    long own = f.data.owned(g.id());
                    double per = own > 0 ? f.session.generatorIncome(g.id()).doubleValue() / own : g.baseProduction().doubleValue();
                    double score = per / q.cost().doubleValue();
                    if (score > bestScore) { bestScore = score; best = g; }
                }
                if (best == null) break;
                e.buyGenerator(f.session, best.id(), "1");
            }
            if (tenBasics < 0 && f.data.owned("basic") >= 10) { tenBasics = t; note("10 basic generators"); }
            // resets
            if (e.layerUnlocked(f.session, ascension)) {
                BigDecimal p = e.pendingReward(f.session, ascension);
                if (p.compareTo(ascension.minimumReward()) >= 0 && p.compareTo(f.data.counter("shards_total").max(BigDecimal.ONE)) >= 0) { // ascend when it doubles your shards
                    e.performReset(f.session, ascension.id());
                    ascensions++;
                    note("ASCENSION #" + ascensions + " (+" + NumberFormatter.format(p) + " shards, " + NumberFormatter.duration(t - lastAscension) + ")");
                    if (firstAscension < 0) firstAscension = t; else if (secondAscension < 0) secondAscension = t;
                    lastAscension = t; lastPrestige = t;
                    coresAtAsc = f.data.counter("cores_since_singularity");
                    continue;
                }
            }
            if (e.layerUnlocked(f.session, prestige)) {
                BigDecimal p = e.pendingReward(f.session, prestige);
                BigDecimal have = f.data.counter("cores_since_singularity").subtract(coresAtAsc).multiply(new BigDecimal("0.5")).max(BigDecimal.TEN); // reset when it adds 50%+ to this ascension's cores
                if (p.compareTo(prestige.minimumReward()) >= 0 && (prestiges == 0 || p.compareTo(have) >= 0 || t - lastPrestige > 900)) {
                    e.performReset(f.session, prestige.id());
                    prestiges++;
                    prestigeGaps.add(t - lastPrestige);
                    note("prestige #" + prestiges + " (+" + NumberFormatter.format(p) + " cores, " + NumberFormatter.duration(t - lastPrestige) + ")");
                    if (firstPrestige < 0) firstPrestige = t;
                    lastPrestige = t;
                }
            }
            if (t % 600 == 0) note("--");
        }
        System.out.println("===== BALANCE TIMELINE =====\n" + log
                + "research nodes bought: " + researchBought + ", RP/s now " + NumberFormatter.format(f.session.researchRate()));
        // targets for a near-perfect active player (a real player is ~1.5x slower)
        assertTrue(tenBasics > 0 && tenBasics <= 20, "10 basics took " + tenBasics + "s");
        assertTrue(firstUpgrade > 0 && firstUpgrade <= 40, "first upgrade at " + firstUpgrade + "s");
        assertTrue(firstPrestige >= 5 * 60 && firstPrestige <= 12 * 60, "first prestige at " + firstPrestige + "s");
        assertTrue(firstAscension >= 25 * 60 && firstAscension <= 50 * 60, "first ascension at " + firstAscension + "s");
        assertTrue(secondAscension - firstAscension >= 7 * 60, "second ascension came " + (secondAscension - firstAscension) + "s later");
        assertTrue(prestigeGaps.stream().skip(3).limit(15).allMatch(g -> g >= 20), "prestige snowball: " + prestigeGaps);
    }
}
