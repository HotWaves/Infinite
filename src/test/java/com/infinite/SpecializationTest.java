package com.infinite;

import com.infinite.engine.GameEngine;
import com.infinite.engine.GameEngine.Status;
import com.infinite.model.Currency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class SpecializationTest {
    private static TestContent.Fixture prestiged() {
        var f = new TestContent.Fixture();
        f.data.counter("prestige_count", BigDecimal.ONE);
        f.data.setBalance(Currency.ENERGY_CORES, new BigDecimal("1000"));
        f.session.invalidate();
        f.engine.refresh(f.session);
        return f;
    }

    @Test void lockedUntilFirstPrestigeAndFocusChosen() {
        var f = new TestContent.Fixture();
        f.data.setBalance(Currency.ENERGY_CORES, new BigDecimal("1000"));
        assertFalse(f.engine.specUnlocked(f.session));
        assertEquals(Status.LOCKED, f.engine.setSpecFocus(f.session, "industrial"));
        assertEquals(Status.LOCKED, f.engine.buyUpgrade(f.session, "spec_turbines").status());
        var g = prestiged();
        assertTrue(g.engine.specUnlocked(g.session));
        assertEquals(Status.LOCKED, g.engine.buyUpgrade(g.session, "spec_turbines").status(), "needs a focus first");
        assertEquals(Status.INVALID, g.engine.setSpecFocus(g.session, "nope"));
        assertEquals(Status.OK, g.engine.setSpecFocus(g.session, "industrial"));
        assertEquals(Status.OK, g.engine.buyUpgrade(g.session, "spec_turbines").status());
    }

    @Test void focusPathIsStrongerAndOffPathCostsDouble() {
        var f = prestiged();
        f.engine.setSpecFocus(f.session, "efficiency");
        var turbines = f.engine.content().upgradeById.get("spec_turbines");
        var lean = f.engine.content().upgradeById.get("spec_lean");
        assertEquals(0, new BigDecimal("2").compareTo(f.engine.upgradeCost(f.session, lean)));
        assertEquals(0, new BigDecimal("4").compareTo(f.engine.upgradeCost(f.session, turbines)), "off-path x2");
        // off-path turbines: +25% production (not amplified)
        BigDecimal before = f.session.income();
        f.engine.buyUpgrade(f.session, "spec_turbines");
        assertEquals(1.25, f.session.income().doubleValue() / before.doubleValue(), 0.003);
        // focus industrial: turbines now +37.5%
        var g = prestiged();
        g.engine.setSpecFocus(g.session, "industrial");
        BigDecimal b2 = g.session.income();
        g.engine.buyUpgrade(g.session, "spec_turbines");
        assertEquals(1.375, g.session.income().doubleValue() / b2.doubleValue(), 0.003);
    }

    @Test void penaltiesAreNotAmplifiedButDiscountsAre() {
        var f = prestiged();
        f.engine.setSpecFocus(f.session, "industrial");
        f.data.level("spec_turbines", 1);
        f.data.level("spec_heavy_frames", 1);   // cost.generators MULT 1.05 (penalty)
        f.data.level("spec_lean", 1);           // off-path discount 0.92
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(1.05 * 0.92, f.session.stats().multiplier("cost.generators").doubleValue(), 1e-9);
        var g = prestiged();
        g.engine.setSpecFocus(g.session, "efficiency");
        g.data.level("spec_lean", 1);
        g.session.invalidate();
        g.engine.refresh(g.session);
        assertEquals(Math.pow(0.92, 1.5), g.session.stats().multiplier("cost.generators").doubleValue(), 1e-9);
    }

    @Test void refocusResetsNodesAndRefunds75Percent() {
        var f = prestiged();
        f.engine.setSpecFocus(f.session, "industrial");
        for (int i = 0; i < 3; i++) assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "spec_turbines").status());
        // spent 2 + 4.4 + 9.68 = 16.08 → floor(12.06) = 12 refunded
        BigDecimal cores = f.data.balance(Currency.ENERGY_CORES);
        assertEquals(0, new BigDecimal("12").compareTo(f.engine.refocusRefund(f.session)));
        assertEquals(Status.OK, f.engine.setSpecFocus(f.session, "automation"));
        assertEquals(0, f.data.level("spec_turbines"));
        assertEquals(0, cores.add(new BigDecimal("12")).compareTo(f.data.balance(Currency.ENERGY_CORES)));
        assertEquals("automation", f.engine.specFocus(f.session));
        assertEquals(Status.INVALID, f.engine.setSpecFocus(f.session, "automation"), "same path");
    }

    @Test void chainReactionMilestonesRefundAndBulkDeals() {
        var f = prestiged();
        f.engine.setSpecFocus(f.session, "industrial");
        f.data.owned("basic", 50);
        f.data.owned("steam", 1);
        f.session.invalidate();
        f.engine.refresh(f.session);
        double steamBefore = f.session.generatorIncome("steam").doubleValue();
        f.data.level("spec_chain_reaction", 1);   // focus: +3% per 10 basics → 5 * 3% = +15%
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(1.15, f.session.generatorIncome("steam").doubleValue() / steamBefore, 0.003);
        double basicBefore = f.session.generatorIncome("basic").doubleValue();
        f.data.level("spec_capacity", 1);         // focus: milestone 2 → 2.3, 2 milestones at 50 owned
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Math.pow(2.3 / 2, 2), f.session.generatorIncome("basic").doubleValue() / basicBefore, 0.003);

        var g = prestiged();
        g.engine.setSpecFocus(g.session, "efficiency");
        g.data.level("spec_recycling", 1);        // 6% refund
        g.data.level("spec_bulk_deals", 1);       // 12% off 10+
        g.data.level("bulk_logistics", 1);
        g.session.invalidate();
        g.engine.refresh(g.session);
        g.data.cash(new BigDecimal("1e6"));
        var gen = g.engine.content().generatorById.get("basic");
        var q1 = g.engine.quote(g.session, gen, "1");
        var q10 = g.engine.quote(g.session, gen, "10");
        BigDecimal full10 = com.infinite.engine.Economy.bulkCost(gen, 1, 10, g.engine.generatorCostMultiplier(g.session, gen));
        assertEquals(full10.doubleValue() * 0.88, q10.cost().doubleValue(), 1e-6);
        assertEquals(com.infinite.engine.Economy.bulkCost(gen, 1, 1, g.engine.generatorCostMultiplier(g.session, gen)).doubleValue(), q1.cost().doubleValue(), 1e-9);
        BigDecimal cash = g.data.cash();
        var p = g.engine.buyGenerator(g.session, "basic", "10");
        assertEquals(cash.doubleValue() - p.cost().doubleValue() * 0.94, g.data.cash().doubleValue(), 0.05);
    }

    @Test void ascensionResetsNodesKeepsFocus() {
        var f = prestiged();
        f.engine.setSpecFocus(f.session, "industrial");
        f.engine.buyUpgrade(f.session, "spec_turbines");
        f.data.counter("cores_since_ascension", new BigDecimal("1e6"));
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.performReset(f.session, "ascension").status());
        assertEquals(0, f.data.level("spec_turbines"));
        assertEquals("industrial", f.engine.specFocus(f.session));
    }

    @Test void prestigeKeepsSpecializations() {
        var f = prestiged();
        f.engine.setSpecFocus(f.session, "industrial");
        f.engine.buyUpgrade(f.session, "spec_turbines");
        f.engine.earn(f.data, new BigDecimal("1e12"));
        assertEquals(Status.OK, f.engine.performReset(f.session, "prestige").status());
        assertEquals(1, f.data.level("spec_turbines"));
    }
}
