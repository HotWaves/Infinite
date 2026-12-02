package com.infinite.engine;

import com.infinite.config.GameContent;
import com.infinite.data.PlayerData;
import com.infinite.model.AchievementDef;
import com.infinite.model.CosmicGeneratorDef;
import com.infinite.model.Currency;
import com.infinite.model.Effect;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.Requirement;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * All game rules. Stateless apart from the content snapshot and global event multiplier; operates on
 * {@link PlayerSession}s. Has no Bukkit dependencies so every rule is unit-testable.
 * <p>
 * Threading: every method must be called from the server main thread (or a single test thread).
 */
public final class GameEngine {
    private volatile GameContent content;
    private final LongSupplier clock;
    private volatile BigDecimal eventMultiplier = BigDecimal.ONE;
    private volatile long eventEndsAt;

    public GameEngine(GameContent content, LongSupplier clock) {
        this.content = content;
        this.clock = clock;
        this.network = new Network(this);
        this.lab = new Lab(this);
    }

    /** Quantum Laboratory (post-Ascension experiments). */
    public final Lab lab;

    /** Production Network (post-Prestige resource conversion). */
    public final Network network;

    public GameContent content() { return content; }
    public void content(GameContent c) { this.content = c; }
    public long now() { return clock.getAsLong(); }

    // ============================================================================ events

    public void startEvent(BigDecimal multiplier, long durationMs) {
        eventMultiplier = multiplier.signum() > 0 ? multiplier : BigDecimal.ONE;
        eventEndsAt = now() + durationMs;
    }

    public void stopEvent() { eventEndsAt = 0; eventMultiplier = BigDecimal.ONE; }

    public BigDecimal eventMultiplier() { return now() < eventEndsAt ? eventMultiplier : BigDecimal.ONE; }

    public long eventRemainingMs() { return Math.max(0, eventEndsAt - now()); }

    // ============================================================================ new players

    /** Initializes a brand-new profile: one starting generator, timers set. */
    public void initializeNew(PlayerData d) {
        long t = now();
        d.firstJoin(t);
        d.runStart(t);
        d.lastSeen(t);
        d.owned(content.settings.startingGenerator(), content.settings.startingAmount());
    }

    /** Repairs data that references content which no longer exists and clamps invalid values. */
    public List<String> sanitize(PlayerData d) {
        List<String> fixes = new ArrayList<>();
        GameContent c = content;
        for (String g : List.copyOf(d.generators().keySet())) {
            GeneratorDef def = c.generatorById.get(g);
            if (def == null) { d.owned(g, 0); fixes.add("removed unknown generator " + g); }
            else if (d.owned(g) > def.maxOwned()) { d.owned(g, def.maxOwned()); fixes.add("clamped generator " + g); }
        }
        for (String u : List.copyOf(d.upgrades().keySet())) {
            UpgradeDef def = c.upgradeById.get(u);
            if (def == null) { d.level(u, 0); fixes.add("removed unknown upgrade " + u); }
            else if (def.maxLevel() > 0 && d.level(u) > def.maxLevel()) { d.level(u, def.maxLevel()); fixes.add("clamped upgrade " + u); }
        }
        d.achievements().removeIf(a -> {
            boolean unknown = !c.achievementById.containsKey(a);
            if (unknown) fixes.add("removed unknown achievement " + a);
            return unknown;
        });
        // migration: Ascension now scores the cores earned during the current ascension only
        if (!d.counters().containsKey("cores_since_ascension") && d.counter("cores_since_singularity").signum() > 0) {
            d.counter("cores_since_ascension", d.counterLong("ascension_count") == 0 ? d.counter("cores_since_singularity") : BigDecimal.ZERO);
            d.counter("shards_claimed", BigDecimal.ZERO);
            fixes.add("seeded cores_since_ascension");
        }
        if (d.runStart() <= 0) d.runStart(now());
        if (d.firstJoin() <= 0) d.firstJoin(now());
        if (d.totalOwned() == 0 && d.counter(PlayerData.C_PURCHASES).signum() == 0)
            d.owned(c.settings.startingGenerator(), c.settings.startingAmount());
        return fixes;
    }

    // ============================================================================ stats / income

    public StatSheet computeStats(PlayerData d) {
        GameContent c = content;
        StatSheet s = new StatSheet();
        String focus = d.settingOr(SPEC_FOCUS, "");
        double bonus = c.specSettings.focusBonus();
        for (Map.Entry<String, Integer> e : d.upgrades().entrySet()) {
            UpgradeDef u = c.upgradeById.get(e.getKey());
            if (u == null) continue;
            boolean focused = u.tree().equals(SPEC_TREE) && focus.equals(u.branch());
            for (Effect ef : u.effects()) s.apply(focused ? focusScaled(ef, bonus) : ef, e.getValue());
        }
        var experiment = c.experimentById.get(d.settingOr(Lab.ACTIVE, ""));
        if (experiment != null) for (Effect ef : experiment.effects()) s.apply(ef, 1);   // experiment rules
        return s;
    }

    // ============================================================================ specializations

    public static final String SPEC_TREE = "specialization";
    public static final String SPEC_FOCUS = "spec.focus";

