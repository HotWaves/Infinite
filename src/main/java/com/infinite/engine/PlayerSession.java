package com.infinite.engine;

import com.infinite.data.PlayerData;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/** Transient per-player runtime state wrapping the persistent {@link PlayerData}. Main thread only. */
public final class PlayerSession {
    public final PlayerData data;
    StatSheet stats = new StatSheet();
    boolean statsDirty = true;
    BigDecimal income = BigDecimal.ZERO;          // cash/s after all multipliers
    BigDecimal rawIncome = BigDecimal.ZERO;       // before global multipliers
    BigDecimal globalMultiplier = BigDecimal.ONE;
    final Map<String, BigDecimal> generatorIncome = new HashMap<>();
    BigDecimal storageCap = BigDecimal.ZERO;
    BigDecimal researchRate = BigDecimal.ZERO;
    long lastAction;
    double echoTimer;
    double rpFraction;
    /** Set when an experiment completes ("id|reward"); the hub shows it and clears it. */
    public String labCompleted;
    /** Production Network: actual crafts/s per system and net change/s per resource over the last tick (display only). */
    public final java.util.Map<String, Double> netCrafts = new java.util.HashMap<>();
    public final java.util.Map<String, Double> netLastCrafts = new java.util.HashMap<>();
    public final java.util.Map<com.infinite.model.Currency, Double> netRates = new java.util.EnumMap<>(com.infinite.model.Currency.class);
    double achievementTimer;
    public final Map<String, Long> automationNext = new HashMap<>();
    public String buyMode = "1";
    public boolean storageWarned;
    public long lastIncomeRecalc;

    public PlayerSession(PlayerData data) {
        this.data = data;
    }

    public StatSheet stats() { return stats; }
    public BigDecimal income() { return income; }
    public BigDecimal rawIncome() { return rawIncome; }
    public BigDecimal globalMultiplier() { return globalMultiplier; }
    public BigDecimal generatorIncome(String id) { return generatorIncome.getOrDefault(id, BigDecimal.ZERO); }
    public BigDecimal storageCap() { return storageCap; }
    public BigDecimal researchRate() { return researchRate; }
    public void invalidate() { statsDirty = true; }
}
