package com.infinite;

import com.infinite.engine.GameEngine.Status;
import com.infinite.model.Currency;
import com.infinite.data.PlayerData;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ExperimentTest {
    private static TestContent.Fixture ascended() {
        var f = new TestContent.Fixture();
        f.data.counter("prestige_count", new BigDecimal("5"));
        f.data.counter("ascension_count", BigDecimal.ONE);
        f.data.owned("basic", 100);
        f.data.owned("steam", 30);
        f.data.cash(new BigDecimal("1e6"));
        f.data.level("power_grid", 2);
        f.session.invalidate();
        f.engine.refresh(f.session);
        return f;
    }

    @Test void lockedBeforeAscension() {
        var f = new TestContent.Fixture();
        assertFalse(f.engine.lab.unlocked(f.session));
        assertEquals(Status.LOCKED, f.engine.lab.start(f.session, "dilation"));
    }

    @Test void startRestartsRunAndAppliesRules() {
        var f = ascended();
        assertEquals(Status.OK, f.engine.lab.start(f.session, "dilation"));
        assertEquals(BigDecimal.ZERO, f.data.cash());
        assertEquals(1, f.data.owned("basic"));
        assertEquals(0, f.data.owned("steam"));
        assertEquals(0, f.data.level("power_grid"));
        assertEquals(Status.COOLDOWN, f.engine.lab.start(f.session, "inflation"), "one at a time");
        // 1 basic (2/s) with production x0.25
        assertEquals(0.5, f.session.income().doubleValue(), 1e-6);
        assertEquals(3, f.session.stats().multiplier("research.speed").doubleValue(), 1e-9);
    }

    @Test void completionPaysParticlesScalesAndClears() {
        var f = ascended();
        var x = f.engine.content().experimentById.get("dilation");
        assertEquals(0, new BigDecimal("1e9").compareTo(f.engine.lab.goal(f.session, x)));
        f.engine.lab.start(f.session, "dilation");
        f.data.counter(PlayerData.C_RUN, new BigDecimal("2e9"));
        f.engine.tick(f.session, 1);
        assertNull(f.engine.lab.active(f.session));
        assertEquals(0, new BigDecimal("3").compareTo(f.data.balance(Currency.QUANTUM_PARTICLES)));
        assertEquals(1, f.engine.lab.completions(f.session, x));
        assertNotNull(f.session.labCompleted);
        assertEquals(0, new BigDecimal("1e11").compareTo(f.engine.lab.goal(f.session, x)), "goal x100");
        assertEquals(0, new BigDecimal("4.8").compareTo(f.engine.lab.reward(f.session, x)), "reward x1.6");
        assertEquals(1, f.session.stats().multiplier("research.speed").doubleValue(), 1e-9, "rules removed");
    }

    @Test void monocultureBlocksOtherGenerators() {
        var f = ascended();
        f.data.level("retention_field", 2);   // keeps 40% of generators through the restart
        f.session.invalidate();
        f.engine.refresh(f.session);
        f.engine.lab.start(f.session, "monoculture");
        assertTrue(f.data.owned("steam") > 0, "retained");
        assertFalse(f.engine.generatorUnlocked(f.session, f.engine.content().generatorById.get("steam")));
        assertEquals(Status.LOCKED, f.engine.buyGenerator(f.session, "steam", "1").status());
        assertNull(f.session.generatorIncome("steam").signum() == 0 ? null : "x", "retained steam is idle");
    }

    @Test void austerityBlocksUpgradesAndNetwork() {
        var f = ascended();
        f.engine.lab.start(f.session, "austerity");
        f.data.cash(new BigDecimal("1e9"));
        assertEquals(Status.LOCKED, f.engine.buyUpgrade(f.session, "basic_coils").status());
        assertFalse(f.engine.network.unlocked(f.session));
        f.engine.lab.abandon(f.session);
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "basic_coils").status());
        assertTrue(f.engine.network.unlocked(f.session));
    }

    @Test void entropyDoublesReward() {
        var f = ascended();
        var x = f.engine.content().experimentById.get("entropy");
        assertEquals(0, new BigDecimal("6").compareTo(f.engine.lab.reward(f.session, x)), "3 base x2 preview");
        f.engine.lab.start(f.session, "entropy");
        assertEquals(0, new BigDecimal("6").compareTo(f.engine.lab.reward(f.session, x)), "x2 while running");
    }

    @Test void discoveriesNeedCompletionAndAddMechanics() {
        var f = ascended();
        f.data.setBalance(Currency.QUANTUM_PARTICLES, new BigDecimal("100"));
        assertEquals(Status.LOCKED, f.engine.buyUpgrade(f.session, "entangled_supply").status());
        f.data.counter("exp_entropy", BigDecimal.ONE);
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "entangled_supply").status());
        // 25% diversion is now free
        double full = f.session.income().doubleValue();
        f.engine.network.setDivert(f.session, 0.25);
        assertEquals(full, f.session.income().doubleValue(), full * 0.003);
        f.engine.network.setDivert(f.session, 0.4);
        assertEquals(full * 0.85, f.session.income().doubleValue(), full * 0.003);
        // basic resonance: 100 basics → 1.1^2 on every generator
        f.data.counter("exp_monoculture", BigDecimal.ONE);
        f.engine.network.setDivert(f.session, 0);
        double before = f.session.income().doubleValue();
        f.session.invalidate();
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "basic_resonance").status());
        assertEquals(before * 1.21, f.session.income().doubleValue(), before * 0.003);
    }

    @Test void resetsEndExperimentsAndAscensionKeepsLab() {
        var f = ascended();
        f.data.setBalance(Currency.QUANTUM_PARTICLES, new BigDecimal("10"));
        f.data.level("observer_effect", 1);
        f.engine.lab.start(f.session, "dilation");
        f.data.counter("cores_since_ascension", new BigDecimal("1e6"));
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.performReset(f.session, "ascension").status());
        assertNull(f.engine.lab.active(f.session));
        assertEquals(0, new BigDecimal("10").compareTo(f.data.balance(Currency.QUANTUM_PARTICLES)));
        assertEquals(1, f.data.level("observer_effect"));
    }

    @Test void particleAcceleratorAndObserver() {
        var f = ascended();
        f.data.setBalance(Currency.QUANTUM_SHARDS, new BigDecimal("100"));
        f.data.level("particle_accelerator", 1);   // 0.002 * sqrt(100) = 0.02/s
        double before = f.session.income().doubleValue();
        f.data.level("observer_effect", 2);         // +50% while no experiment
        f.session.invalidate();
        f.engine.tick(f.session, 100);
        assertEquals(2.0, f.data.balance(Currency.QUANTUM_PARTICLES).doubleValue(), 1e-6);
        assertEquals(before * 1.5, f.session.income().doubleValue(), before * 0.003);
    }
}
