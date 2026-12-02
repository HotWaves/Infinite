package com.infinite;

import com.infinite.data.Database;
import com.infinite.data.PlayerData;
import com.infinite.data.PlayerDataCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseTest {
    @TempDir Path dir;

    private Database open(File f) {
        return new Database(Database.Dialect.SQLITE, Database.sqliteConfig(f), "infinite_", Logger.getLogger("test"));
    }

    @Test void persistLoadUpdateAndRank() throws Exception {
        File f = dir.resolve("t.db").toFile();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        try (Database db = open(f)) {
            db.migrate();
            db.migrate(); // idempotent
            PlayerData d = new PlayerData(a, "Alice");
            d.cash(new BigDecimal("1.5e300"));
            d.owned("basic", 42);
            db.saveBatch(List.of(
                    new Database.SaveRecord(a, "Alice", PlayerDataCodec.encode(d), new double[]{300, 10, 42, 1, 0, 0}, 1),
                    new Database.SaveRecord(b, "Bob", "{}", new double[]{500, 5, 7, 3, 0, 0}, 1)));
            d.owned("basic", 43);
            db.saveBatch(List.of(new Database.SaveRecord(a, "Alice", PlayerDataCodec.encode(d), new double[]{600, 10, 43, 1, 0, 0}, 2)));
        }
        try (Database db = open(f)) { // reopen: data survived
            db.migrate();
            PlayerData r = PlayerDataCodec.decode(a, null, db.load(a).orElseThrow(), null);
            assertEquals(43, r.owned("basic"));
            assertEquals(0, new BigDecimal("1.5e300").compareTo(r.cash()));
            assertEquals("Alice", r.name());
            var top = db.top(0, 10);
            assertEquals(2, top.size());
            assertEquals("Alice", top.getFirst().name());
            assertEquals(b, db.findByName("bob").orElseThrow());
            assertTrue(db.load(UUID.randomUUID()).isEmpty());
            db.delete(b);
            assertTrue(db.load(b).isEmpty());
        }
    }
}