    /**
     * Focus-path effects are stronger: ADD x(1+bonus); MULT ^(1+bonus) when it is a boost (&gt; 1) or a discount
     * (&lt; 1 on a cost stat). Penalties (cost MULT &gt; 1) are NOT amplified. Flags are unchanged.
     */
    static Effect focusScaled(Effect ef, double bonus) {
        return switch (ef.mode()) {
            case FLAG -> ef;
            case ADD -> new Effect(ef.stat(), Effect.Mode.ADD, ef.value() * (1 + bonus));
            case MULT -> {
                boolean penalty = ef.stat().startsWith("cost.") ? ef.value() > 1 : ef.value() < 1;
                yield penalty ? ef : new Effect(ef.stat(), Effect.Mode.MULT, Math.pow(ef.value(), 1 + bonus));
            }
        };
    }

    public boolean specUnlocked(PlayerSession s) { return meets(s, content.specSettings.unlock()); }

    /** Chosen focus path id, or null. */
    public String specFocus(PlayerSession s) {
        String f = s.data.settingOr(SPEC_FOCUS, "");
        return content.specPaths.containsKey(f) ? f : null;
    }

    /** Cores spent on specialization nodes (what a refocus refunds from). */
    public BigDecimal specSpent(PlayerSession s) {
        BigDecimal total = BigDecimal.ZERO;
        for (UpgradeDef u : content.tree(SPEC_TREE)) {
            int lvl = s.data.level(u.id());
            for (int k = 0; k < lvl; k++) total = BigMath.add(total, Economy.upgradeCost(u, k, specCostMultiplier(s.data, u)));
        }
        return total;
    }

    /** Refund a change of focus would give right now. */
    public BigDecimal refocusRefund(PlayerSession s) {
        return BigMath.normalize(BigMath.mul(specSpent(s), BigMath.of(content.specSettings.refocusRefund()))).setScale(0, java.math.RoundingMode.FLOOR);
    }

    /**
     * Sets the focus path. The first choice is free; changing it resets every specialization node and refunds
     * refocus-refund of the cores spent. Returns OK, LOCKED (not unlocked), INVALID (unknown/same path).
     */
    public Status setSpecFocus(PlayerSession s, String path) {
        if (!specUnlocked(s)) return Status.LOCKED;
        if (path == null || !content.specPaths.containsKey(path) || path.equals(specFocus(s))) return Status.INVALID;
        if (specFocus(s) != null) {
            BigDecimal refund = refocusRefund(s);
            for (UpgradeDef u : content.tree(SPEC_TREE)) s.data.level(u.id(), 0);
            if (refund.signum() > 0) s.data.addBalance(Currency.ENERGY_CORES, refund);
            s.data.incCounter("spec_refocus_count");
        }
        s.data.setting(SPEC_FOCUS, path);
        s.statsDirty = true;
        refresh(s);
        return Status.OK;
    }

    private BigDecimal specCostMultiplier(PlayerData d, UpgradeDef u) {
        String focus = d.settingOr(SPEC_FOCUS, "");
        return !focus.isEmpty() && !focus.equals(u.branch()) ? BigMath.of(content.specSettings.offPathCost()) : BigDecimal.ONE;
    }

    /** Rebuilds stats if needed and recomputes income. Cheap enough to run every production tick. */
    public void refresh(PlayerSession s) {
        if (s.statsDirty) {
            s.stats = computeStats(s.data);
            s.statsDirty = false;
        }
        recomputeIncome(s);
    }

    void recomputeIncome(PlayerSession s) {
        GameContent c = content;
        PlayerData d = s.data;
        StatSheet st = s.stats;
        BigDecimal raw = BigDecimal.ZERO;
        double synergy = st.additive("quantum.synergy") + st.additive("spec.chain");
        double milestoneBonus = st.additive("spec.milestone");
        double resonance = st.additive("lab.resonance");
        BigDecimal resonanceMult = resonance > 0 && d.owned("basic") >= 50
                ? BigMath.pow(BigMath.of(1 + resonance * 50), d.owned("basic") / 50) : BigDecimal.ONE;
        long prevOwned = 0;
        s.generatorIncome.clear();
        for (GeneratorDef g : c.generators) {
            long owned = lab.generatorBlocked(s, g.id()) ? 0 : d.owned(g.id());   // experiment rule: idle
            BigDecimal typeMult = BigMath.mul(st.multiplier("production.gen." + g.id()), st.multiplier("production.generators"));
            if (synergy > 0 && prevOwned > 0) {
                typeMult = BigMath.mul(typeMult, BigMath.of(1 + synergy * Math.floor(prevOwned / 10.0)));
            }
            if (resonanceMult.compareTo(BigDecimal.ONE) > 0) typeMult = BigMath.mul(typeMult, resonanceMult);
            BigDecimal out = Economy.generatorOutput(g, owned, typeMult, milestoneBonus);
            if (out.signum() > 0) s.generatorIncome.put(g.id(), out);
            raw = BigMath.add(raw, out);
            prevOwned = owned;
        }
        BigDecimal global = globalMultiplier(s);
        s.rawIncome = BigMath.normalize(raw);
        s.globalMultiplier = global;
        double divert = Math.max(0, network.divert(s) - st.additive("lab.free_divert"));   // Entangled Supply: free share
        BigDecimal kept = divert > 0 ? BigMath.mul(raw, BigMath.of(1 - divert)) : raw;   // diverted share feeds the network
        s.income = BigMath.normalize(BigMath.mul(kept, global));
        // per-generator display values include the global multiplier
        s.generatorIncome.replaceAll((k, v) -> BigMath.normalize(BigMath.mul(v, global)));
        double storageSec = c.settings.storageSeconds() + st.additive("storage.seconds");
        s.storageCap = BigMath.normalize(BigMath.mul(s.income, BigMath.of(Math.max(10, storageSec))));
        if (s.income.compareTo(d.counter(PlayerData.C_HIGHEST_INCOME)) > 0) d.counter(PlayerData.C_HIGHEST_INCOME, s.income);
        // research points
        if (c.researchPoints.unlock().test(k -> metric(s, k)) && s.income.signum() > 0) {
            double rate = (c.researchPoints.base() + c.researchPoints.perLogIncome() * BigMath.log10(s.income.add(BigDecimal.ONE)))
                    * st.multiplier("research.speed").doubleValue();
            s.researchRate = BigMath.of(Math.max(0, rate));
        } else s.researchRate = BigDecimal.ZERO;
    }

