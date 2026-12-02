package com.infinite.engine;

import com.infinite.config.GameContent;
import com.infinite.config.GameContent.Extractor;
import com.infinite.config.GameContent.NetworkSystem;
import com.infinite.data.PlayerData;
import com.infinite.model.Currency;
import com.infinite.util.BigMath;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Production Network (network.yml): a share of cash production is diverted into raw resources, systems
 * convert resources into higher tiers, and held Energy Cells boost all production. Server-authoritative and
 * Bukkit-free; driven by {@link GameEngine#tick}.
 */
public final class Network {
    public enum Mode { ON, OFF, AUTO }

    public static final String DIVERT = "net.divert";
    private final GameEngine engine;

    Network(GameEngine engine) { this.engine = engine; }

    private GameContent c() { return engine.content(); }

    /** Unlocked and not shut down by an experiment rule. */
    public boolean unlocked(PlayerSession s) { return engine.meets(s, c().network.unlock()) && !engine.lab.networkBlocked(s); }

    /** Dimensional Production unlocked (first Singularity). */
    public boolean dimensionsUnlocked(PlayerSession s) { return engine.meets(s, c().dimensions.unlock()); }

    public boolean systemUnlocked(PlayerSession s, NetworkSystem sys) {
        return (sys.dimensional() ? dimensionsUnlocked(s) : unlocked(s)) && engine.meets(s, sys.unlock());
    }

    /** Share of cash production sent to extractors (0 while locked). */
    public double divert(PlayerSession s) {
        if (!unlocked(s)) return 0;
        try { return Math.max(0, Math.min(c().network.maxDivert(), Double.parseDouble(s.data.settingOr(DIVERT, "0")))); }
        catch (NumberFormatException e) { return 0; }
    }

    /** Sets the diversion, clamped to [0, max] and snapped to the step. Returns the value applied. */
    public double setDivert(PlayerSession s, double v) {
        double step = c().network.divertStep();
        double snapped = Math.round(Math.max(0, Math.min(c().network.maxDivert(), v)) / step) * step;
        snapped = Math.round(snapped * 1000) / 1000.0;
        s.data.setting(DIVERT, Double.toString(snapped));
        engine.refresh(s);
        return snapped;
    }

    public Mode mode(PlayerSession s, NetworkSystem sys) {
        try {
            Mode m = Mode.valueOf(s.data.settingOr("net.mode." + sys.id(), "ON").toUpperCase(Locale.ROOT));
            return m == Mode.AUTO && !s.stats.has("unlock.network_auto") ? Mode.ON : m;
        } catch (IllegalArgumentException e) { return Mode.ON; }
    }

    /** ON → OFF → AUTO (if unlocked) → ON. */
    public Mode cycleMode(PlayerSession s, NetworkSystem sys) {
        Mode next = switch (mode(s, sys)) {
            case ON -> Mode.OFF;
            case OFF -> s.stats.has("unlock.network_auto") ? Mode.AUTO : Mode.ON;
            case AUTO -> Mode.ON;
        };
        s.data.setting("net.mode." + sys.id(), next.name());
        return next;
    }

    /** Crafts per second at full input supply (before the conversion limit), including synergy. */
    public double speed(PlayerSession s, NetworkSystem sys) {
        double v = sys.speed() * (1 + s.stats.additive("network.speed." + sys.id()));
        if (synergyActive(s, sys)) v *= 1 + sys.synergyBonus();
        return v;
    }

    /** Conversion limit in crafts/s (0 = unlimited). */
    public double cap(PlayerSession s, NetworkSystem sys) {
        return sys.cap() <= 0 ? 0 : sys.cap() + s.stats.additive("dimension.cap." + sys.id());
    }

    /** True while at least one synergy partner ran last tick. */
    public boolean synergyActive(PlayerSession s, NetworkSystem sys) {
        for (String partner : sys.synergy())
            if (s.netLastCrafts.getOrDefault(partner, 0d) > 0 || s.netCrafts.getOrDefault(partner, 0d) > 0) return true;
        return false;
    }

    /** Output multiplier; systems with an efficiency-flag run at base-efficiency until it is researched. */
    public double efficiency(PlayerSession s, NetworkSystem sys) {
        double e = Math.max(0, 1 + s.stats.additive("network.efficiency." + sys.id()));
        if (!sys.efficiencyFlag().isEmpty() && !s.stats.has(sys.efficiencyFlag())) e *= sys.baseEfficiency();
        return e;
    }

    /** Multiplier from a held-resource bonus list for one stat ("production" or any stat name). */
    public double holdingMultiplier(PlayerSession s, String stat) {
        if (!dimensionsUnlocked(s)) return 1;
        double m = 1;
        for (var h : c().holdingBonuses) {
            if (!h.stat().equals(stat)) continue;
            double held = s.data.balance(h.currency()).doubleValue();
            if (held > 0) m *= 1 + h.bonus() * Math.pow(held, h.exponent());
        }
        return m;
    }

    /** Raw resource per second from an extractor at the current diversion. */
    public double extractionRate(PlayerSession s, Extractor ex) {
        double div = divert(s);
        if (div <= 0) return 0;
        long owned = 0;
        for (String g : ex.generators()) owned += s.data.owned(g);
        return div * ex.perGenerator() * owned * (1 + s.stats.additive(ex.stat()));
    }

    /** Production multiplier from held Energy Cells. */
    public double cellMultiplier(PlayerSession s) {
        double cells = s.data.balance(Currency.ENERGY_CELLS).doubleValue();
        if (cells <= 0) return 1;
        return 1 + c().network.cellBonus() * Math.pow(cells, c().network.cellExponent());
    }

    /** Advances extraction and every system by {@code dt} seconds. */
    void tick(PlayerSession s, double dt) {
        s.netLastCrafts.clear();
        s.netLastCrafts.putAll(s.netCrafts);   // synergy looks at the previous tick
        s.netCrafts.clear();
        s.netRates.clear();
        if (dt <= 0 || (!unlocked(s) && !dimensionsUnlocked(s))) return;
        PlayerData d = s.data;
        Map<Currency, Double> delta = new EnumMap<>(Currency.class);
        if (unlocked(s)) for (Extractor ex : c().extractors) {
            double r = extractionRate(s, ex);
            if (r <= 0) continue;
            d.addBalance(ex.resource(), BigMath.normalize(BigMath.of(r * dt)));
            delta.merge(ex.resource(), r * dt, Double::sum);
        }
        long target = c().network.autoTarget();
        // downstream first: later systems (closer to the final product) get first claim on shared inputs,
        // so e.g. the Cell Fabricator is never starved of Alloy by the Assembler; upstream takes the rest
        List<NetworkSystem> order = new ArrayList<>(c().systems);
        java.util.Collections.reverse(order);
        for (NetworkSystem sys : order) {
            if (!systemUnlocked(s, sys)) continue;
            Mode m = mode(s, sys);
            if (m == Mode.OFF) continue;
            if (m == Mode.AUTO) {
                Currency first = sys.outputs().keySet().iterator().next();
                if (d.balance(first).compareTo(BigDecimal.valueOf(target)) >= 0) continue;
            }
            double crafts = speed(s, sys) * dt;
            double limit = cap(s, sys);
            if (limit > 0) crafts = Math.min(crafts, limit * dt);   // conversion limit
            for (var in : sys.inputs().entrySet())
                crafts = Math.min(crafts, d.balance(in.getKey()).doubleValue() / in.getValue().doubleValue());
            if (crafts <= 1e-9) continue;
            for (var in : sys.inputs().entrySet()) {
                double used = crafts * in.getValue().doubleValue();
                d.setBalance(in.getKey(), BigMath.normalize(BigMath.nonNegative(d.balance(in.getKey()).subtract(BigMath.of(used)))));
                delta.merge(in.getKey(), -used, Double::sum);
            }
            double eff = efficiency(s, sys);
            for (var out : sys.outputs().entrySet()) {
                double made = crafts * out.getValue().doubleValue() * eff;
                d.addBalance(out.getKey(), BigMath.normalize(BigMath.of(made)));
                // production counters for goals: made_<currency>_run (reset per run/experiment) and made_<currency>_total
                String key = "made_" + out.getKey().name().toLowerCase(Locale.ROOT);
                d.addCounter(key + "_run", BigMath.of(made));
                d.addCounter(key + "_total", BigMath.of(made));
                delta.merge(out.getKey(), made, Double::sum);
            }
            s.netCrafts.put(sys.id(), crafts / dt);
        }
        delta.forEach((k, v) -> s.netRates.put(k, v / dt));
    }
}
