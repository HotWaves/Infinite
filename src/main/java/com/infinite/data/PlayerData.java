package com.infinite.data;

import com.infinite.model.Currency;
import com.infinite.util.BigMath;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent state of one player. Mutated ONLY on the server main thread; the save pipeline serializes a
 * snapshot on the main thread and writes it asynchronously.
 */
public final class PlayerData {
    public static final int DATA_VERSION = 1;

    // well-known counters
    public static final String C_LIFETIME = "earnings_lifetime";
    public static final String C_SINCE_ASCENSION = "earnings_since_ascension";
    public static final String C_RUN = "earnings_run";
    public static final String C_PURCHASES = "generators_purchased";
    public static final String C_UPGRADES = "upgrades_purchased";
    public static final String C_COLLECTS = "collects";
    public static final String C_PLAYTIME = "playtime_seconds";
    public static final String C_HIGHEST_INCOME = "highest_income";
    public static final String C_OFFLINE_EARNED = "offline_earned";

    private final UUID uuid;
    private String name;
    private BigDecimal cash = BigDecimal.ZERO;
    private BigDecimal uncollected = BigDecimal.ZERO;
    private BigDecimal offlinePending = BigDecimal.ZERO;
    private long offlinePendingSeconds;
    private final EnumMap<Currency, BigDecimal> currencies = new EnumMap<>(Currency.class);
    private final Map<String, BigDecimal> counters = new HashMap<>();
    private final Map<String, Long> generators = new HashMap<>();
    private final Map<String, BigDecimal> cosmicAmounts = new HashMap<>();
    private final Map<String, Long> cosmicBought = new HashMap<>();
    private final Map<String, Integer> upgrades = new HashMap<>();
    private final Map<String, String> settings = new HashMap<>();
    private final Set<String> achievements = new LinkedHashSet<>();
    private String title = "";
    private long firstJoin;
    private long lastSeen;
    private long lastLogout;
    private BigDecimal productionAtLogout = BigDecimal.ZERO;
    private long runStart;
    private long overclockUntil;
    private long overclockReadyAt;

    private transient boolean dirty;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public UUID uuid() { return uuid; }
    public String name() { return name; }
    public void name(String n) { this.name = n; dirty = true; }

    public BigDecimal cash() { return cash; }
    public void cash(BigDecimal v) { cash = BigMath.nonNegative(v); dirty = true; }

    public BigDecimal uncollected() { return uncollected; }
    public void uncollected(BigDecimal v) { uncollected = BigMath.nonNegative(v); dirty = true; }

    public BigDecimal offlinePending() { return offlinePending; }
    public long offlinePendingSeconds() { return offlinePendingSeconds; }
    public void offlinePending(BigDecimal v, long seconds) {
        offlinePending = BigMath.nonNegative(v);
        offlinePendingSeconds = Math.max(0, seconds);
        dirty = true;
    }

    /** Balance of any currency, including CASH. */
    public BigDecimal balance(Currency c) {
        if (c == Currency.CASH) return cash;
        return currencies.getOrDefault(c, BigDecimal.ZERO);
    }

    public void setBalance(Currency c, BigDecimal v) {
        if (c == Currency.CASH) { cash(v); return; }
        BigDecimal n = BigMath.nonNegative(v);
        if (n.signum() == 0) currencies.remove(c); else currencies.put(c, n);
        dirty = true;
    }

    public void addBalance(Currency c, BigDecimal delta) {
        setBalance(c, BigMath.add(balance(c), delta));
    }

    /** Atomically spends if affordable. Returns false (no change) when funds are insufficient or cost < 0. */
    public boolean trySpend(Currency c, BigDecimal cost) {
        if (cost.signum() < 0) return false;
        BigDecimal bal = balance(c);
        if (bal.compareTo(cost) < 0) return false;
        setBalance(c, bal.subtract(cost));
        return true;
    }

    public Map<Currency, BigDecimal> currencies() { return currencies; }

