package com.infinite.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Generic purchasable node. Used for every upgrade tree: cash upgrades, the Energy Core shop, research,
 * Quantum upgrades and Reality upgrades. The tree decides when it is reset.
 */
public record UpgradeDef(
        String id,
        String tree,
        String branch,
        String name,
        List<String> description,
        String icon,
        String category,
        Currency currency,
        BigDecimal baseCost,
        BigDecimal costGrowth,
        CostMode costMode,
        int maxLevel,
        List<Effect> effects,
        Map<String, Integer> prerequisites,
        Requirement unlock,
        int order
) {
    public enum CostMode {
        /** base * growth^level */
        EXPONENTIAL,
        /** base * (level+1)^growth */
        POLYNOMIAL,
        /** base * growth^(level^2) — steep super-exponential */
        SUPEREXPONENTIAL
    }

    public UpgradeDef {
        if (baseCost.signum() < 0) throw new IllegalArgumentException(id + ": cost must be >= 0");
        if (maxLevel < 0) throw new IllegalArgumentException(id + ": max-level must be >= 0 (0 = unlimited)");
        if (costGrowth.signum() <= 0) throw new IllegalArgumentException(id + ": cost-growth must be > 0");
    }

    public boolean isMaxed(int level) { return maxLevel > 0 && level >= maxLevel; }
}
