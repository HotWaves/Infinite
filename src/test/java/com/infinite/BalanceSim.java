package com.infinite;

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
 * Plays the shipped content with three player profiles and prints a timeline plus progression walls.
 * <ul>
 *   <li>active: acts every 2 s, collects every 5 s</li>
 *   <li>average: acts every 10 s, collects every 20 s</li>
 *   <li>casual: acts every 30 s, collects every 60 s</li>
 * </ul>
 * All profiles buy the best-value generator, buy affordable upgrades/research/shop nodes and reset when the
 * reward is worth it. Asserts the pacing targets so balance regressions fail the build.
 */
class BalanceSim {
    record Profile(String name, int actEvery, int collectEvery, String focus) {}
    static final Profile ACTIVE = new Profile("active", 2, 5, "industrial"), AVERAGE = new Profile("average", 10, 20, "efficiency"), CASUAL = new Profile("casual", 30, 60, "automation");

    static final class Result {
        final StringBuilder log = new StringBuilder();
        long tenBasics = -1, firstUpgrade = -1, firstPrestige = -1, firstAscension = -1, secondAscension = -1, firstSingularity = -1;
        long longestWall = 0, wallAt = 0;
        final List<Long> prestigeGaps = new ArrayList<>();
        int prestiges, ascensions, singularities, experimentsStarted, experimentsDone;
        final java.util.Map<String, int[]> perExperiment = new java.util.TreeMap<>();   // id -> {started, done}
        final List<Long> singularityTimes = new ArrayList<>();
    }

