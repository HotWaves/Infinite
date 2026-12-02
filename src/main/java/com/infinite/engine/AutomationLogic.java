package com.infinite.engine;

import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;

import java.math.BigDecimal;

/**
 * Decision logic for automation features. Pure engine code (no Bukkit), unit tested.
 */
public final class AutomationLogic {
    private final GameEngine engine;

    public AutomationLogic(GameEngine engine) { this.engine = engine; }

    public record AutoBuyResult(int purchases, long units, BigDecimal spent) {}

    /**
     * Spends up to {@code budgetFraction} of current cash on generators.
     * Non-smart: repeatedly buys the generator with the cheapest next unit.
     * Smart: evaluates, per generator, buying up to its next milestone (or max affordable) and picks the
     * option with the highest income gained per cash spent.
     */
    public AutoBuyResult autoBuy(PlayerSession s, double budgetFraction, boolean smart, int maxPurchases) {
        engine.refresh(s);
        BigDecimal budget = BigMath.normalize(BigMath.mul(s.data.cash(), BigMath.of(Math.max(0, Math.min(1, budgetFraction)))));
        int purchases = 0;
        long units = 0;
        BigDecimal spent = BigDecimal.ZERO;
        for (int i = 0; i < maxPurchases; i++) {
            BigDecimal remaining = budget.subtract(spent);
            if (remaining.signum() <= 0) break;
            Choice c = smart ? bestValue(s, remaining) : cheapest(s, remaining);
            if (c == null) break;
            long owned = s.data.owned(c.gen.id());
            BigDecimal cost = Economy.bulkCost(c.gen, owned, c.qty, engine.generatorCostMultiplier(s, c.gen));
            if (cost.compareTo(remaining) > 0 || !s.data.trySpend(com.infinite.model.Currency.CASH, cost)) break;
            s.data.owned(c.gen.id(), owned + c.qty);
            s.data.addCounter(com.infinite.data.PlayerData.C_PURCHASES, BigDecimal.valueOf(c.qty));
            spent = spent.add(cost);
            units += c.qty;
            purchases++;
            engine.recomputeIncome(s);
        }
        return new AutoBuyResult(purchases, units, spent);
    }

    private record Choice(GeneratorDef gen, long qty) {}

    private Choice cheapest(PlayerSession s, BigDecimal budget) {
        GeneratorDef best = null;
        BigDecimal bestCost = null;
        for (GeneratorDef g : engine.content().generators) {
            if (!engine.generatorUnlocked(s, g)) continue;
            long owned = s.data.owned(g.id());
            if (owned >= g.maxOwned()) continue;
            BigDecimal c = Economy.unitCost(g, owned, engine.generatorCostMultiplier(s, g));
            if (c.compareTo(budget) > 0) continue;
            if (bestCost == null || c.compareTo(bestCost) < 0) { best = g; bestCost = c; }
        }
        if (best == null) return null;
        long qty = Math.max(1, Economy.maxAffordable(best, s.data.owned(best.id()), budget,
                engine.generatorCostMultiplier(s, best), Math.min(10, best.maxOwned() - s.data.owned(best.id()))));
        return new Choice(best, qty);
    }

    private Choice bestValue(PlayerSession s, BigDecimal budget) {
        Choice best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (GeneratorDef g : engine.content().generators) {
            if (!engine.generatorUnlocked(s, g)) continue;
            long owned = s.data.owned(g.id());
            long room = g.maxOwned() - owned;
            if (room <= 0) continue;
            BigDecimal mult = engine.generatorCostMultiplier(s, g);
            long affordable = Economy.maxAffordable(g, owned, budget, mult, room);
            if (affordable <= 0) continue;
            long toMilestone = g.milestoneEvery() > 0 ? g.milestoneEvery() - (owned % g.milestoneEvery()) : 1;
            long[] options = toMilestone <= affordable ? new long[]{1, toMilestone} : new long[]{1};
            BigDecimal typeMult = s.generatorIncome(g.id()).signum() > 0 && owned > 0
                    ? BigMath.div(s.generatorIncome(g.id()), Economy.generatorOutput(g, owned, BigDecimal.ONE))
                    : BigMath.mul(s.globalMultiplier(), BigMath.mul(s.stats().multiplier("production.gen." + g.id()), s.stats().multiplier("production.generators")));
            for (long q : options) {
                BigDecimal gain = Economy.generatorOutput(g, owned + q, typeMult).subtract(Economy.generatorOutput(g, owned, typeMult));
                BigDecimal cost = Economy.bulkCost(g, owned, q, mult);
                if (gain.signum() <= 0 || cost.signum() <= 0) continue;
                double score = BigMath.log10(gain) - BigMath.log10(cost);
                if (score > bestScore) { bestScore = score; best = new Choice(g, q); }
            }
        }
        return best;
    }

    /** Buys the cheapest affordable cash upgrade. Returns the bought def or null. */
    public UpgradeDef autoUpgrade(PlayerSession s) {
        UpgradeDef best = null;
        BigDecimal bestCost = null;
        for (UpgradeDef u : engine.content().tree("upgrades")) {
            if (engine.upgradeStatus(s, u) != GameEngine.Status.OK) continue;
            BigDecimal c = engine.upgradeCost(s, u);
            if (bestCost == null || c.compareTo(bestCost) < 0) { best = u; bestCost = c; }
        }
        if (best == null) return null;
        return engine.buyUpgrade(s, best.id()).status() == GameEngine.Status.OK ? best : null;
    }

    /** Should auto-prestige fire? pending >= max(minimum, currentBalance * threshold). */
    public boolean shouldAutoReset(PlayerSession s, LayerDef layer, double threshold, BigDecimal minimum) {
        if (!engine.layerUnlocked(s, layer)) return false;
        BigDecimal pending = engine.pendingReward(s, layer);
        if (pending.compareTo(BigMath.max(minimum, layer.minimumReward())) < 0) return false;
        BigDecimal target = BigMath.mul(s.data.balance(layer.currency()), BigMath.of(threshold));
        return pending.compareTo(target) >= 0;
    }
}
