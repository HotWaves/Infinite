package com.infinite;

import com.infinite.engine.GameEngine.Status;
import com.infinite.model.Currency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class DimensionTest {
    private static TestContent.Fixture singular(int count) {
        var f = new TestContent.Fixture();
        f.data.counter("prestige_count", new BigDecimal("10"));
        f.data.counter("ascension_count", new BigDecimal("5"));
        f.data.counter("singularity_count", BigDecimal.valueOf(count));
        f.session.invalidate();
        f.engine.refresh(f.session);
        return f;
    }

    private static com.infinite.config.GameContent.NetworkSystem sys(TestContent.Fixture f, String id) {
        return f.engine.content().systems.stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    /** Turns every system off except the listed ones. */
    private static void only(TestContent.Fixture f, String... ids) {
        var keep = java.util.Set.of(ids);
        for (var x : f.engine.content().systems) if (!keep.contains(x.id())) f.engine.network.cycleMode(f.session, x);
    }

    @Test void lockedBeforeSingularity() {
        var f = new TestContent.Fixture();
        assertFalse(f.engine.network.dimensionsUnlocked(f.session));
        f.data.setBalance(Currency.DARK_MATTER, new BigDecimal("1000"));
        f.data.setBalance(Currency.ENERGY_CELLS, new BigDecimal("10"));
        f.engine.tick(f.session, 10);
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.COSMIC_ENERGY));
    }

    @Test void colliderConsumesTwoResources() {
        var f = singular(1);
        only(f, "collider");
        f.data.setBalance(Currency.DARK_MATTER, new BigDecimal("1000"));
        f.engine.tick(f.session, 10);   // no cells → nothing
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.COSMIC_ENERGY));
        f.data.setBalance(Currency.ENERGY_CELLS, new BigDecimal("10"));
        f.engine.tick(f.session, 10);   // 0.2/s * 10s = 2 crafts
        assertEquals(0, new BigDecimal("2").compareTo(f.data.balance(Currency.COSMIC_ENERGY)));
        assertEquals(0, new BigDecimal("950").compareTo(f.data.balance(Currency.DARK_MATTER)));
        assertEquals(0, new BigDecimal("8").compareTo(f.data.balance(Currency.ENERGY_CELLS)));
    }

    @Test void reactorHasConversionLimitRaisedByResearch() {
        var f = singular(1);
        only(f, "reactor");
        f.data.setBalance(Currency.COSMIC_ENERGY, new BigDecimal("1000"));
        f.data.setBalance(Currency.DARK_MATTER, new BigDecimal("100000"));
        f.engine.tick(f.session, 100);   // speed 0.25/s but capped at 0.04/s → 4 crafts
        assertEquals(0, new BigDecimal("4").compareTo(f.data.balance(Currency.EXOTIC_MATTER)));
        f.data.level("containment_fields", 1);   // cap 0.08
        f.session.invalidate();
        f.engine.tick(f.session, 100);
        assertEquals(0, new BigDecimal("12").compareTo(f.data.balance(Currency.EXOTIC_MATTER)));
    }

    @Test void riftNeedsResearchToRunEfficiently() {
        var f = singular(2);
        only(f, "rift");
        var rift = sys(f, "rift");
        assertEquals(0.2, f.engine.network.efficiency(f.session, rift), 1e-9);
        f.data.setBalance(Currency.EXOTIC_MATTER, new BigDecimal("80"));
        f.engine.tick(f.session, 20);   // 1 craft at 20% → 0.2 essence
        assertEquals(0, new BigDecimal("0.2").compareTo(f.data.balance(Currency.COSMIC_ESSENCE)));
        f.data.level("rift_stabilizer", 1);
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(1.0, f.engine.network.efficiency(f.session, rift), 1e-9);
        assertFalse(f.engine.network.systemUnlocked(singular(1).session, rift), "rift needs 2 singularities");
    }

    @Test void colliderAndReactorSynergy() {
        var f = singular(1);
        only(f, "collider", "reactor");
        var collider = sys(f, "collider");
        f.data.setBalance(Currency.DARK_MATTER, new BigDecimal("1e6"));
        f.data.setBalance(Currency.ENERGY_CELLS, new BigDecimal("1000"));
        f.data.setBalance(Currency.COSMIC_ENERGY, new BigDecimal("100"));
        assertEquals(0.2, f.engine.network.speed(f.session, collider), 1e-9);
        f.engine.tick(f.session, 1);   // reactor runs this tick
        assertTrue(f.engine.network.synergyActive(f.session, collider));
        assertEquals(0.3, f.engine.network.speed(f.session, collider), 1e-9);
    }

    @Test void holdingBonuses() {
        var f = singular(1);
        double before = f.session.income().doubleValue();
        f.data.setBalance(Currency.EXOTIC_MATTER, new BigDecimal("16"));   // 1 + 0.25 * 4 = 2
        f.engine.refresh(f.session);
        assertEquals(2.0, f.engine.network.holdingMultiplier(f.session, "production"), 1e-9);
        assertEquals(before * 2, f.session.income().doubleValue(), before * 0.003);
        f.data.setBalance(Currency.COSMIC_ENERGY, new BigDecimal("400"));  // 1 + 0.05 * 20 = 2
        assertEquals(2.0, f.engine.network.holdingMultiplier(f.session, "cosmic.production"), 1e-9);
        var g = new TestContent.Fixture();
        g.data.setBalance(Currency.EXOTIC_MATTER, new BigDecimal("16"));
        assertEquals(1.0, g.engine.network.holdingMultiplier(g.session, "production"), 1e-9, "inactive before Singularity");
    }

    @Test void singularityKeepsDimensions() {
        var f = singular(1);
        f.data.setBalance(Currency.EXOTIC_MATTER, new BigDecimal("50"));
        f.data.setBalance(Currency.COSMIC_ENERGY, new BigDecimal("20"));
        f.data.level("dark_harvest", 1);
        f.data.counter("shards_total", new BigDecimal("1000"));
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.performReset(f.session, "singularity").status());
        assertEquals(0, new BigDecimal("50").compareTo(f.data.balance(Currency.EXOTIC_MATTER)));
        assertEquals(0, new BigDecimal("20").compareTo(f.data.balance(Currency.COSMIC_ENERGY)));
        assertEquals(1, f.data.level("dark_harvest"));
    }

    @Test void dimensionalResearchSpendsNewCurrencies() {
        var f = singular(1);
        f.data.setBalance(Currency.EXOTIC_MATTER, new BigDecimal("2"));
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "dark_harvest").status());
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.EXOTIC_MATTER));
    }
}
