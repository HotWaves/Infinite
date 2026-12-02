package com.infinite.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Achievement or milestone. Completed when {@code requirement} holds. Rewards are granted once.
 */
public record AchievementDef(
        String id,
        String name,
        String description,
        String icon,
        boolean milestone,
        boolean hidden,
        Requirement requirement,
        BigDecimal rewardCash,
        double rewardIncomeSeconds,
        BigDecimal rewardCores,
        List<Effect> rewardEffects,
        String rewardTitle,
        int order
) {}