    public BigDecimal globalMultiplier(PlayerSession s) {
        GameContent c = content;
        PlayerData d = s.data;
        StatSheet st = s.stats;
        BigDecimal m = st.multiplier("production.global");
        BigDecimal cores = d.balance(Currency.ENERGY_CORES);
        if (cores.signum() > 0) {
            double perCore = (c.settings.coreBonusPercent() + st.additive("prestige.core_bonus")) / 100.0;
            // diminishing returns: bonus = perCore * cores^exponent (exponent 1 = linear)
            double exp = c.settings.coreBonusExponent();
            BigDecimal effective = exp == 1 ? cores : BigMath.powReal(cores, exp);
            m = BigMath.mul(m, BigMath.add(BigDecimal.ONE, BigMath.mul(effective, BigMath.of(perCore))));
        }
        double observer = st.additive("lab.observer");
        if (observer > 0 && lab.active(s) == null) m = BigMath.mul(m, BigMath.of(1 + observer));
        double holding = network.holdingMultiplier(s, "production");
        if (holding > 1) m = BigMath.mul(m, BigMath.of(holding));
        double cells = network.cellMultiplier(s);
        if (cells > 1) m = BigMath.mul(m, BigMath.of(cells));
        double automated = st.additive("spec.automated");
        if (automated > 0 && st.has("unlock.auto_buy")) m = BigMath.mul(m, BigMath.of(1 + automated));
        BigDecimal dm = d.balance(Currency.DARK_MATTER);
        if (dm.signum() > 0) m = BigMath.mul(m, Economy.dimensionalMultiplier(dm, dimensionExponent(s)));
        double momentum = st.additive("quantum.momentum");
        if (momentum > 0) {
            double minutes = Math.max(0, (now() - d.runStart()) / 60000.0);
            m = BigMath.mul(m, BigMath.of(1 + momentum * Math.log10(1 + minutes)));
        }
        if (now() < d.overclockUntil()) m = BigMath.mul(m, BigMath.of(overclockMultiplier(s)));
        m = BigMath.mul(m, eventMultiplier());
        return m;
    }

    public double dimensionExponent(PlayerSession s) {
        return content.dimensionBaseExponent + s.stats.additive("dimension.exponent");
    }

    public double overclockMultiplier(PlayerSession s) {
        return content.settings.overclockMultiplier() + s.stats.additive("overclock.power");
    }

    public BigDecimal dimensionalMultiplier(PlayerSession s) {
        return Economy.dimensionalMultiplier(s.data.balance(Currency.DARK_MATTER), dimensionExponent(s));
    }

    // ============================================================================ metrics

    /** Resolves a requirement key against the player's progression. Unknown keys fall back to counters. */
    /** 0..1 progress toward a requirement (the least-complete ">=" condition; others count as met or not). */
    public double progress(PlayerSession s, com.infinite.model.Requirement r) {
        if (r.isEmpty() || r.test(k -> metric(s, k))) return 1;
        double worst = 1;
        for (var c : r.conditions()) {
            BigDecimal have = metric(s, c.key());
            if (c.test(have)) continue;
            double f = c.op().startsWith(">") && c.value().signum() > 0 ? Math.min(1, have.doubleValue() / c.value().doubleValue()) : 0;
            worst = Math.min(worst, Double.isFinite(f) ? f : 0);
        }
        return worst;
    }

