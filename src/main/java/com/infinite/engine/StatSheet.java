package com.infinite.engine;

import com.infinite.model.Effect;
import com.infinite.util.BigMath;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Aggregated modifiers for one player. Each stat has an additive part and a multiplicative part:
 * {@code multiplier(stat) = (1 + additive) * product}. Flags are boolean unlocks.
 * Rebuilt only when the player's upgrades/achievements change, then read many times per second.
 */
public final class StatSheet {
    private final Map<String, Double> add = new HashMap<>();
    private final Map<String, BigDecimal> mult = new HashMap<>();
    private final Set<String> flags = new HashSet<>();

    public void apply(Effect e, int level) {
        if (level <= 0) return;
        switch (e.mode()) {
            case ADD -> add.merge(e.stat(), e.value() * level, Double::sum);
            case MULT -> mult.merge(e.stat(), BigMath.pow(BigMath.of(e.value()), level), BigMath::mul);
            case FLAG -> flags.add(e.stat());
        }
    }

    public void addRaw(String stat, double v) { add.merge(stat, v, Double::sum); }

    public void multRaw(String stat, BigDecimal v) { mult.merge(stat, v, BigMath::mul); }

    public void flag(String stat) { flags.add(stat); }

    /** Sum of ADD effects (used for flat stats like offline hours). */
    public double additive(String stat) { return add.getOrDefault(stat, 0d); }

    /** Product of MULT effects only. */
    public BigDecimal product(String stat) { return mult.getOrDefault(stat, BigDecimal.ONE); }

    /** (1 + additive) * product — used for percentage + multiplicative stacking. */
    public BigDecimal multiplier(String stat) {
        double a = 1 + additive(stat);
        if (a < 0) a = 0;
        BigDecimal p = product(stat);
        return a == 1 ? p : BigMath.mul(BigMath.of(a), p);
    }

    public boolean has(String flag) { return flags.contains(flag); }

    public Set<String> flags() { return flags; }
}
