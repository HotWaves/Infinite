package com.infinite;

import com.infinite.data.PlayerData;
import com.infinite.data.PlayerDataCodec;
import com.infinite.model.Currency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDataCodecTest {
    @Test void roundTrip() {
        UUID id = UUID.randomUUID();
        PlayerData d = new PlayerData(id, "Alice");
        d.cash(new BigDecimal("1.23e456"));
        d.uncollected(new BigDecimal("42.5"));
        d.offlinePending(new BigDecimal("999"), 3600);
        d.setBalance(Currency.ENERGY_CORES, new BigDecimal("12345"));
        d.setBalance(Currency.DARK_MATTER, new BigDecimal("3.5"));
        d.counter("prestige_count", new BigDecimal("7"));
        d.owned("basic", 250);
        d.cosmicAmount("nebula", new BigDecimal("12.75"));
        d.cosmicBought("nebula", 3);
        d.level("power_grid", 9);
        d.setting("auto.auto-buy", "true");
        d.grantAchievement("earn_1");
        d.title("Tycoon");
        d.lastLogout(123456789L);
        d.productionAtLogout(new BigDecimal("1e20"));
        d.runStart(55);
        d.overclockReadyAt(77);

        PlayerData r = PlayerDataCodec.decode(id, "Alice", PlayerDataCodec.encode(d), null);
        assertEquals(0, d.cash().compareTo(r.cash()));
        assertEquals(0, d.uncollected().compareTo(r.uncollected()));
        assertEquals(0, d.offlinePending().compareTo(r.offlinePending()));
        assertEquals(3600, r.offlinePendingSeconds());
        assertEquals(0, new BigDecimal("12345").compareTo(r.balance(Currency.ENERGY_CORES)));
        assertEquals(0, new BigDecimal("3.5").compareTo(r.balance(Currency.DARK_MATTER)));
        assertEquals(7, r.counterLong("prestige_count"));
        assertEquals(250, r.owned("basic"));
        assertEquals(0, new BigDecimal("12.75").compareTo(r.cosmicAmount("nebula")));
        assertEquals(3, r.cosmicBought("nebula"));
        assertEquals(9, r.level("power_grid"));
        assertTrue(r.settingBool("auto.auto-buy", false));
        assertTrue(r.hasAchievement("earn_1"));
        assertEquals("Tycoon", r.title());
        assertEquals(123456789L, r.lastLogout());
        assertEquals(0, new BigDecimal("1e20").compareTo(r.productionAtLogout()));
        assertEquals(55, r.runStart());
        assertEquals(77, r.overclockReadyAt());
        assertFalse(r.dirty());
    }

    @Test void corruptJsonFallsBackToDefaults() {
        UUID id = UUID.randomUUID();
        PlayerData d = PlayerDataCodec.decode(id, "Bob", "{not json", null);
        assertEquals(BigDecimal.ZERO, d.cash());
        assertEquals("Bob", d.name());
    }

    @Test void invalidFieldsDroppedIndividually() {
        String json = "{\"v\":1,\"cash\":\"-500\",\"uncollected\":\"abc\",\"currencies\":{\"ENERGY_CORES\":\"10\",\"FAKE\":\"5\"},"
                + "\"generators\":{\"basic\":-4,\"steam\":3,\"bad\":\"x\"},\"upgrades\":{\"power_grid\":2},\"achievements\":[\"a\",{}]}";
        PlayerData d = PlayerDataCodec.decode(UUID.randomUUID(), "C", json, null);
        assertEquals(BigDecimal.ZERO, d.cash());
        assertEquals(BigDecimal.ZERO, d.uncollected());
        assertEquals(0, BigDecimal.TEN.compareTo(d.balance(Currency.ENERGY_CORES)));
        assertEquals(0, d.owned("basic"));
        assertEquals(3, d.owned("steam"));
        assertEquals(2, d.level("power_grid"));
        assertTrue(d.hasAchievement("a"));
    }
}
