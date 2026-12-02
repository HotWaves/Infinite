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
        List<String> keeps,
        List<String> description,
        List<String> requiresLayers,
        String shop,
        String shopName,
        List<String> unlocksText
) {
    /** Minimal layer (tests / programmatic use): no description, prerequisites, shop or unlock text. */
    public LayerDef(String id, String name, String color, String icon, int order, Currency currency, String metricCounter,
                    String claimedCounter, List<String> gainCounters, double coefficient, BigDecimal divisor, double exponent,
                    BigDecimal minimumReward, Requirement unlock, List<String> resets, List<String> keeps) {
        this(id, name, color, icon, order, currency, metricCounter, claimedCounter, gainCounters, coefficient, divisor, exponent,
                minimumReward, unlock, resets, keeps, List.of(), List.of(), "", "", List.of());
    }

    /** Counter holding how many times this layer was performed. */
    public String countKey() { return id + "_count"; }

    public boolean hasShop() { return shop != null && !shop.isEmpty(); }
}
