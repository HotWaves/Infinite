package com.infinite;

import com.infinite.engine.AutomationLogic;
import com.infinite.model.Currency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class AutomationLogicTest {
    @Test void autoBuyRespectsBudget() {
        var f = new TestContent.Fixture();
        var auto = new AutomationLogic(f.engine);
        f.data.cash(new BigDecimal("1000"));
        var r = auto.autoBuy(f.session, 0.5, false, 5);
        assertTrue(r.units() > 0);
        assertTrue(r.spent().compareTo(new BigDecimal("500")) <= 0);
        assertEquals(0, new BigDecimal("1000").subtract(r.spent()).compareTo(f.data.cash()));
    }

    @Test void smartBuyTargetsMilestones() {
        var f = new TestContent.Fixture();
        var auto = new AutomationLogic(f.engine);
        f.data.owned("basic", 24); // one away from the x2 milestone
        f.session.invalidate();
        f.data.cash(new BigDecimal("1e4"));
        auto.autoBuy(f.session, 1.0, true, 1);
        assertEquals(25, f.data.owned("basic"));
    }

    @Test void autoUpgradeBuysCheapest() {
        var f = new TestContent.Fixture();
        var auto = new AutomationLogic(f.engine);
        f.data.cash(new BigDecimal("250"));
        var u = auto.autoUpgrade(f.session);
        assertNotNull(u);
        assertEquals("basic_coils", u.id());
        assertNull(auto.autoUpgrade(f.session));
    }

    @Test void autoPrestigeThreshold() {
        var f = new TestContent.Fixture();
        var auto = new AutomationLogic(f.engine);
        var layer = f.engine.content().layer("prestige");
        f.engine.earn(f.data, new BigDecimal("1.05e11")); // pending (175)^0.45 = 10
        f.data.setBalance(Currency.ENERGY_CORES, new BigDecimal("20"));
        assertFalse(auto.shouldAutoReset(f.session, layer, 1.0, BigDecimal.ONE));
        assertTrue(auto.shouldAutoReset(f.session, layer, 0.5, BigDecimal.ONE));
        assertFalse(auto.shouldAutoReset(f.session, layer, 0.1, new BigDecimal("50")));
    }
}
