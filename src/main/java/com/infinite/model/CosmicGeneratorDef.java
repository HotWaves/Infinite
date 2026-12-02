package com.infinite.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Singularity-tier generator bought with Cosmic Essence. Tier 1 produces Dark Matter; tier N produces units
 * of tier N-1 (a cascading production chain). Dark Matter feeds the Dimensional Multiplier.
 */
public record CosmicGeneratorDef(
        String id,
        String name,
        List<String> description,
        String icon,
        int tier,
        BigDecimal baseCost,
        BigDecimal growth,
        BigDecimal production,
        Requirement unlock
) {
    public CosmicGeneratorDef {
        if (tier < 1) throw new IllegalArgumentException(id + ": tier must be >= 1");
        if (growth.compareTo(BigDecimal.ONE) <= 0) throw new IllegalArgumentException(id + ": growth must be > 1");
    }
}
