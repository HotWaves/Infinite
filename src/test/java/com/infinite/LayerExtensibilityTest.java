package com.infinite;

import com.infinite.config.GameContent;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.GameEngine.Status;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** A 4th layer and its shop are added purely through YAML: no code changes needed. */
class LayerExtensibilityTest {
    static final String EXTRA = """
            layers:
              transcendence:
                name: 'Transcendence'
                color: '<#FFFFFF>'
                icon: END_PORTAL_FRAME
                description: ['Beyond the cosmos.']
                requires-layers: [singularity]
                shop: transcendent
                shop-name: 'Transcendent'
                unlocks: ['Something new']
                currency: EXOTIC_MATTER
                metric: essence_total
                claimed-counter: transcend_claimed
                gain-counters: [transcend_total]
                coefficient: 1
                divisor: 10
                exponent: 0.5
                minimum-reward: 1
                unlock: 'essence_total >= 10'
                resets: [cash, generators, 'tree:reality', 'currency:COSMIC_ESSENCE']
                keeps: ['Exotic Matter']
            shops:
              transcendent:
                currency: EXOTIC_MATTER
                nodes:
                  transcendent_power:
                    name: 'Transcendent Power'
                    cost: 1
                    max-level: 3
                    effects: ['production.global MULT 10']
            """;

    static GameContent content() {
        return GameContent.load(name -> {
            YamlConfiguration y = TestContent.yaml(name);
            if (name.equals("prestige.yml")) {
                YamlConfiguration extra = new YamlConfiguration();
                try { extra.loadFromString(EXTRA); } catch (Exception e) { throw new RuntimeException(e); }
                for (String k : extra.getKeys(true)) if (!extra.isConfigurationSection(k)) y.set(k, extra.get(k));
            }
            return y;
        }, null);
    }

    @Test void fourthLayerWorksEndToEnd() {
        GameContent c = content();
        assertEquals(4, c.layers.size());
        var t = c.layer("transcendence");
        assertEquals("transcendent", t.shop());
        assertEquals(3, t.order());
        assertFalse(c.tree("transcendent").isEmpty());

        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        GameEngine e = new GameEngine(c, clock::get);
        PlayerData d = new PlayerData(UUID.randomUUID(), "T");
        e.initializeNew(d);
        PlayerSession s = new PlayerSession(d);
        e.refresh(s);
        d.counter("essence_total", new BigDecimal("1000"));
        d.setBalance(Currency.COSMIC_ESSENCE, new BigDecimal("50"));
        assertFalse(e.layerUnlocked(s, t), "needs a Singularity first");
        assertEquals(Status.LOCKED, e.performReset(s, "transcendence").status());
        d.counter("singularity_count", BigDecimal.ONE);
        assertTrue(e.layerUnlocked(s, t));
        assertEquals(0, new BigDecimal("10").compareTo(e.pendingReward(s, t)));   // sqrt(1000/10)
        var r = e.performReset(s, "transcendence");
        assertEquals(Status.OK, r.status());
        assertEquals(0, new BigDecimal("10").compareTo(d.balance(Currency.EXOTIC_MATTER)));
        assertEquals(BigDecimal.ZERO, d.balance(Currency.COSMIC_ESSENCE));
        assertEquals(1, d.counterLong("transcendence_count"));
        assertEquals(t, e.highestLayer(s));
        assertTrue(e.layerReached(s, t));
        assertEquals(Status.NOT_ENOUGH, e.performReset(s, "transcendence").status(), "no double reward");
        // its shop is a normal tree
        double before = s.income().doubleValue();
        assertEquals(Status.OK, e.buyUpgrade(s, "transcendent_power").status());
        assertEquals(before * 10, s.income().doubleValue(), before * 0.3);   // income is rounded for display on tiny values
    }

    @Test void shippedLayersDeclareShopsPrerequisitesAndUnlocks() {
        GameContent c = TestContent.load();
        assertEquals("prestige_shop", c.layer("prestige").shop());
        assertEquals(java.util.List.of("prestige"), c.layer("ascension").requiresLayers());
        assertEquals(java.util.List.of("ascension"), c.layer("singularity").requiresLayers());
        for (var l : c.layers) {
            assertFalse(l.description().isEmpty(), l.id() + " description");
            assertFalse(l.unlocksText().isEmpty(), l.id() + " unlocks");
        }
    }

    @Test void badLayerConfigIsReported() {
        var ex = assertThrows(GameContent.ContentException.class, () -> GameContent.load(name -> {
            YamlConfiguration y = TestContent.yaml(name);
            if (name.equals("prestige.yml")) { y.set("layers.ascension.requires-layers", java.util.List.of("nope")); y.set("layers.ascension.shop", "missing_tree"); }
            return y;
        }, null));
        assertTrue(ex.errors.stream().anyMatch(m -> m.contains("unknown requires-layers 'nope'")));
        assertTrue(ex.errors.stream().anyMatch(m -> m.contains("shop 'missing_tree' has no nodes")));
    }
}
