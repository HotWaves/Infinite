package com.infinite;

import com.infinite.config.GameContent;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Loads the real bundled YAML so tests validate the shipped content too. */
public final class TestContent {
    private TestContent() {}

    public static GameContent load() {
        return GameContent.load(TestContent::yaml, null);
    }

    public static YamlConfiguration yaml(String name) {
        var in = TestContent.class.getClassLoader().getResourceAsStream(name);
        if (in == null) throw new IllegalStateException("missing resource " + name);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    public static final class Fixture {
        public final AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        public final GameEngine engine = new GameEngine(load(), clock::get);
        public final PlayerData data = new PlayerData(UUID.randomUUID(), "Tester");
        public final PlayerSession session = new PlayerSession(data);

        public Fixture() {
            engine.initializeNew(data);
            engine.refresh(session);
        }

        public void advance(long ms) { clock.addAndGet(ms); }
    }
}