    static Result run(Profile pr, long hours, boolean verbose) {
        Result r = new Result();
        TestContent.Fixture f = new TestContent.Fixture();
        GameEngine e = f.engine;
        LayerDef prestige = e.content().layers.get(0), ascension = e.content().layers.get(1), singularity = e.content().layers.get(2);
        long lastPrestige = 0, lastPurchase = 0, expStart = 0;
        BigDecimal coresAtAsc = BigDecimal.ZERO;
        long end = hours * 3600;
        for (long t = 1; t <= end; t++) {
            f.advance(1000);
            e.tick(f.session, 1);
            if (t % pr.collectEvery() == 0) e.collect(f.session);
            if (t % pr.actEvery() != 0) continue;
            boolean bought = false;
            if (e.specUnlocked(f.session) && e.specFocus(f.session) == null) e.setSpecFocus(f.session, pr.focus());
            if (e.network.unlocked(f.session) && e.network.divert(f.session) <= 0) e.network.setDivert(f.session, 0.2);
            for (String tree : List.of("upgrades", "specialization", "network", "lab", "dimension", "prestige_shop", "research", "quantum", "reality")) {
                if (tree.equals("network") && e.lab.active(f.session) != null) continue;   // don't eat the components an experiment needs
                List<UpgradeDef> nodes = new ArrayList<>(e.content().tree(tree));
                nodes.sort(Comparator.comparing(u -> e.upgradeCost(f.session, u)));
                for (UpgradeDef u : nodes) {
                    if (e.buyUpgrade(f.session, u.id()).status() == GameEngine.Status.OK) {
                        bought = true;
                        if (r.firstUpgrade < 0 && tree.equals("upgrades")) r.firstUpgrade = t;
                    }
                }
            }
            for (var cg : e.content().cosmicGenerators) if (e.buyCosmic(f.session, cg.id(), 1).status() == GameEngine.Status.OK) bought = true;
            for (int k = 0; k < 300; k++) {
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
                bought = true;
            }
            if (bought) {
                if (t - lastPurchase > r.longestWall) { r.longestWall = t - lastPurchase; r.wallAt = t; }
                lastPurchase = t;
            }
            if (r.tenBasics < 0 && f.data.owned("basic") >= 10) r.tenBasics = t;
            // experiments: right after a reset start the least-completed one; give up after 20 minutes
            if (e.lab.unlocked(f.session)) {
                var act = e.lab.active(f.session);
                if (act == null && t - lastPrestige <= pr.actEvery() && (r.prestiges + r.ascensions) % 3 == 0) {
                    var pick = e.content().experiments.stream().filter(x -> e.lab.experimentUnlocked(f.session, x))
                            .min(Comparator.comparingLong(x -> e.lab.completions(f.session, x))).orElse(null);
                    if (pick != null && e.lab.start(f.session, pick.id()) == GameEngine.Status.OK) {
                        expStart = t; r.experimentsStarted++;
                        r.perExperiment.computeIfAbsent(pick.id(), k -> new int[2])[0]++;
                    }
                } else if (act != null && t - expStart > 1200) {
                    if (verbose && r.experimentsStarted < 40) note(r, f, t, "  abandon " + act.id() + " made=" + NumberFormatter.format(f.data.counter("made_energy_cells_run"))
                            + " goal=" + NumberFormatter.format(e.lab.goal(f.session, act)) + " net=" + e.network.unlocked(f.session) + " div=" + e.network.divert(f.session)
                            + " gens=" + f.data.generators() + " crafts=" + f.session.netCrafts);
                    e.lab.abandon(f.session);
                }
                if (f.session.labCompleted != null) {
                    r.perExperiment.computeIfAbsent(f.session.labCompleted.split("\\|")[0], k -> new int[2])[1]++;
                    f.session.labCompleted = null; r.experimentsDone++;
                }
            }
            if (e.lab.active(f.session) != null) continue;   // a sensible player finishes the experiment before resetting
            // resets, highest layer first
            if (e.layerUnlocked(f.session, singularity) && e.pendingReward(f.session, singularity).compareTo(singularity.minimumReward()) >= 0
                    && e.pendingReward(f.session, singularity).compareTo(f.data.counter("essence_total").multiply(new BigDecimal("0.5")).max(BigDecimal.ONE)) >= 0) {
                BigDecimal p = e.pendingReward(f.session, singularity);
                e.performReset(f.session, singularity.id());
                r.singularities++;
                if (r.firstSingularity < 0) r.firstSingularity = t;
                r.singularityTimes.add(t);
                note(r, f, t, "SINGULARITY #" + r.singularities + " (+" + NumberFormatter.format(p) + ")");
                lastPrestige = t; coresAtAsc = BigDecimal.ZERO; lastPurchase = t;
                continue;
            }
            if (e.layerUnlocked(f.session, ascension)) {
                BigDecimal p = e.pendingReward(f.session, ascension);
                if (p.compareTo(ascension.minimumReward()) >= 0 && p.compareTo(f.data.counter("shards_total").max(BigDecimal.ONE)) >= 0) {
                    e.performReset(f.session, ascension.id());
                    r.ascensions++;
                    note(r, f, t, "ASCENSION #" + r.ascensions + " (+" + NumberFormatter.format(p) + " shards)");
                    if (r.firstAscension < 0) r.firstAscension = t; else if (r.secondAscension < 0) r.secondAscension = t;
                    lastPrestige = t; lastPurchase = t;
                    coresAtAsc = f.data.counter("cores_since_singularity");
                    continue;
                }
            }
            if (e.layerUnlocked(f.session, prestige)) {
                BigDecimal p = e.pendingReward(f.session, prestige);
                BigDecimal have = f.data.counter("cores_since_singularity").subtract(coresAtAsc).multiply(new BigDecimal("0.5")).max(BigDecimal.TEN);
                if (p.compareTo(prestige.minimumReward()) >= 0 && (r.prestiges == 0 || p.compareTo(have) >= 0 || t - lastPrestige > 1800)) {
                    e.performReset(f.session, prestige.id());
                    r.prestiges++;
                    r.prestigeGaps.add(t - lastPrestige);
                    if (verbose && (r.prestiges <= 5 || r.prestiges % 25 == 0)) note(r, f, t, "prestige #" + r.prestiges + " (+" + NumberFormatter.format(p) + " cores)");
                    if (r.firstPrestige < 0) r.firstPrestige = t;
                    lastPrestige = t; lastPurchase = t;
                }
            }
            if (verbose && t % (t < 7200 ? 600 : 3600 * 5) == 0) note(r, f, t, "--");
        }
        return r;
    }