    public BigDecimal metric(PlayerSession s, String key) {
        PlayerData d = s.data;
        GameContent c = content;
        String k = key.toLowerCase(Locale.ROOT);
        int colon = k.indexOf(':');
        if (colon > 0) {
            String type = k.substring(0, colon), arg = k.substring(colon + 1);
            return switch (type) {
                case "gen" -> BigDecimal.valueOf(d.owned(arg));
                case "upgrade" -> BigDecimal.valueOf(d.level(arg));
                case "counter" -> d.counter(arg);
                case "flag" -> s.stats.has(arg) ? BigDecimal.ONE : BigDecimal.ZERO;
                case "cosmic" -> d.cosmicAmount(arg);
                case "achievement" -> d.hasAchievement(arg) ? BigDecimal.ONE : BigDecimal.ZERO;
                case "research_branch" -> branchComplete(d, arg) ? BigDecimal.ONE : BigDecimal.ZERO;
                case "currency" -> d.balance(Currency.parse(arg));
                default -> BigDecimal.ZERO;
            };
        }
        return switch (k) {
            case "cells", "energy_cells" -> d.balance(Currency.ENERGY_CELLS);
            case "particles", "quantum_particles" -> d.balance(Currency.QUANTUM_PARTICLES);
            case "cash" -> d.cash();
            case "income" -> s.income;
            case "uncollected" -> d.uncollected();
            case "lifetime", "lifetime_earnings" -> d.counter(PlayerData.C_LIFETIME);
            case "run_earnings" -> d.counter(PlayerData.C_RUN);
            case "generators", "generators_owned" -> BigDecimal.valueOf(d.totalOwned());
            case "generator_types" -> BigDecimal.valueOf(d.generators().size());
            case "purchases" -> d.counter(PlayerData.C_PURCHASES);
            case "upgrades" -> d.counter(PlayerData.C_UPGRADES);
            case "achievements" -> BigDecimal.valueOf(d.achievements().size());
            case "playtime", "playtime_hours" -> k.equals("playtime") ? d.counter(PlayerData.C_PLAYTIME)
                    : d.counter(PlayerData.C_PLAYTIME).divide(BigDecimal.valueOf(3600), 2, RoundingMode.DOWN);
            case "cores", "energy_cores" -> d.balance(Currency.ENERGY_CORES);
            case "shards", "quantum_shards" -> d.balance(Currency.QUANTUM_SHARDS);
            case "essence", "cosmic_essence" -> d.balance(Currency.COSMIC_ESSENCE);
            case "research_points", "rp" -> d.balance(Currency.RESEARCH_POINTS);
            case "dark_matter" -> d.balance(Currency.DARK_MATTER);
            case "research_completed" -> BigDecimal.valueOf(c.tree("research").stream()
                    .filter(u -> u.maxLevel() > 0 && d.level(u.id()) >= u.maxLevel()).count());
            default -> d.counter(k);
        };
    }

    public boolean meets(PlayerSession s, Requirement r) {
        return r.isEmpty() || r.test(k -> metric(s, k));
    }

    public boolean branchComplete(PlayerData d, String branch) {
        List<UpgradeDef> nodes = content.researchBranch(branch);
        if (nodes.isEmpty()) return false;
        for (UpgradeDef u : nodes) if (u.maxLevel() <= 0 || d.level(u.id()) < u.maxLevel()) return false;
        return true;
    }

    // ============================================================================ generators

    public enum Status { OK, NOT_ENOUGH, LOCKED, MAXED, INVALID, COOLDOWN, PREREQUISITE }

    public record Purchase(Status status, long quantity, BigDecimal cost) {
        static Purchase of(Status s) { return new Purchase(s, 0, BigDecimal.ZERO); }
    }

    public boolean generatorUnlocked(PlayerSession s, GeneratorDef g) {
        if (lab.generatorBlocked(s, g.id())) return false;   // experiment rule (only some generators)
        return s.data.owned(g.id()) > 0 || meets(s, g.unlock());
    }

    public BigDecimal generatorCostMultiplier(PlayerSession s, GeneratorDef g) {
        return BigMath.mul(s.stats.multiplier("cost.generators"), s.stats.multiplier("cost.gen." + g.id()));
    }

    public boolean bulkUnlocked(PlayerSession s, String mode) {
        Requirement r = content.settings.bulkRequirements().get(mode.toLowerCase(Locale.ROOT));
        return r == null || meets(s, r);
    }

    /** Quantity and price a purchase in the given mode would have right now. */
    public Purchase quote(PlayerSession s, GeneratorDef g, String mode) {
        long owned = s.data.owned(g.id());
        long room = g.maxOwned() - owned;
        if (room <= 0) return Purchase.of(Status.MAXED);
        BigDecimal mult = generatorCostMultiplier(s, g);
        long qty;
        if (mode.equalsIgnoreCase("max")) {
            qty = Economy.maxAffordable(g, owned, s.data.cash(), mult, room);
            if (qty == 0) return new Purchase(Status.NOT_ENOUGH, 1, Economy.bulkCost(g, owned, 1, mult));
        } else {
            try { qty = Long.parseLong(mode); } catch (NumberFormatException e) { return Purchase.of(Status.INVALID); }
            if (qty <= 0) return Purchase.of(Status.INVALID);
            qty = Math.min(qty, room);
        }
        BigDecimal cost = Economy.bulkCost(g, owned, qty, mult);
        double bulk = Math.min(0.4, s.stats.additive("spec.bulk_discount"));
        if (bulk > 0 && qty >= 10) cost = BigMath.normalize(BigMath.mul(cost, BigMath.of(1 - bulk)));
        return new Purchase(s.data.cash().compareTo(cost) >= 0 ? Status.OK : Status.NOT_ENOUGH, qty, cost);
    }

    /** Server-authoritative purchase: validates unlock, bulk mode, funds, and applies atomically. */
    public Purchase buyGenerator(PlayerSession s, String genId, String mode) {
        GeneratorDef g = content.generatorById.get(genId);
        if (g == null) return Purchase.of(Status.INVALID);
        if (!generatorUnlocked(s, g)) return Purchase.of(Status.LOCKED);
        if (!bulkUnlocked(s, mode)) return Purchase.of(Status.LOCKED);
        Purchase q = quote(s, g, mode);
        if (q.status() != Status.OK) return q;
        if (!s.data.trySpend(Currency.CASH, q.cost())) return new Purchase(Status.NOT_ENOUGH, q.quantity(), q.cost());
        s.data.owned(g.id(), s.data.owned(g.id()) + q.quantity());
        s.data.addCounter(PlayerData.C_PURCHASES, BigDecimal.valueOf(q.quantity()));
        double refund = Math.min(0.5, s.stats.additive("spec.refund"));
        if (refund > 0) s.data.addBalance(Currency.CASH, BigMath.normalize(BigMath.mul(q.cost(), BigMath.of(refund))));   // not counted as earnings
        recomputeIncome(s);
        return q;
    }

