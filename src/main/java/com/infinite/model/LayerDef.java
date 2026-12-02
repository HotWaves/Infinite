package com.infinite.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * A reset layer (Prestige, Ascension, Singularity, ...). Reward formula:
 * <pre>total = floor(coefficient * (metric / divisor) ^ exponent);  reward = total - claimed</pre>
 * where metric and claimed are persistent counters. Because the reward is "total earned minus already
 * claimed", it is based on lifetime progression and can never be double-claimed.
 */
public record LayerDef(
        String id,
        String name,
        String color,
        String icon,
        int order,
        Currency currency,
        String metricCounter,
        String claimedCounter,
        List<String> gainCounters,
        double coefficient,
        BigDecimal divisor,
        double exponent,
        BigDecimal minimumReward,
        Requirement unlock,
        List<String> resets,
        List<String> keeps
) {}
