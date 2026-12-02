package com.infinite.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * A cash generator. Generator "level" = floor(owned / milestoneEvery); each level multiplies output by
 * milestoneMultiplier, giving the classic incremental breakpoints (25, 50, 100...).
 */
public record GeneratorDef(
        String id,
        String name,
        List<String> description,
        String icon,
        int order,
        BigDecimal baseCost,
        BigDecimal growth,
        BigDecimal baseProduction,
        int milestoneEvery,
        BigDecimal milestoneMultiplier,
        long maxOwned,
        Requirement unlock
) {
    public GeneratorDef {
        if (baseCost.signum() <= 0) throw new IllegalArgumentException(id + ": base-cost must be > 0");
        if (growth.compareTo(BigDecimal.ONE) <= 0) throw new IllegalArgumentException(id + ": growth must be > 1");
        if (baseProduction.signum() < 0) throw new IllegalArgumentException(id + ": production must be >= 0");
        if (milestoneEvery < 0) throw new IllegalArgumentException(id + ": milestone-every must be >= 0");
    }

    public long level(long owned) {
        return milestoneEvery <= 0 ? 0 : owned / milestoneEvery;
    }
}