    // ============================================================================ upgrades (all trees)

    public BigDecimal upgradeCostMultiplier(PlayerSession s, UpgradeDef u) {
        BigDecimal m = s.stats.multiplier("cost." + u.tree());
        return u.tree().equals(SPEC_TREE) ? BigMath.mul(m, specCostMultiplier(s.data, u)) : m;
    }

    public BigDecimal upgradeCost(PlayerSession s, UpgradeDef u) {
        return Economy.upgradeCost(u, s.data.level(u.id()), upgradeCostMultiplier(s, u));
    }

    public boolean prerequisitesMet(PlayerSession s, UpgradeDef u) {
        for (var e : u.prerequisites().entrySet()) {
            if (s.data.level(e.getKey()) >= e.getValue()) continue;
            UpgradeDef pre = content.upgradeById.get(e.getKey());
            // a feature unlock owned through a higher layer counts as having bought it
            if (pre != null && pre.maxLevel() == 1 && grantedElsewhere(s, pre) != null) continue;
            return false;
        }
        return true;
    }

    public boolean upgradeVisible(PlayerSession s, UpgradeDef u) {
        if (u.tree().equals(SPEC_TREE) && (!specUnlocked(s) || specFocus(s) == null)) return s.data.level(u.id()) > 0;
        return s.data.level(u.id()) > 0 || meets(s, u.unlock());
    }

    /**
     * If every effect of {@code u} is a feature flag that another upgrade the player owns (research, Energy
     * Shop, ...) already grants, returns that upgrade; buying {@code u} would do nothing. Otherwise null.
     */
    public UpgradeDef grantedElsewhere(PlayerSession s, UpgradeDef u) {
        if (u.effects().isEmpty() || s.data.level(u.id()) > 0) return null;
        UpgradeDef source = null;
        for (com.infinite.model.Effect ef : u.effects()) {
            if (ef.mode() != com.infinite.model.Effect.Mode.FLAG) return null;
            UpgradeDef found = null;
            for (UpgradeDef o : content.upgradeById.values()) {
                if (o == u || s.data.level(o.id()) <= 0) continue;
                for (com.infinite.model.Effect oe : o.effects())
                    if (oe.mode() == com.infinite.model.Effect.Mode.FLAG && oe.stat().equals(ef.stat())) { found = o; break; }
                if (found != null) break;
            }
            if (found == null) return null;
            source = found;
        }
        return source;
    }

    public Status upgradeStatus(PlayerSession s, UpgradeDef u) {
        int lvl = s.data.level(u.id());
        if (u.isMaxed(lvl)) return Status.MAXED;
        if (u.tree().equals("upgrades") && lab.cashUpgradesBlocked(s)) return Status.LOCKED;   // experiment rule
        if (grantedElsewhere(s, u) != null) return Status.MAXED;   // feature already unlocked by a higher layer
        if (!upgradeVisible(s, u)) return Status.LOCKED;
        if (!prerequisitesMet(s, u)) return Status.PREREQUISITE;
        return s.data.balance(u.currency()).compareTo(upgradeCost(s, u)) >= 0 ? Status.OK : Status.NOT_ENOUGH;
    }

    public Purchase buyUpgrade(PlayerSession s, String id) {
        UpgradeDef u = content.upgradeById.get(id);
        if (u == null) return Purchase.of(Status.INVALID);
        Status st = upgradeStatus(s, u);
        if (st != Status.OK) return Purchase.of(st);
        BigDecimal cost = upgradeCost(s, u);
        if (!s.data.trySpend(u.currency(), cost)) return Purchase.of(Status.NOT_ENOUGH);
        s.data.level(u.id(), s.data.level(u.id()) + 1);
        s.data.incCounter(PlayerData.C_UPGRADES);
        s.statsDirty = true;
        refresh(s);
        return new Purchase(Status.OK, 1, cost);
    }

    // ============================================================================ production tick

    /**
     * Advances the player's economy by {@code dt} seconds: cash production (into storage or directly with
     * auto-collect), research points, the cosmic generator chain, prestige echo and playtime.
     */
    public void tick(PlayerSession s, double dt) {
        if (dt <= 0) return;
        PlayerData d = s.data;
        refresh(s);
        BigDecimal produced = BigMath.mul(s.income, BigMath.of(dt));
        if (produced.signum() > 0) {
            if (autoCollectActive(s)) {
                earn(d, produced);
                BigDecimal stored = d.uncollected();
                if (stored.signum() > 0) { earn(d, stored); d.uncollected(BigDecimal.ZERO); }
            } else {
                BigDecimal cap = s.storageCap;
                BigDecimal next = BigMath.min(BigMath.add(d.uncollected(), produced), cap);
                if (next.compareTo(d.uncollected()) > 0) d.uncollected(next);
            }
        }
        if (s.researchRate.signum() > 0) {
            double gain = s.researchRate.doubleValue() * dt + s.rpFraction;
            long whole = (long) Math.floor(gain);
            s.rpFraction = gain - whole;
            if (whole > 0) d.addBalance(Currency.RESEARCH_POINTS, BigDecimal.valueOf(whole));
        }
        tickCosmic(s, dt);
        network.tick(s, dt);
        lab.tick(s, dt);
        double echo = s.stats.additive("quantum.echo");
        if (echo > 0) {
            s.echoTimer += dt;
            if (s.echoTimer >= 60) {
                s.echoTimer = 0;
                LayerDef first = content.layers.getFirst();
                BigDecimal pending = pendingReward(s, first);
                BigDecimal grant = BigMath.floor(BigMath.mul(pending, BigMath.of(Math.min(1, echo))));
                if (grant.signum() > 0) grantLayerCurrency(d, first, grant);
            }
        }
        d.addCounter(PlayerData.C_PLAYTIME, BigMath.of(dt));
    }

