package com.infinite.engine;

import com.infinite.config.GameContent;
import com.infinite.config.GameContent.ExperimentDef;
import com.infinite.data.PlayerData;
import com.infinite.model.Currency;
import com.infinite.model.Effect;
import com.infinite.util.BigMath;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Quantum Laboratory (laboratory.yml): repeatable experiments with their own rules, paying Quantum
 * Particles; discoveries unlocked by first completions; passive particles from the Particle Accelerator.
 * Server-authoritative and Bukkit-free.
 */
public final class Lab {
    public static final String ACTIVE = "lab.active";
    private final GameEngine engine;

    Lab(GameEngine engine) { this.engine = engine; }

    private GameContent c() { return engine.content(); }

    public boolean unlocked(PlayerSession s) { return engine.meets(s, c().lab.unlock()); }

    public boolean experimentUnlocked(PlayerSession s, ExperimentDef x) { return unlocked(s) && engine.meets(s, x.unlock()); }

    /** The running experiment, or null. Works on raw data so stats can be built from it. */
    public ExperimentDef active(PlayerData d) { return c().experimentById.get(d.settingOr(ACTIVE, "")); }

    public ExperimentDef active(PlayerSession s) { return active(s.data); }

    public long completions(PlayerSession s, ExperimentDef x) { return s.data.counterLong("exp_" + x.id()); }

    /** Goal for the next completion: base * scale^completions. */
    public BigDecimal goal(PlayerSession s, ExperimentDef x) {
        return BigMath.normalize(BigMath.mul(x.goalBase(), BigMath.of(Math.pow(x.goalScale(), completions(s, x)))));
    }

    /** Particles the next completion pays (multiplied by lab.particles; includes the experiment's own bonus while it runs). */
    public BigDecimal reward(PlayerSession s, ExperimentDef x) {
        double base = x.reward() * Math.pow(x.rewardScale(), completions(s, x));
        double mult = s.stats.multiplier("lab.particles").doubleValue();
        if (active(s) != x) for (Effect ef : x.effects())                       // preview the experiment's own reward bonus
            if (ef.stat().equals("lab.particles") && ef.mode() == Effect.Mode.MULT) mult *= ef.value();
        return BigMath.of(base * mult).setScale(2, RoundingMode.DOWN).stripTrailingZeros();
    }

    public double progress(PlayerSession s, ExperimentDef x) {
        double g = goal(s, x).doubleValue();
        return g <= 0 ? 1 : Math.min(1, engine.metric(s, x.goalMetric()).doubleValue() / g);
    }

    /** Restarts the run (no reward) and applies the experiment's rules. */
    public GameEngine.Status start(PlayerSession s, String id) {
        ExperimentDef x = c().experimentById.get(id);
        if (x == null) return GameEngine.Status.INVALID;
        if (!experimentUnlocked(s, x)) return GameEngine.Status.LOCKED;
        if (active(s) != null) return GameEngine.Status.COOLDOWN;
        engine.applyResets(s, c().lab.resets(), s.stats);
        s.data.setting(ACTIVE, x.id());
        s.data.incCounter("experiments_started");
        s.statsDirty = true;
        engine.refresh(s);
        return GameEngine.Status.OK;
    }

    /** Ends the running experiment without reward (the run is kept). */
    public boolean abandon(PlayerSession s) {
        if (active(s) == null) return false;
        s.data.setting(ACTIVE, "");
        s.statsDirty = true;
        engine.refresh(s);
        return true;
    }

    /** Rules ---------------------------------------------------------------------------------------- */

    public boolean generatorBlocked(PlayerSession s, String genId) {
        ExperimentDef x = active(s);
        return x != null && !x.onlyGenerators().isEmpty() && !x.onlyGenerators().contains(genId);
    }

    public boolean cashUpgradesBlocked(PlayerSession s) {
        ExperimentDef x = active(s);
        return x != null && x.noCashUpgrades();
    }

    public boolean networkBlocked(PlayerSession s) {
        ExperimentDef x = active(s);
        return x != null && x.noNetwork();
    }

    /** Passive particles and completion check; returns the experiment completed this tick, or null. */
    ExperimentDef tick(PlayerSession s, double dt) {
        double rate = s.stats.additive("lab.particle_rate");
        if (rate > 0 && unlocked(s)) {
            double shards = Math.max(1, s.data.balance(Currency.QUANTUM_SHARDS).doubleValue());
            s.data.addBalance(Currency.QUANTUM_PARTICLES, BigMath.normalize(BigMath.of(rate * Math.sqrt(shards) * dt)));
        }
        ExperimentDef x = active(s);
        if (x == null || engine.metric(s, x.goalMetric()).compareTo(goal(s, x)) < 0) return null;
        BigDecimal reward = reward(s, x);
        s.data.addBalance(Currency.QUANTUM_PARTICLES, reward);
        s.data.incCounter("exp_" + x.id());
        s.data.incCounter("experiments_completed");
        s.data.setting(ACTIVE, "");
        s.statsDirty = true;
        engine.refresh(s);
        s.labCompleted = x.id() + "|" + reward.toPlainString();
        return x;
    }
}