    static void note(Result r, TestContent.Fixture f, long t, String what) {
        r.log.append(String.format("%10s  %-34s mult=%-9s income=%-9s cores=%-8s shards=%-6s essence=%-6s rp/s=%-6s cells=%s%n",
                NumberFormatter.duration(t), what, NumberFormatter.format(f.session.globalMultiplier()), NumberFormatter.format(f.session.income()),
                NumberFormatter.format(f.data.balance(Currency.ENERGY_CORES)), NumberFormatter.format(f.data.balance(Currency.QUANTUM_SHARDS)),
                NumberFormatter.format(f.data.balance(Currency.COSMIC_ESSENCE)), NumberFormatter.format(f.session.researchRate()),
                NumberFormatter.format(f.data.balance(Currency.ENERGY_CELLS))));
    }

    static String summary(Profile p, Result r) {
        return String.format("%-8s(%s) 10basics=%s firstUpgrade=%s prestige=%s ascension=%s 2ndAsc=%s singularity=%s | prestiges=%d asc=%d sing=%d exp=%d/%d | longest wall %s at %s%n",
                p.name(), p.focus().substring(0, 3), d(r.tenBasics), d(r.firstUpgrade), d(r.firstPrestige), d(r.firstAscension), d(r.secondAscension), d(r.firstSingularity),
                r.prestiges, r.ascensions, r.singularities, r.experimentsDone, r.experimentsStarted, d(r.longestWall), d(r.wallAt));
    }

    static String details(Result r) {
        StringBuilder sb = new StringBuilder("   experiments (done/started):");
        r.perExperiment.forEach((k, v) -> sb.append(' ').append(k).append('=').append(v[1]).append('/').append(v[0]));
        sb.append("\n   singularities at:");
        for (long t : r.singularityTimes) sb.append(' ').append(d(t));
        return sb.append('\n').toString();
    }

    static String d(long s) { return s < 0 ? "never" : NumberFormatter.duration(s); }

    @Test void pacing() {
        Result active = run(ACTIVE, 6, true);
        Result average = run(AVERAGE, 6, false);
        Result casual = run(CASUAL, 6, false);
        System.out.println("===== ACTIVE TIMELINE =====\n" + active.log);
        StringBuilder paths = new StringBuilder("===== SAME PLAYER, EACH FOCUS (6h) =====\n");
        for (String focus : List.of("industrial", "efficiency", "automation")) {
            Profile p = new Profile("active", 2, 5, focus);
            paths.append(summary(p, focus.equals("industrial") ? active : run(p, 6, false)));
        }
        System.out.println("===== SUMMARY (6h) =====\n" + summary(ACTIVE, active) + summary(AVERAGE, average) + summary(CASUAL, casual) + paths);
        assertTrue(active.tenBasics > 0 && active.tenBasics <= 25, "10 basics took " + active.tenBasics + "s");
        assertTrue(active.firstUpgrade > 0 && active.firstUpgrade <= 45, "first upgrade at " + active.firstUpgrade + "s");
        // prestige unlocks at $15M lifetime: a quick first reset, the run-up to Ascension is the longer goal
        assertTrue(active.firstPrestige >= 2 * 60 && active.firstPrestige <= 12 * 60, "active first prestige at " + active.firstPrestige + "s");
        assertTrue(average.firstPrestige > 0 && average.firstPrestige <= 20 * 60, "average first prestige at " + average.firstPrestige + "s");
        assertTrue(active.firstAscension >= 15 * 60 && active.firstAscension <= 90 * 60, "active first ascension at " + active.firstAscension + "s");
    }

    /** 100 simulated hours per profile; run with -Dinfinite.longsim=true (slow). */
    @Test void longRun() {
        if (!Boolean.getBoolean("infinite.longsim")) return;
        StringBuilder out = new StringBuilder("===== 100h SUMMARY =====\n");
        for (Profile p : List.of(ACTIVE, AVERAGE, CASUAL)) {
            Result r = run(p, Long.getLong("infinite.simhours", 100), p == ACTIVE);
            if (p == ACTIVE) System.out.println("===== ACTIVE 100h TIMELINE =====\n" + r.log);
            out.append(summary(p, r)).append(details(r));
        }
        System.out.println(out);
    }
}