    private void tickCosmic(PlayerSession s, double dt) {
        List<CosmicGeneratorDef> list = content.cosmicGenerators;
        if (list.isEmpty()) return;
        PlayerData d = s.data;
        BigDecimal mult = BigMath.mul(BigMath.mul(s.stats.multiplier("cosmic.production"), BigMath.of(network.holdingMultiplier(s, "cosmic.production"))), BigMath.of(dt));
        // lowest tier first so freshly produced units start producing next tick (stable ordering)
        for (CosmicGeneratorDef g : list) {
            BigDecimal amount = d.cosmicAmount(g.id());
            if (amount.signum() <= 0) continue;
            BigDecimal out = BigMath.mul(BigMath.mul(amount, g.production()), mult);
            if (out.signum() <= 0) continue;
            if (g.tier() == 1) d.addBalance(Currency.DARK_MATTER, out);
            else {
                for (CosmicGeneratorDef lower : list) {
                    if (lower.tier() == g.tier() - 1) { d.cosmicAmount(lower.id(), BigMath.add(d.cosmicAmount(lower.id()), out)); break; }
                }
            }
        }
    }

    public boolean autoCollectActive(PlayerSession s) {
        return automationUnlocked(s, "auto-collect") && s.data.settingBool("auto.auto-collect", true);
    }

    /** Records earned cash in balance and all lifetime counters. */
    public void earn(PlayerData d, BigDecimal amount) {
        if (amount.signum() <= 0) return;
        d.cash(BigMath.add(d.cash(), amount));
        d.addCounter(PlayerData.C_LIFETIME, amount);
        d.addCounter(PlayerData.C_SINCE_ASCENSION, amount);
        d.addCounter(PlayerData.C_RUN, amount);
    }

