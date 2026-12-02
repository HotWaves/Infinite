package com.infinite;

import com.infinite.engine.GameEngine.Status;
import com.infinite.engine.Network;
import com.infinite.model.Currency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class NetworkTest {
    private static TestContent.Fixture unlocked() {
        var f = new TestContent.Fixture();
        f.data.counter("prestige_count", new BigDecimal("3"));
        f.data.owned("basic", 100);
        f.session.invalidate();
        f.engine.refresh(f.session);
        return f;
    }

    private static com.infinite.config.GameContent.NetworkSystem sys(TestContent.Fixture f, String id) {
        return f.engine.content().systems.stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    @Test void lockedBeforeSecondPrestige() {
        var f = new TestContent.Fixture();
        f.data.counter("prestige_count", BigDecimal.ONE);
        f.data.setting(Network.DIVERT, "0.5");
        f.engine.refresh(f.session);
        assertFalse(f.engine.network.unlocked(f.session));
        assertEquals(0, f.engine.network.divert(f.session));
        f.engine.tick(f.session, 10);
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.ORE));
    }

    @Test void diversionTradesCashForOre() {
        var f = unlocked();
        double full = f.session.income().doubleValue();
        assertEquals(0.2, f.engine.network.setDivert(f.session, 0.21), 1e-9, "snapped to 5% steps");
        assertEquals(full * 0.8, f.session.income().doubleValue(), full * 0.003);
        assertEquals(0.5, f.engine.network.setDivert(f.session, 3), 1e-9, "clamped to max");
        f.engine.network.setDivert(f.session, 0.2);
        // ore/s = 0.2 * 0.2 * 100 basics = 4/s
        var ore = f.engine.content().extractors.getFirst();
        assertEquals(4.0, f.engine.network.extractionRate(f.session, ore), 1e-9);
        f.engine.tick(f.session, 5);
        // smelter converts as it goes: 20 ore made, 0.5 crafts/s * 5s wants 25 ore → limited by supply
        BigDecimal oreLeft = f.data.balance(Currency.ORE), alloy = f.data.balance(Currency.ALLOY);
        assertEquals(20.0, oreLeft.doubleValue() + alloy.doubleValue() * 10, 1e-6, "ore is conserved into alloy at 10:1");
    }

    @Test void smelterConvertsAndRespectsInputs() {
        var f = unlocked();
        f.data.setBalance(Currency.ORE, new BigDecimal("100"));
        f.engine.tick(f.session, 4);   // 0.5 crafts/s * 4 s = 2 crafts = 20 ore → 2 alloy
        assertEquals(0, new BigDecimal("80").compareTo(f.data.balance(Currency.ORE)));
        assertEquals(0, new BigDecimal("2").compareTo(f.data.balance(Currency.ALLOY)));
        // efficiency +25% → 1.25 alloy per craft
        f.data.level("smelter_efficiency", 1);
        f.session.invalidate();
        f.engine.tick(f.session, 2);
        assertEquals(0, new BigDecimal("3.25").compareTo(f.data.balance(Currency.ALLOY)));
    }

    @Test void assemblerNeedsBothInputs() {
        var f = unlocked();
        f.data.owned("plasma", 1);
        f.session.invalidate();
        f.engine.network.cycleMode(f.session, sys(f, "smelter"));    // smelter OFF so alloy is not topped up
        f.engine.network.cycleMode(f.session, sys(f, "fabricator")); // fabricator OFF so it does not eat the components
        f.data.setBalance(Currency.ALLOY, new BigDecimal("30"));
        f.engine.tick(f.session, 4);   // no crystal → nothing
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.COMPONENTS));
        f.data.setBalance(Currency.CRYSTAL, new BigDecimal("4"));
        f.engine.tick(f.session, 40);  // crystal for exactly 1 craft
        assertEquals(0, BigDecimal.ONE.compareTo(f.data.balance(Currency.COMPONENTS)));
        assertEquals(0, new BigDecimal("28").compareTo(f.data.balance(Currency.ALLOY)));
    }

    @Test void modesOffAndAuto() {
        var f = unlocked();
        var smelter = sys(f, "smelter");
        assertEquals(Network.Mode.OFF, f.engine.network.cycleMode(f.session, smelter));
        assertEquals(Network.Mode.ON, f.engine.network.cycleMode(f.session, smelter), "AUTO needs Logistics AI");
        f.data.level("logistics", 1);
        f.session.invalidate();
        f.engine.refresh(f.session);
        f.engine.network.cycleMode(f.session, smelter);
        assertEquals(Network.Mode.AUTO, f.engine.network.cycleMode(f.session, smelter));
        f.data.setBalance(Currency.ORE, new BigDecimal("1000"));
        f.data.setBalance(Currency.ALLOY, new BigDecimal("200"));   // at target → idle
        f.engine.tick(f.session, 10);
        assertEquals(0, new BigDecimal("1000").compareTo(f.data.balance(Currency.ORE)));
        f.data.setBalance(Currency.ALLOY, new BigDecimal("10"));
        f.engine.tick(f.session, 2);
        assertTrue(f.data.balance(Currency.ORE).compareTo(new BigDecimal("1000")) < 0);
    }

    @Test void cellsBoostProduction() {
        var f = unlocked();
        double before = f.session.income().doubleValue();
        f.data.setBalance(Currency.ENERGY_CELLS, new BigDecimal("100"));   // 1 + 0.05 * sqrt(100) = 1.5
        f.engine.refresh(f.session);
        assertEquals(1.5, f.engine.network.cellMultiplier(f.session), 1e-9);
        assertEquals(before * 1.5, f.session.income().doubleValue(), before * 0.003);
    }

    @Test void prestigeKeepsNetworkAscensionResetsIt() {
        var f = unlocked();
        f.data.setBalance(Currency.ALLOY, new BigDecimal("50"));
        f.data.setBalance(Currency.ENERGY_CELLS, new BigDecimal("9"));
        f.data.level("drill_bits", 2);
        f.engine.earn(f.data, new BigDecimal("1e12"));
        assertEquals(Status.OK, f.engine.performReset(f.session, "prestige").status());
        assertEquals(0, new BigDecimal("50").compareTo(f.data.balance(Currency.ALLOY)));
        assertEquals(2, f.data.level("drill_bits"));
        f.data.counter("cores_since_ascension", new BigDecimal("1e6"));
        f.session.invalidate();
        f.engine.refresh(f.session);
        assertEquals(Status.OK, f.engine.performReset(f.session, "ascension").status());
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.ALLOY));
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.ENERGY_CELLS));
        assertEquals(0, f.data.level("drill_bits"));
    }

    @Test void networkUpgradesSpendResources() {
        var f = unlocked();
        f.data.setBalance(Currency.ALLOY, new BigDecimal("5"));
        assertEquals(Status.OK, f.engine.buyUpgrade(f.session, "drill_bits").status());
        assertEquals(BigDecimal.ZERO, f.data.balance(Currency.ALLOY));
        assertEquals(Status.NOT_ENOUGH, f.engine.buyUpgrade(f.session, "drill_bits").status());
    }
}
