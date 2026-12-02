package com.infinite.service;

import com.infinite.Infinite;
import com.infinite.data.Database;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Cached leaderboards. Refreshed on a timer through the ordered IO thread (after pending saves), and
 * served from memory — the database is never queried from a menu click or per tick.
 */
public final class LeaderboardService {
    public enum Category {
        LIFETIME("Lifetime Earnings", true, "$"),
        PRODUCTION("Production", true, "$/s"),
        PURCHASES("Generator Purchases", false, ""),
        PRESTIGE("Prestiges", false, ""),
        ASCENSION("Ascensions", false, ""),
        SINGULARITY("Singularity", false, "");

        public final String display;
        final boolean log;
        final String unit;

        Category(String display, boolean log, String unit) {
            this.display = display;
            this.log = log;
            this.unit = unit;
        }
    }

    public record Entry(String name, String display) {}

    private final Infinite plugin;
    private volatile Map<Category, List<Entry>> cache = new EnumMap<>(Category.class);
    private final int refreshSeconds;
    private final int size;

    public LeaderboardService(Infinite plugin, int refreshSeconds, int size) {
        this.plugin = plugin;
        this.refreshSeconds = Math.max(10, refreshSeconds);
        this.size = Math.max(1, Math.min(45, size));
    }

    public int refreshSeconds() { return refreshSeconds; }

    public List<Entry> top(Category c) { return cache.getOrDefault(c, List.of()); }

    public void refresh() {
        plugin.executor().io(() -> {
            Map<Category, List<Entry>> next = new EnumMap<>(Category.class);
            try {
                for (Category c : Category.values()) {
                    List<Entry> list = new ArrayList<>();
                    for (Database.Row r : plugin.database().top(c.ordinal(), size)) list.add(new Entry(r.name(), format(c, r.score())));
                    next.put(c, List.copyOf(list));
                }
                cache = next;
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Leaderboard refresh failed", e);
            }
        });
    }

    static String format(Category c, double score) {
        if (c == Category.SINGULARITY) {
            long count = (long) Math.floor(score / 1000);
            double essLog = score - count * 1000;
            return count + " (" + NumberFormatter.format(BigMath.pow10(Math.max(0, essLog)).subtract(java.math.BigDecimal.ONE).max(java.math.BigDecimal.ZERO)) + " essence)";
        }
        if (c.log) {
            java.math.BigDecimal v = BigMath.pow10(score).subtract(java.math.BigDecimal.ONE);
            return (c.unit.startsWith("$") ? "$" : "") + NumberFormatter.format(v.max(java.math.BigDecimal.ZERO)) + (c.unit.endsWith("/s") ? "/s" : "");
        }
        return NumberFormatter.format((long) score);
    }
}
