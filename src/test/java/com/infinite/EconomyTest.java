package com.infinite;

import com.infinite.engine.Economy;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.Requirement;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EconomyTest {
    static final GeneratorDef BASIC = new GeneratorDef("basic", "Basic", List.of(), "LEVER", 0,
            new BigDecimal("10"), new BigDecimal("1.07"), BigDecimal.ONE, 25, new BigDecimal("2"), 1_000_000, Requirement.NONE);

    @Test void unitCostFollowsFormula() {
        assertEquals(0, new BigDecimal("10").compareTo(Economy.unitCost(BASIC, 0, BigDecimal.ONE)));
        BigDecimal expected = BigMath.normalize(new BigDecimal("10").multiply(new BigDecimal("1.07").pow(10)));
        assertEquals(0, expected.compareTo(Economy.unitCost(BASIC, 10, BigDecimal.ONE)));
    }

    @Test void bulkCostEqualsSumOfSingles() {
        for (long owned : new long[]{0, 7, 120}) {
            for (long qty : new long[]{1, 10, 100}) {
                BigDecimal sum = BigDecimal.ZERO;
                for (long i = 0; i < qty; i++) sum = sum.add(new BigDecimal("10").multiply(new BigDecimal("1.07").pow((int) (owned + i))));
                BigDecimal bulk = Economy.bulkCost(BASIC, owned, qty, BigDecimal.ONE);
                // bulk rounds up to whole dollars; must never be cheaper than the exact sum
                assertTrue(bulk.compareTo(sum) >= 0, "bulk cheaper than sum");
                assertTrue(bulk.subtract(sum).compareTo(BigDecimal.ONE) <= 0, "bulk differs by >1: " + bulk + " vs " + sum);
            }
        }
    }

    @Test void costMultiplierApplies() {
        BigDecimal full = Economy.bulkCost(BASIC, 0, 10, BigDecimal.ONE);
        BigDecimal disc = Economy.bulkCost(BASIC, 0, 10, new BigDecimal("0.5"));
        assertEquals(full.doubleValue() / 2, disc.doubleValue(), 1.0);
    }

    @Test void maxAffordableIsExactBoundary() {
        for (String budget : new String[]{"9", "10", "1000", "123456.78", "1e30"}) {
            BigDecimal b = new BigDecimal(budget);
            long q = Economy.maxAffordable(BASIC, 3, b, BigDecimal.ONE, 1_000_000);
            if (q > 0) assertTrue(Economy.bulkCost(BASIC, 3, q, BigDecimal.ONE).compareTo(b) <= 0);
            assertTrue(Economy.bulkCost(BASIC, 3, q + 1, BigDecimal.ONE).compareTo(b) > 0, "could afford one more with " + budget);
        }
        assertEquals(0, Economy.maxAffordable(BASIC, 0, new BigDecimal("9.99"), BigDecimal.ONE, 100));
        assertEquals(5, Economy.maxAffordable(BASIC, 0, new BigDecimal("1e30"), BigDecimal.ONE, 5));
    }

    @Test void maxAffordableFastForHugeQuantities() {
        long start = System.nanoTime();
        long q = Economy.maxAffordable(BASIC, 0, new BigDecimal("1e300"), BigDecimal.ONE, 1_000_000);
        assertTrue(q > 9000 && q < 11000, "q=" + q);
        assertTrue((System.nanoTime() - start) / 1e6 < 500, "too slow");
    }

    @Test void productionWithMilestones() {
        assertEquals(0, new BigDecimal("24").compareTo(Economy.generatorOutput(BASIC, 24, BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("50").compareTo(Economy.generatorOutput(BASIC, 25, BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("1600").compareTo(Economy.generatorOutput(BASIC, 100, BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("150").compareTo(Economy.generatorOutput(BASIC, 50, new BigDecimal("0.75"))));
        assertEquals(BigDecimal.ZERO, Economy.generatorOutput(BASIC, 0, BigDecimal.TEN));
    }

    UpgradeDef upgrade(UpgradeDef.CostMode mode, String growth) {
        return new UpgradeDef("u", "upgrades", null, "U", List.of(), "PAPER", "production", com.infinite.model.Currency.CASH,
                new BigDecimal("100"), new BigDecimal(growth), mode, 0, List.of(), Map.of(), Requirement.NONE, 0);
    }

    @Test void upgradeCostModes() {
        UpgradeDef exp = upgrade(UpgradeDef.CostMode.EXPONENTIAL, "3");
        assertEquals(0, new BigDecimal("100").compareTo(Economy.upgradeCost(exp, 0, BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("2700").compareTo(Economy.upgradeCost(exp, 3, BigDecimal.ONE)));
        UpgradeDef poly = upgrade(UpgradeDef.CostMode.POLYNOMIAL, "2");
        assertEquals(0, new BigDecimal("1600").compareTo(Economy.upgradeCost(poly, 3, BigDecimal.ONE)));
        UpgradeDef sup = upgrade(UpgradeDef.CostMode.SUPEREXPONENTIAL, "2");
        assertEquals(0, new BigDecimal("51200").compareTo(Economy.upgradeCost(sup, 3, BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("1350").compareTo(Economy.upgradeCost(exp, 3, new BigDecimal("0.5"))));
    }

    static final LayerDef LAYER = new LayerDef("prestige", "Prestige", "", "BEACON", 0, com.infinite.model.Currency.ENERGY_CORES,
            "m", "c", List.of(), 1, new BigDecimal("1e8"), 0.5, BigDecimal.ONE, Requirement.NONE, List.of(), List.of());

    @Test void prestigeRewardIsLifetimeMinusClaimed() {
        assertEquals(BigDecimal.ZERO, Economy.layerTotal(LAYER, new BigDecimal("5e7"), BigDecimal.ONE));
        assertEquals(0, BigDecimal.ONE.compareTo(Economy.layerTotal(LAYER, new BigDecimal("1e8"), BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("100").compareTo(Economy.layerTotal(LAYER, new BigDecimal("1e12"), BigDecimal.ONE)));
        assertEquals(0, new BigDecimal("60").compareTo(Economy.layerReward(LAYER, new BigDecimal("1e12"), new BigDecimal("40"), BigDecimal.ONE)));
        assertEquals(BigDecimal.ZERO, Economy.layerReward(LAYER, new BigDecimal("1e12"), new BigDecimal("500"), BigDecimal.ONE));
        assertEquals(0, new BigDecimal("200").compareTo(Economy.layerTotal(LAYER, new BigDecimal("1e12"), new BigDecimal("2"))));
    }

    @Test void metricForTotalInvertsFormula() {
        BigDecimal need = Economy.metricForTotal(LAYER, new BigDecimal("100"), BigDecimal.ONE);
        assertEquals(12.0, BigMath.log10(need), 1e-9);
    }

    @Test void ascensionStyleRewardHugeMetric() {
        BigDecimal r = Economy.layerTotal(LAYER, new BigDecimal("1e208"), BigDecimal.ONE);
        assertEquals(100.0, BigMath.log10(r), 1e-9);
    }

    @Test void offlineEarningsCapped() {
        BigDecimal rate = new BigDecimal("100");
        assertEquals(0, new BigDecimal("180000").compareTo(Economy.offlineEarnings(rate, 3600, 8 * 3600, 0.5)));
        assertEquals(0, new BigDecimal("1440000").compareTo(Economy.offlineEarnings(rate, 100 * 3600, 8 * 3600, 0.5)));
        assertEquals(BigDecimal.ZERO, Economy.offlineEarnings(rate, -50, 8 * 3600, 0.5));
        assertEquals(BigDecimal.ZERO, Economy.offlineEarnings(BigDecimal.ZERO, 3600, 8 * 3600, 0.5));
    }

    @Test void dimensionalMultiplier() {
        assertEquals(BigDecimal.ONE, Economy.dimensionalMultiplier(BigDecimal.ZERO, 2));
        assertEquals(16.0, Economy.dimensionalMultiplier(new BigDecimal("999"), 2).doubleValue(), 1e-9);
    }
}
