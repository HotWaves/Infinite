package com.infinite;

import com.infinite.config.GameContent;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.GameEngine.Status;
import com.infinite.model.Currency;
import com.infinite.util.BigMath;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class GameEngineTest {

    @Test void shippedContentIsValid() {
        GameContent c = TestContent.load();
        assertTrue(c.generators.size() >= 5);
        assertEquals("basic", c.generators.getFirst().id());
        assertTrue(c.achievements.size() >= 50, "need 50+ achievements, have " + c.achievements.size());
        assertEquals(4, c.researchBranches.size());
        assertEquals(3, c.layers.size());
        assertFalse(c.tree("quantum").isEmpty());
        assertFalse(c.tree("reality").isEmpty());
        assertFalse(c.cosmicGenerators.isEmpty());
        assertEquals(new BigDecimal("5"), c.generatorById.get("basic").baseCost());
        assertEquals(0, new BigDecimal("2e7").compareTo(c.generatorById.get("antimatter").baseCost()));
    }

    @Test void newPlayerStartsWithOneBasicGenerator() {
        var f = new TestContent.Fixture();
        assertEquals(1, f.data.owned("basic"));
        assertEquals(BigDecimal.ZERO, f.data.cash());
        assertEquals(0, new BigDecimal("2").compareTo(f.session.income()));
    }

    @Test void productionFillsStorageUntilCollected() {
        var f = new TestContent.Fixture();
        f.engine.tick(f.session, 10);
        assertEquals(0, new BigDecimal("20").compareTo(f.data.uncollected()));
        assertEquals(BigDecimal.ZERO, f.data.cash());
        f.engine.tick(f.session, 10_000); // storage cap = 120s
        assertEquals(0, new BigDecimal("240").compareTo(f.data.uncollected()));
        BigDecimal got = f.engine.collect(f.session);
        assertEquals(0, new BigDecimal("240").compareTo(got));
        assertEquals(0, new BigDecimal("240").compareTo(f.data.cash()));
        assertEquals(0, new BigDecimal("240").compareTo(f.data.counter(PlayerData.C_LIFETIME)));
        assertEquals(BigDecimal.ZERO, f.engine.collect(f.session));
    }

    @Test void buyingGeneratorsChargesExactlyAndRejectsInsufficientFunds() {
        var f = new TestContent.Fixture();
        f.data.cash(new BigDecimal("3"));
        assertEquals(Status.NOT_ENOUGH, f.engine.buyGenerator(f.session, "basic", "1").status());
        assertEquals(0, new BigDecimal("3").compareTo(f.data.cash()));
        f.data.cash(new BigDecimal("1000"));
        var p = f.engine.buyGenerator(f.session, "basic", "10");
        assertEquals(Status.OK, p.status());
        assertEquals(10, p.quantity());
        assertEquals(11, f.data.owned("basic"));
        assertEquals(0, new BigDecimal("1000").subtract(p.cost()).compareTo(f.data.cash()));
        assertTrue(f.data.cash().signum() >= 0);
        assertEquals(0, new BigDecimal("22").compareTo(f.session.income()));
    }

    @Test void lockedGeneratorsAndBulkModesAreEnforced() {
        var f = new TestContent.Fixture();
        f.data.cash(new BigDecimal("1e12"));
        assertEquals(Status.LOCKED, f.engine.buyGenerator(f.session, "antimatter", "1").status());
        assertEquals(Status.LOCKED, f.engine.buyGenerator(f.session, "basic", "max").status());
        assertEquals(Status.LOCKED, f.engine.buyGenerator(f.session, "basic", "100").status());
        assertEquals(Status.INVALID, f.engine.buyGenerator(f.session, "basic", "-5").status());
        assertEquals(Status.INVALID, f.engine.buyGenerator(f.session, "nope", "1").status());
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "bulk_logistics").status());
        assertEquals(Status.OK, f.engine.buyGenerator(f.session, "basic", "100").status());
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "supply_chain").status());
        BigDecimal before = f.data.cash();
        var max = f.engine.buyGenerator(f.session, "basic", "max");
        assertEquals(Status.OK, max.status());
        assertTrue(max.quantity() > 50);
        assertEquals(0, before.subtract(max.cost()).compareTo(f.data.cash()));
        assertEquals(Status.NOT_ENOUGH, f.engine.buyGenerator(f.session, "basic", "1").status());
    }

    @Test void upgradesApplyEffectsAndRespectPrerequisitesAndMax() {
        var f = new TestContent.Fixture();
        f.data.cash(new BigDecimal("1e9"));
        assertEquals(Status.PREREQUISITE, f.engine.buyUpgrade(f.session, "supply_chain").status());
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "basic_coils").status());
        assertEquals(0, new BigDecimal("6").compareTo(f.session.income()));
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "power_grid").status());
        assertEquals(0, new BigDecimal("9").compareTo(f.session.income()));
        for (int i = 0; i < 2; i++) f.engine.buyUpgrade(f.session, "basic_coils");
        assertEquals(3, f.data.level("basic_coils"));
        assertEquals(Status.MAXED, f.engine.buyUpgrade(f.session, "basic_coils").status());
        // nonlinear cost growth
        var def = f.engine.content().upgradeById.get("power_grid");
        BigDecimal c1 = f.engine.upgradeCost(f.session, def);
        f.engine.buyUpgrade(f.session, "power_grid");
        assertTrue(f.engine.upgradeCost(f.session, def).compareTo(c1) > 0);
    }

    @Test void prestigeResetsRunButKeepsPermanentProgress() {
        var f = new TestContent.Fixture();
        assertEquals(Status.LOCKED, f.engine.performReset(f.session, "prestige").status());
        f.engine.earn(f.data, new BigDecimal("1e14"));
        f.data.owned("basic", 300);
        f.data.level("power_grid", 3);
        f.data.addBalance(Currency.RESEARCH_POINTS, new BigDecimal("50"));
        f.data.level("ind_alloys", 2); // research survives
        f.data.grantAchievement("earn_1");
        f.session.invalidate();
        f.engine.refresh(f.session);
        BigDecimal pending = f.engine.pendingReward(f.session, f.engine.content().layer("prestige"));
        assertEquals(0, new BigDecimal("1176").compareTo(pending));   // (1e14 / 1.5e7) ^ 0.45 = 1176.6
        var r = f.engine.performReset(f.session, "prestige");
        assertEquals(Status.OK, r.status());
        assertEquals(0, new BigDecimal("1176").compareTo(r.reward()));
        assertEquals(BigDecimal.ZERO, f.data.cash());
        assertEquals(1, f.data.owned("basic"));
        assertEquals(0, f.data.level("power_grid"));
        assertEquals(2, f.data.level("ind_alloys"));
        assertEquals(0, new BigDecimal("50").compareTo(f.data.balance(Currency.RESEARCH_POINTS)));
        assertTrue(f.data.hasAchievement("earn_1"));
        assertEquals(0, new BigDecimal("1176").compareTo(f.data.balance(Currency.ENERGY_CORES)));
        assertEquals(1, f.data.counterLong("prestige_count"));
        // second prestige immediately: nothing to claim — no double reward
        assertEquals(Status.NOT_ENOUGH, f.engine.performReset(f.session, "prestige").status());
        assertEquals(0, new BigDecimal("1176").compareTo(f.data.balance(Currency.ENERGY_CORES)));
        // unspent cores: +2% * cores^0.5 → 1 basic (2/s) * 1.5 (research) * (1 + 0.02 * sqrt(1176)) ≈ 5.06
        assertEquals(5.06, f.session.income().doubleValue(), 0.02);
        // more lifetime → only the difference is paid
        f.engine.earn(f.data, new BigDecimal("3e14")); // total 4e14 → (2.67e7)^0.45 = 2195 → +1020
        assertEquals(0, new BigDecimal("1020").compareTo(f.engine.performReset(f.session, "prestige").reward()));
    }

    @Test void ascensionResetsCoresAndAwardsShards() {
        var f = new TestContent.Fixture();
        f.data.counter("prestige_count", new BigDecimal("10"));
        f.data.counter("cores_since_singularity", new BigDecimal("1e6"));
        f.data.counter("cores_since_ascension", new BigDecimal("1e6"));
        f.data.setBalance(Currency.ENERGY_CORES, new BigDecimal("12345"));
        f.data.level("core_power", 3);
        f.data.counter("cores_claimed", new BigDecimal("999"));
        f.data.counter(PlayerData.C_SINCE_ASCENSION, new BigDecimal("1e15"));
        f.data.counter(PlayerData.C_LIFETIME, new BigDecimal("1e15"));
        f.session.invalidate();
        f.engine.refresh(f.session);
        var r = f.engine.performReset(f.session, "ascension");
        assertEquals(Status.OK, r.status());
        assertEquals(0, new BigDecimal("10").compareTo(r.reward())); // (1e6/10)^0.2 = 10
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.ENERGY_CORES));
        assertEquals(0, f.data.level("core_power"));
        assertEquals(BigDecimal.ZERO, f.data.counter("cores_claimed"));
        assertEquals(BigDecimal.ZERO, f.data.counter(PlayerData.C_SINCE_ASCENSION));
        assertEquals(0, new BigDecimal("1e15").compareTo(f.data.counter(PlayerData.C_LIFETIME)));
        assertEquals(0, new BigDecimal("10").compareTo(f.data.balance(Currency.QUANTUM_SHARDS)));
        assertEquals(1, f.data.counterLong("ascension_count"));
        assertEquals(Status.NOT_ENOUGH, f.engine.performReset(f.session, "ascension").status());
    }

    @Test void quantumRetentionAndKeepFlags() {
        var f = new TestContent.Fixture();
        f.data.level("retention_field", 1);  // keep 20%
        f.data.level("quantum_memory", 1);   // keep cash upgrades
        f.data.level("power_grid", 4);
        f.data.owned("basic", 100);
        f.data.owned("steam", 55);
        f.engine.earn(f.data, new BigDecimal("1e11")); // above the prestige unlock (1.5e10)
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.performReset(f.session, "prestige").status());
        assertEquals(20, f.data.owned("basic"));
        assertEquals(11, f.data.owned("steam"));
        assertEquals(4, f.data.level("power_grid"));
    }

    @Test void singularityAndCosmicGeneratorsCascade() {
        var f = new TestContent.Fixture();
        f.data.counter("ascension_count", new BigDecimal("5"));
        f.data.counter("shards_total", new BigDecimal("5000"));
        f.data.setBalance(Currency.QUANTUM_SHARDS, new BigDecimal("77"));
        f.data.level("generator_synergy", 2);
        f.data.level("ind_alloys", 4);
        f.session.invalidate();
        f.engine.refresh(f.session);
        var r = f.engine.performReset(f.session, "singularity");
        assertEquals(Status.OK, r.status());
        assertEquals(0, new BigDecimal("22").compareTo(r.reward()));   // sqrt(5000/10) = 22.4
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.QUANTUM_SHARDS));
        assertEquals(0, f.data.level("generator_synergy"));
        f.data.setBalance(Currency.COSMIC_ESSENCE, new BigDecimal("100"));
        assertEquals(0, f.data.level("ind_alloys"));
        assertEquals(Status.OK, f.engine.buyCosmic(f.session, "nebula", 2).status());
        assertEquals(Status.OK, f.engine.buyCosmic(f.session, "pulsar", 1).status());
        f.engine.tick(f.session, 10);
        assertTrue(f.data.balance(Currency.DARK_MATTER).compareTo(new BigDecimal("19")) >= 0);
        assertTrue(f.data.cosmicAmount("nebula").compareTo(new BigDecimal("2")) > 0, "pulsar should create nebulae");
        BigDecimal before = f.session.income();
        f.engine.refresh(f.session);
        assertTrue(f.engine.dimensionalMultiplier(f.session).compareTo(BigDecimal.ONE) > 0);
        assertTrue(f.session.income().compareTo(before) >= 0);
    }

    @Test void offlineProgressIsCappedAndClaimedOnce() {
        var f = new TestContent.Fixture();
        f.data.owned("basic", 100); // 100 * 2/s * 2^4 milestones = 3200/s
        f.session.invalidate();
        f.engine.refresh(f.session);
        f.engine.markLogout(f.session);
        f.advance(20L * 3600 * 1000); // 20h away, cap 8h
        var res = f.engine.computeOffline(f.session);
        assertEquals(8 * 3600, res.cappedSeconds());
        BigDecimal expected = new BigDecimal("3200").multiply(BigDecimal.valueOf(8 * 3600)).multiply(new BigDecimal("0.5"));
        assertEquals(0, expected.compareTo(res.amount()));
        assertEquals(0, expected.compareTo(f.data.offlinePending()));
        // relogging immediately grants nothing new
        f.engine.markLogout(f.session);
        f.advance(5_000);
        assertEquals(BigDecimal.ZERO, f.engine.computeOffline(f.session).amount());
        assertEquals(0, expected.compareTo(f.engine.claimOffline(f.session)));
        assertEquals(BigDecimal.ZERO, f.engine.claimOffline(f.session));
        assertEquals(0, expected.compareTo(f.data.cash()));
    }

    @Test void offlineIgnoresInflatedStoredRateAndClockSkew() {
        var f = new TestContent.Fixture();
        f.engine.markLogout(f.session);
        f.data.productionAtLogout(new BigDecimal("1e30")); // tampered/old value
        f.advance(3600_000);
        var res = f.engine.computeOffline(f.session);
        assertEquals(0, new BigDecimal("3600").compareTo(res.amount())); // 2/s * 3600 * 0.5
        // last logout in the future (clock skew) → nothing
        var g = new TestContent.Fixture();
        g.data.lastLogout(g.clock.get() + 999_999);
        assertEquals(BigDecimal.ZERO, g.engine.computeOffline(g.session).amount());
    }

    @Test void overclockTemporaryAndExcludedFromOfflineRate() {
        var f = new TestContent.Fixture();
        assertEquals(Status.LOCKED, f.engine.activateOverclock(f.session));
        f.data.level("overclock_core", 1);
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.activateOverclock(f.session));
        assertEquals(0, new BigDecimal("6").compareTo(f.session.income()));
        assertEquals(Status.COOLDOWN, f.engine.activateOverclock(f.session));
        f.engine.markLogout(f.session);
        assertEquals(0, new BigDecimal("2").compareTo(f.data.productionAtLogout()));
        f.advance(61_000);
        f.engine.refresh(f.session);
        assertEquals(0, new BigDecimal("2").compareTo(f.session.income()));
    }

    @Test void achievementsGrantOnceWithoutRewards() {
        var f = new TestContent.Fixture();
        f.engine.earn(f.data, new BigDecimal("1000"));
        var granted = f.engine.checkAchievements(f.session);
        assertTrue(granted.stream().anyMatch(a -> a.id().equals("earn_1")));
        BigDecimal cash = f.data.cash();
        assertEquals(0, new BigDecimal("1000").compareTo(cash));
        assertTrue(f.engine.checkAchievements(f.session).stream().noneMatch(a -> a.id().equals("earn_1")));
        assertEquals(0, cash.compareTo(f.data.cash()));
    }

    @Test void researchPointsAccrueAfterFirstPrestige() {
        var f = new TestContent.Fixture();
        f.engine.tick(f.session, 100);
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.RESEARCH_POINTS));
        f.data.counter("prestige_count", BigDecimal.ONE);
        f.data.owned("basic", 100);
        f.session.invalidate();
        f.engine.tick(f.session, 100);
        assertTrue(f.data.balance(Currency.RESEARCH_POINTS).signum() > 0);
    }

    @Test void researchBranchCompletionMetric() {
        var f = new TestContent.Fixture();
        assertFalse(f.engine.branchComplete(f.data, "automation"));
        for (var u : f.engine.content().researchBranch("automation")) f.data.level(u.id(), u.maxLevel());
        assertTrue(f.engine.branchComplete(f.data, "automation"));
        assertEquals(BigDecimal.ONE, f.engine.metric(f.session, "research_branch:automation"));
    }

    @Test void sanitizeRepairsBadData() {
        var f = new TestContent.Fixture();
        f.data.owned("ghost_gen", 5);
        f.data.level("ghost_up", 3);
        f.data.level("basic_coils", 99);
        f.data.grantAchievement("ghost_ach");
        var fixes = f.engine.sanitize(f.data);
        assertEquals(4, fixes.size());
        assertEquals(3, f.data.level("basic_coils"));
        assertEquals(0, f.data.owned("ghost_gen"));
    }

    @Test void negativeCurrencyImpossible() {
        var f = new TestContent.Fixture();
        f.data.cash(new BigDecimal("-100"));
        assertEquals(BigDecimal.ZERO, f.data.cash());
        assertFalse(f.data.trySpend(Currency.CASH, new BigDecimal("-5")));
        assertFalse(f.data.trySpend(Currency.CASH, BigDecimal.ONE));
        f.data.addBalance(Currency.ENERGY_CORES, new BigDecimal("-10"));
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.ENERGY_CORES));
    }

    @Test void actionRateLimit() {
        var f = new TestContent.Fixture();
        assertTrue(f.engine.tryAction(f.session));
        assertFalse(f.engine.tryAction(f.session));
        f.advance(100);
        assertTrue(f.engine.tryAction(f.session));
    }

    @Test void longSimulationStaysConsistent() {
        // Greedy player for 6 simulated hours: buys cheapest generator each second. Checks invariants.
        var f = new TestContent.Fixture();
        f.data.level("collector_drone", 1);
        f.session.invalidate();
        for (int s = 0; s < 6 * 3600; s++) {
            f.advance(1000);
            f.engine.tick(f.session, 1);
            for (var g : f.engine.content().generators) {
                if (f.engine.generatorUnlocked(f.session, g)) f.engine.buyGenerator(f.session, g.id(), "1");
            }
            for (var u : f.engine.content().tree("upgrades")) f.engine.buyUpgrade(f.session, u.id());
            if (s % 60 == 0) f.engine.checkAchievements(f.session);
            assertTrue(f.data.cash().signum() >= 0);
        }
        assertTrue(f.data.counter(PlayerData.C_LIFETIME).compareTo(new BigDecimal("1e6")) > 0,
                "progress too slow: " + f.data.counter(PlayerData.C_LIFETIME));
        assertTrue(BigMath.log10(f.session.income()) > 3);
        System.out.println("6h sim: lifetime=" + com.infinite.util.NumberFormatter.format(f.data.counter(PlayerData.C_LIFETIME))
                + " income=" + com.infinite.util.NumberFormatter.format(f.session.income()) + " gens=" + f.data.generators());
    }
}
