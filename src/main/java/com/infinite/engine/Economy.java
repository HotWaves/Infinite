package com.infinite.engine;

import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;

import java.math.BigDecimal;

/**
 * Pure economic formulas. No Bukkit dependencies — fully unit tested.
 */
public final class Economy {
    private Economy() {}

    /** Price of the next single unit: base * growth^owned * costMult. */
    public static BigDecimal unitCost(GeneratorDef g, long owned, BigDecimal costMult) {
        return BigMath.normalize(BigMath.mul(BigMath.mul(g.baseCost(), BigMath.pow(g.growth(), owned)), costMult));
    }

    /**
     * Closed-form geometric sum for buying {@code qty} units starting at {@code owned}:
     * base * r^owned * (r^qty - 1) / (r - 1) * costMult.  O(log qty) regardless of quantity.
     */
    public static BigDecimal bulkCost(GeneratorDef g, long owned, long qty, BigDecimal costMult) {
        if (qty <= 0) return BigDecimal.ZERO;
        BigDecimal r = g.growth();
        BigDecimal first = BigMath.mul(BigMath.mul(g.baseCost(), BigMath.pow(r, owned)), costMult);
        BigDecimal series = BigMath.div(BigMath.pow(r, qty).subtract(BigDecimal.ONE, BigMath.MC), r.subtract(BigDecimal.ONE));
        return BigMath.normalize(BigMath.mul(first, series)).setScale(0, java.math.RoundingMode.CEILING);
    }

    /**
     * Largest quantity affordable with {@code budget}, capped at {@code cap}. Estimates in log space then
     * corrects with exact BigDecimal checks, so the result is always exactly affordable.
     */
    public static long maxAffordable(GeneratorDef g, long owned, BigDecimal budget, BigDecimal costMult, long cap) {
        if (cap <= 0 || budget.signum() <= 0) return 0;
        BigDecimal first = BigMath.mul(BigMath.mul(g.baseCost(), BigMath.pow(g.growth(), owned)), costMult);
        if (first.compareTo(budget) > 0) return 0;
        BigDecimal r = g.growth();
        // budget >= first * (r^q - 1)/(r-1)  =>  r^q <= budget*(r-1)/first + 1
        BigDecimal rhs = BigMath.add(BigMath.div(BigMath.mul(budget, r.subtract(BigDecimal.ONE)), first), BigDecimal.ONE);
        double est = BigMath.log10(rhs) / BigMath.log10(r);
        long q = (long) Math.min(Math.floor(est + 1e-9), (double) cap);
        q = Math.max(0, Math.min(q, cap));
        while (q > 0 && bulkCost(g, owned, q, costMult).compareTo(budget) > 0) q--;
        while (q < cap && bulkCost(g, owned, q + 1, costMult).compareTo(budget) <= 0) q++;
        return q;
    }

    /** Production of one generator type before global multipliers. */
    public static BigDecimal generatorOutput(GeneratorDef g, long owned, BigDecimal typeMult) {
        return generatorOutput(g, owned, typeMult, 0);
    }

    /** {@code milestoneBonus} is added to the generator's milestone multiplier (Expanded Capacity). */
    public static BigDecimal generatorOutput(GeneratorDef g, long owned, BigDecimal typeMult, double milestoneBonus) {
        if (owned <= 0) return BigDecimal.ZERO;
        BigDecimal v = BigMath.mul(g.baseProduction(), BigDecimal.valueOf(owned));
        long lvl = g.level(owned);
        if (lvl > 0) v = BigMath.mul(v, BigMath.pow(milestoneBonus == 0 ? g.milestoneMultiplier() : BigMath.add(g.milestoneMultiplier(), BigMath.of(milestoneBonus)), lvl));
        return BigMath.mul(v, typeMult);
    }

    /** Cost to buy the next level of an upgrade (level = current level). */
    public static BigDecimal upgradeCost(UpgradeDef u, int level, BigDecimal costMult) {
        BigDecimal raw = switch (u.costMode()) {
            case EXPONENTIAL -> BigMath.mul(u.baseCost(), BigMath.pow(u.costGrowth(), level));
            case POLYNOMIAL -> BigMath.mul(u.baseCost(), BigMath.powReal(BigDecimal.valueOf(level + 1L), u.costGrowth().doubleValue()));
            case SUPEREXPONENTIAL -> BigMath.mul(u.baseCost(), BigMath.pow(u.costGrowth(), (long) level * level));
        };
        BigDecimal c = BigMath.mul(raw, costMult);
        return BigMath.normalize(c.setScale(0, java.math.RoundingMode.CEILING));
    }

    /** Lifetime-based total for a reset layer: floor(coefficient * (metric/divisor)^exponent * gainMult). */
    public static BigDecimal layerTotal(LayerDef l, BigDecimal metric, BigDecimal gainMult) {
        if (metric.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal ratio = BigMath.div(metric, l.divisor());
        if (ratio.compareTo(BigDecimal.ONE) < 0) return BigDecimal.ZERO;
        BigDecimal v = BigMath.mul(BigMath.mul(BigMath.powReal(ratio, l.exponent()), BigMath.of(l.coefficient())), gainMult);
        return BigMath.floor(v);
    }

    /** Pending reward = lifetime total - already claimed, never negative. */
    public static BigDecimal layerReward(LayerDef l, BigDecimal metric, BigDecimal claimed, BigDecimal gainMult) {
        BigDecimal r = layerTotal(l, metric, gainMult).subtract(claimed);
        return r.signum() < 0 ? BigDecimal.ZERO : r;
    }

    /**
     * Metric value needed for the claimable reward to reach {@code target}. Inverse of {@link #layerTotal}.
     */
    public static BigDecimal metricForTotal(LayerDef l, BigDecimal targetTotal, BigDecimal gainMult) {
        if (targetTotal.signum() <= 0) return l.divisor();
        double logT = BigMath.log10(targetTotal) - Math.log10(l.coefficient()) - BigMath.log10(gainMult);
        return BigMath.mul(l.divisor(), BigMath.pow10(logT / l.exponent()));
    }

    /** Offline earnings = rate * min(elapsed, cap) * efficiency. */
    public static BigDecimal offlineEarnings(BigDecimal ratePerSecond, long elapsedSeconds, long capSeconds, double efficiency) {
        long secs = Math.max(0, Math.min(elapsedSeconds, capSeconds));
        if (secs == 0 || ratePerSecond.signum() <= 0 || efficiency <= 0) return BigDecimal.ZERO;
        return BigMath.normalize(BigMath.mul(BigMath.mul(ratePerSecond, BigDecimal.valueOf(secs)), BigMath.of(efficiency)));
    }

    /** Dimensional multiplier from Dark Matter: (1 + log10(1 + dm)) ^ exponent. */
    public static BigDecimal dimensionalMultiplier(BigDecimal darkMatter, double exponent) {
        if (darkMatter.signum() <= 0) return BigDecimal.ONE;
        double base = 1 + BigMath.log10(darkMatter.add(BigDecimal.ONE));
        return BigMath.pow10(exponent * Math.log10(base));
    }
}