    /** Manual collect of stored production. Returns amount credited (with collect bonus). */
    public BigDecimal collect(PlayerSession s) {
        PlayerData d = s.data;
        BigDecimal stored = d.uncollected();
        if (stored.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal amount = BigMath.normalize(BigMath.mul(stored, s.stats.multiplier("collect.bonus")));
        d.uncollected(BigDecimal.ZERO);
        earn(d, amount);
        d.incCounter(PlayerData.C_COLLECTS);
        return amount;
    }

    // ============================================================================ automation

    public boolean automationUnlocked(PlayerSession s, String id) {
        GameContent.AutomationDef def = content.automation.get(id);
        if (def == null) return false;
        if (def.unlockAny().isEmpty()) return true;
        for (Requirement r : def.unlockAny()) if (meets(s, r)) return true;
        return false;
    }

    // ============================================================================ reset layers

    public BigDecimal layerGainMultiplier(PlayerSession s, LayerDef l) {
        return s.stats.multiplier("gain." + l.id());
    }

    public BigDecimal pendingReward(PlayerSession s, LayerDef l) {
        PlayerData d = s.data;
        return Economy.layerReward(l, d.counter(l.metricCounter()), d.counter(l.claimedCounter()), layerGainMultiplier(s, l));
    }

    /**
     * Balance changes can leave a profile having claimed more than the current formula would ever pay,
     * which silently blocks all future rewards. Lower the claim to the current total (never grants anything).
     */
    public void clampClaims(PlayerSession s) {
        PlayerData d = s.data;
        for (LayerDef l : content.layers) {
            BigDecimal total = Economy.layerTotal(l, d.counter(l.metricCounter()), layerGainMultiplier(s, l));
            if (d.counter(l.claimedCounter()).compareTo(total) > 0) d.counter(l.claimedCounter(), total);
        }
    }

    public boolean layerUnlocked(PlayerSession s, LayerDef l) {
        if (s.data.counter(l.countKey()).signum() > 0) return true;
        return prerequisiteLayersMet(s, l) && meets(s, l.unlock());
    }

    /** Every layer in requires-layers performed at least once. */
    public boolean prerequisiteLayersMet(PlayerSession s, LayerDef l) {
        for (String pre : l.requiresLayers()) if (s.data.counter(pre + "_count").signum() <= 0) return false;
        return true;
    }

    /** True once the player has performed this layer or holds its currency (shows its systems/shop). */
    public boolean layerReached(PlayerSession s, LayerDef l) {
        return s.data.counter(l.countKey()).signum() > 0 || s.data.balance(l.currency()).signum() > 0;
    }

    /** Highest layer performed at least once (by order), or null. */
    public LayerDef highestLayer(PlayerSession s) {
        LayerDef best = null;
        for (LayerDef l : content.layers) if (s.data.counter(l.countKey()).signum() > 0) best = l;
        return best;
    }

    /** Metric value needed for the next whole unit of reward. */
    public BigDecimal nextRewardAt(PlayerSession s, LayerDef l) {
        PlayerData d = s.data;
        BigDecimal mult = layerGainMultiplier(s, l);
        BigDecimal total = Economy.layerTotal(l, d.counter(l.metricCounter()), mult);
        BigDecimal target = BigMath.max(total, d.counter(l.claimedCounter())).add(BigDecimal.ONE);
        BigDecimal minTarget = d.counter(l.claimedCounter()).add(l.minimumReward());
        return Economy.metricForTotal(l, BigMath.max(target, minTarget), mult);
    }

    public record ResetResult(Status status, BigDecimal reward) {}

    /**
     * Performs a reset. The reward is computed and credited, the claimed counter is advanced, and the
     * configured state is wiped — all in one main-thread call, so it can never be paid twice.
     */
    public ResetResult performReset(PlayerSession s, String layerId) {
        LayerDef l = content.layer(layerId);
        if (l == null) return new ResetResult(Status.INVALID, BigDecimal.ZERO);
        if (!layerUnlocked(s, l)) return new ResetResult(Status.LOCKED, BigDecimal.ZERO);
        BigDecimal reward = pendingReward(s, l);
        if (reward.compareTo(l.minimumReward()) < 0 || reward.signum() <= 0) return new ResetResult(Status.NOT_ENOUGH, reward);
        PlayerData d = s.data;
        // snapshot keep-modifiers before wiping trees
        StatSheet st = s.stats;
        // apply resets first, then credit (so resetting a currency never wipes the new reward)
        applyResets(s, l, st);
        d.setting(Lab.ACTIVE, "");   // any layer reset ends a running experiment
        grantLayerCurrency(d, l, reward);
        d.incCounter(l.id() + "_count");
        if (reward.compareTo(d.counter(l.id() + "_best")) > 0) d.counter(l.id() + "_best", reward);
        s.statsDirty = true;
        refresh(s);
        return new ResetResult(Status.OK, reward);
    }

    private void grantLayerCurrency(PlayerData d, LayerDef l, BigDecimal reward) {
        d.addBalance(l.currency(), reward);
        d.addCounter(l.claimedCounter(), reward);
        for (String c : l.gainCounters()) d.addCounter(c, reward);
    }

    private void applyResets(PlayerSession s, LayerDef l, StatSheet st) { applyResets(s, l.resets(), st); }

    /** Applies a list of reset targets (same syntax as a layer's 'resets'). */
    void applyResets(PlayerSession s, List<String> resets, StatSheet st) {
        PlayerData d = s.data;
        GameContent c = content;
        for (String target : resets) {
            String t = target.trim();
            String lower = t.toLowerCase(Locale.ROOT);
            if (lower.equals("cash")) d.cash(BigDecimal.ZERO);
            else if (lower.equals("uncollected")) d.uncollected(BigDecimal.ZERO);
            else if (lower.equals("generators")) {
                double retain = Math.min(0.9, Math.max(0, st.additive("retain.generators")));
                for (GeneratorDef g : c.generators) {
                    long keep = (long) Math.floor(d.owned(g.id()) * retain);
                    d.owned(g.id(), keep);
                }
                if (d.owned(c.settings.startingGenerator()) < c.settings.startingAmount())
                    d.owned(c.settings.startingGenerator(), c.settings.startingAmount());
            } else if (lower.startsWith("tree:")) {
                String tree = lower.substring(5);
                if (st.has("keep.tree." + tree)) continue;
                for (UpgradeDef u : c.tree(tree)) d.level(u.id(), 0);
            } else if (lower.startsWith("currency:")) {
                d.setBalance(Currency.parse(t.substring(9)), BigDecimal.ZERO);
            } else if (lower.startsWith("counter:")) {
                d.counter(t.substring(8), BigDecimal.ZERO);
            } else if (lower.equals("cosmic")) {
                for (String k : List.copyOf(d.cosmicAmounts().keySet())) d.cosmicAmount(k, BigDecimal.ZERO);
                for (String k : List.copyOf(d.cosmicBoughtMap().keySet())) d.cosmicBought(k, 0);
            } else if (lower.equals("run")) {
                d.runStart(now());
                d.counter(PlayerData.C_RUN, BigDecimal.ZERO);
            } else if (lower.equals("overclock")) {
                d.overclockUntil(0);
                d.overclockReadyAt(0);
            }
        }
    }

    // ============================================================================ cosmic generators

    public BigDecimal cosmicCost(PlayerSession s, CosmicGeneratorDef g, long qty) {
        long bought = s.data.cosmicBought(g.id());
        BigDecimal r = g.growth();
        BigDecimal first = BigMath.mul(BigMath.mul(g.baseCost(), BigMath.pow(r, bought)), s.stats.multiplier("cost.cosmic"));
        BigDecimal series = BigMath.div(BigMath.pow(r, qty).subtract(BigDecimal.ONE, BigMath.MC), r.subtract(BigDecimal.ONE));
        return BigMath.normalize(BigMath.mul(first, series)).setScale(0, RoundingMode.CEILING);
    }

    public Purchase buyCosmic(PlayerSession s, String id, long qty) {
        CosmicGeneratorDef g = content.cosmicGenerators.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
        if (g == null || qty <= 0 || qty > 10_000) return Purchase.of(Status.INVALID);
        if (!meets(s, g.unlock())) return Purchase.of(Status.LOCKED);
        BigDecimal cost = cosmicCost(s, g, qty);
        if (!s.data.trySpend(Currency.COSMIC_ESSENCE, cost)) return new Purchase(Status.NOT_ENOUGH, qty, cost);
        s.data.cosmicBought(g.id(), s.data.cosmicBought(g.id()) + qty);
        s.data.cosmicAmount(g.id(), BigMath.add(s.data.cosmicAmount(g.id()), BigDecimal.valueOf(qty)));
        return new Purchase(Status.OK, qty, cost);
    }

    // ============================================================================ overclock

    public Status activateOverclock(PlayerSession s) {
        if (!s.stats.has("unlock.overclock")) return Status.LOCKED;
        long t = now();
        if (t < s.data.overclockReadyAt()) return Status.COOLDOWN;
        long duration = (long) ((content.settings.overclockDurationSec() + s.stats.additive("overclock.duration")) * 1000);
        long cooldown = (long) Math.max(60, content.settings.overclockCooldownSec() - s.stats.additive("overclock.cooldown_reduction")) * 1000;
        s.data.overclockUntil(t + duration);
        s.data.overclockReadyAt(t + cooldown);
        recomputeIncome(s);
        return Status.OK;
    }

    // ============================================================================ offline

    public record OfflineResult(BigDecimal amount, long seconds, long cappedSeconds) {}

    public long offlineCapSeconds(PlayerSession s) {
        return (long) ((content.settings.offlineCapHours() + s.stats.additive("offline.hours")) * 3600);
    }

    public double offlineEfficiency(PlayerSession s) {
        return Math.min(2.0, content.settings.offlineEfficiency() + s.stats.additive("offline.efficiency"));
    }

    /**
     * Called once when the profile is attached on join. Uses only server-side timestamps. The elapsed
     * window starts at the later of last logout and last save so a crash can't be counted as offline time
     * while the player was actually online, and lastSeen is advanced immediately so the window can't be
     * claimed twice.
     */
    public OfflineResult computeOffline(PlayerSession s) {
        PlayerData d = s.data;
        long t = now();
        long from = Math.max(d.lastLogout(), d.lastSeen());
        d.lastSeen(t);
        d.markDirty();
        if (!content.settings.offlineEnabled() || from <= 0 || t <= from) return new OfflineResult(BigDecimal.ZERO, 0, 0);
        long elapsed = (t - from) / 1000;
        if (elapsed < content.settings.offlineMinimumSeconds()) return new OfflineResult(BigDecimal.ZERO, elapsed, 0);
        refresh(s);
        // Use the lower of the recorded logout rate and the current rate: guards against an inflated stored rate.
        BigDecimal rate = d.productionAtLogout().signum() > 0 ? BigMath.min(d.productionAtLogout(), s.income) : s.income;
        long cap = offlineCapSeconds(s);
        BigDecimal amount = Economy.offlineEarnings(rate, elapsed, cap, offlineEfficiency(s));
        if (amount.signum() > 0) {
            d.offlinePending(BigMath.add(d.offlinePending(), amount), d.offlinePendingSeconds() + Math.min(elapsed, cap));
        }
        return new OfflineResult(amount, elapsed, Math.min(elapsed, cap));
    }

    /** Credits pending offline earnings exactly once. */
    public BigDecimal claimOffline(PlayerSession s) {
        PlayerData d = s.data;
        BigDecimal amount = d.offlinePending();
        if (amount.signum() <= 0) return BigDecimal.ZERO;
        d.offlinePending(BigDecimal.ZERO, 0);
        earn(d, amount);
        d.addCounter(PlayerData.C_OFFLINE_EARNED, amount);
        return amount;
    }

    /** Records state needed for offline calculation when a player leaves. */
    public void markLogout(PlayerSession s) {
        refresh(s);
        PlayerData d = s.data;
        long t = now();
        // overclock/event boosts are temporary — store the rate without them
        BigDecimal rate = s.income;
        BigDecimal temp = BigDecimal.ONE;
        if (t < d.overclockUntil()) temp = BigMath.mul(temp, BigMath.of(overclockMultiplier(s)));
        temp = BigMath.mul(temp, eventMultiplier());
        if (temp.compareTo(BigDecimal.ONE) > 0) rate = BigMath.div(rate, temp);
        d.productionAtLogout(rate);
        d.lastLogout(t);
        d.lastSeen(t);
    }

    // ============================================================================ achievements

    /** Grants every newly satisfied achievement (achievements give no rewards). Returns the granted definitions. */
    public List<AchievementDef> checkAchievements(PlayerSession s) {
        List<AchievementDef> granted = null;
        PlayerData d = s.data;
        for (AchievementDef a : content.achievements) {
            if (d.hasAchievement(a.id())) continue;
            if (!meets(s, a.requirement())) continue;
            if (!d.grantAchievement(a.id())) continue;
            if (granted == null) granted = new ArrayList<>();
            granted.add(a);
        }
        return granted == null ? List.of() : granted;
    }

    /** Ticks the achievement timer; returns true when a check is due (avoids checking every tick). */
    public boolean achievementCheckDue(PlayerSession s, double dt, double interval) {
        s.achievementTimer += dt;
        if (s.achievementTimer < interval) return false;
        s.achievementTimer = 0;
        return true;
    }

    /** Rate-limits player actions to defeat click spam / macro double purchases. */
    public boolean tryAction(PlayerSession s) {
        long t = now();
        if (t - s.lastAction < content.settings.actionCooldownMs()) return false;
        s.lastAction = t;
        return true;
    }
}