    public BigDecimal counter(String key) { return counters.getOrDefault(key, BigDecimal.ZERO); }
    public void counter(String key, BigDecimal v) {
        BigDecimal n = BigMath.nonNegative(v);
        if (n.signum() == 0) counters.remove(key); else counters.put(key, n);
        dirty = true;
    }
    public void addCounter(String key, BigDecimal delta) { counter(key, BigMath.add(counter(key), delta)); }
    public void incCounter(String key) { addCounter(key, BigDecimal.ONE); }
    public long counterLong(String key) {
        BigDecimal v = counter(key);
        return v.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) >= 0 ? Long.MAX_VALUE : v.longValue();
    }
    public Map<String, BigDecimal> counters() { return counters; }

    public long owned(String gen) { return generators.getOrDefault(gen, 0L); }
    public void owned(String gen, long amount) {
        if (amount <= 0) generators.remove(gen); else generators.put(gen, amount);
        dirty = true;
    }
    public Map<String, Long> generators() { return generators; }
    public long totalOwned() {
        long t = 0;
        for (long v : generators.values()) t = Math.addExact(t, v);
        return t;
    }

    public BigDecimal cosmicAmount(String id) { return cosmicAmounts.getOrDefault(id, BigDecimal.ZERO); }
    public void cosmicAmount(String id, BigDecimal v) {
        BigDecimal n = BigMath.nonNegative(v);
        if (n.signum() == 0) cosmicAmounts.remove(id); else cosmicAmounts.put(id, n);
        dirty = true;
    }
    public Map<String, BigDecimal> cosmicAmounts() { return cosmicAmounts; }
    public long cosmicBought(String id) { return cosmicBought.getOrDefault(id, 0L); }
    public void cosmicBought(String id, long v) {
        if (v <= 0) cosmicBought.remove(id); else cosmicBought.put(id, v);
        dirty = true;
    }
    public Map<String, Long> cosmicBoughtMap() { return cosmicBought; }

    public int level(String upgrade) { return upgrades.getOrDefault(upgrade, 0); }
    public void level(String upgrade, int lvl) {
        if (lvl <= 0) upgrades.remove(upgrade); else upgrades.put(upgrade, lvl);
        dirty = true;
    }
    public Map<String, Integer> upgrades() { return upgrades; }

    public String settingOr(String key, String def) { return settings.getOrDefault(key, def); }
    public boolean settingBool(String key, boolean def) { return Boolean.parseBoolean(settings.getOrDefault(key, Boolean.toString(def))); }
    public void setting(String key, String value) {
        if (value == null) settings.remove(key); else settings.put(key, value);
        dirty = true;
    }
    public Map<String, String> settings() { return settings; }

    public Set<String> achievements() { return achievements; }
    public boolean hasAchievement(String id) { return achievements.contains(id); }
    public boolean grantAchievement(String id) {
        boolean added = achievements.add(id);
        if (added) dirty = true;
        return added;
    }

    public String title() { return title; }
    public void title(String t) { title = t == null ? "" : t; dirty = true; }

    public long firstJoin() { return firstJoin; }
    public void firstJoin(long t) { firstJoin = t; dirty = true; }
    public long lastSeen() { return lastSeen; }
    public void lastSeen(long t) { lastSeen = t; }
    public long lastLogout() { return lastLogout; }
    public void lastLogout(long t) { lastLogout = t; dirty = true; }
    public BigDecimal productionAtLogout() { return productionAtLogout; }
    public void productionAtLogout(BigDecimal v) { productionAtLogout = BigMath.nonNegative(v); dirty = true; }
    public long runStart() { return runStart; }
    public void runStart(long t) { runStart = t; dirty = true; }
    public long overclockUntil() { return overclockUntil; }
    public void overclockUntil(long t) { overclockUntil = t; dirty = true; }
    public long overclockReadyAt() { return overclockReadyAt; }
    public void overclockReadyAt(long t) { overclockReadyAt = t; dirty = true; }

    public boolean dirty() { return dirty; }
    public void markDirty() { dirty = true; }
    public void clearDirty() { dirty = false; }
}
