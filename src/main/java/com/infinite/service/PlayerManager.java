package com.infinite.service;

import com.infinite.Infinite;
import com.infinite.data.Database;
import com.infinite.data.PlayerData;
import com.infinite.data.PlayerDataCodec;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import com.infinite.util.BigMath;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Owns all live {@link PlayerSession}s and the load/save pipeline.
 * <ul>
 *   <li>Loads happen in AsyncPlayerPreLoginEvent (off-thread) through the ordered IO executor, so a
 *       reconnecting player always reads their latest save.</li>
 *   <li>Saves serialize on the main thread (consistent snapshot) and write asynchronously in batches.</li>
 * </ul>
 */
public final class PlayerManager {
    private final Infinite plugin;
    private final Map<UUID, PlayerSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerData> preloaded = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> newProfiles = new ConcurrentHashMap<>();

    public PlayerManager(Infinite plugin) { this.plugin = plugin; }

    public PlayerSession get(Player p) { return sessions.get(p.getUniqueId()); }
    public PlayerSession get(UUID id) { return sessions.get(id); }
    public Collection<PlayerSession> all() { return sessions.values(); }

    /** Blocking load — call ONLY from the async pre-login thread. Returns false if the DB failed. */
    public boolean preload(UUID uuid, String name) {
        try {
            Optional<String> json = plugin.executor().io(() -> {
                try { return plugin.database().load(uuid); }
                catch (Exception e) { throw new RuntimeException(e); }
            }).get(15, TimeUnit.SECONDS);
            PlayerData d = PlayerDataCodec.decode(uuid, null, json.orElse(null), plugin.getLogger());
            if (d.name() == null || !d.name().equals(name)) d.name(name);
            if (json.isEmpty()) newProfiles.put(uuid, true);
            preloaded.put(uuid, d);
            return true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to load profile of " + name + " (" + uuid + ")", e);
            return false;
        }
    }

    /** Main thread: attach the preloaded profile to the joining player. */
    public PlayerSession attach(Player p) {
        PlayerData d = preloaded.remove(p.getUniqueId());
        if (d == null) return null;
        GameEngine engine = plugin.engine();
        boolean fresh = newProfiles.remove(p.getUniqueId()) != null;
        if (fresh) engine.initializeNew(d);
        else {
            List<String> fixes = engine.sanitize(d);
            if (!fixes.isEmpty()) plugin.getLogger().warning("Repaired profile of " + p.getName() + ": " + fixes);
        }
        PlayerSession s = new PlayerSession(d);
        sessions.put(p.getUniqueId(), s);
        engine.refresh(s);
        engine.clampClaims(s);
        return s;
    }

    public void discardPreload(UUID uuid) {
        preloaded.remove(uuid);
        newProfiles.remove(uuid);
    }

    /** Main thread: player left. Records logout state and saves asynchronously. */
    public void detach(Player p) {
        PlayerSession s = sessions.remove(p.getUniqueId());
        if (s == null) return;
        plugin.engine().markLogout(s);
        submit(List.of(snapshot(s)));
    }

    /** Replaces a live session with a brand new profile (admin reset). */
    public PlayerSession replaceWithFresh(Player p) {
        PlayerData d = new PlayerData(p.getUniqueId(), p.getName());
        plugin.engine().initializeNew(d);
        d.markDirty();
        PlayerSession s = new PlayerSession(d);
        sessions.put(p.getUniqueId(), s);
        plugin.engine().refresh(s);
        return s;
    }

    public Database.SaveRecord snapshot(PlayerSession s) {
        PlayerData d = s.data;
        d.lastSeen(plugin.engine().now());
        String json = PlayerDataCodec.encode(d);
        d.clearDirty();
        double[] scores = {
                log(d.counter(PlayerData.C_LIFETIME)),
                log(s.income()),
                d.counter(PlayerData.C_PURCHASES).doubleValue(),
                d.counter("prestige_count").doubleValue(),
                d.counter("ascension_count").doubleValue(),
                d.counter("singularity_count").doubleValue() * 1000 + log(d.counter("essence_total"))
        };
        return new Database.SaveRecord(d.uuid(), d.name(), json, scores, System.currentTimeMillis());
    }

    private static double log(BigDecimal v) {
        return v.signum() <= 0 ? 0 : BigMath.log10(v.add(BigDecimal.ONE));
    }

    /** Autosave: snapshot all dirty sessions on the main thread, write in one async batch. */
    public CompletableFuture<Void> saveDirty(boolean all) {
        List<Database.SaveRecord> batch = new ArrayList<>();
        for (PlayerSession s : sessions.values()) if (all || s.data.dirty()) batch.add(snapshot(s));
        return submit(batch);
    }

    public CompletableFuture<Void> submit(List<Database.SaveRecord> batch) {
        if (batch.isEmpty()) return CompletableFuture.completedFuture(null);
        return plugin.executor().io(() -> {
            try {
                plugin.database().saveBatch(batch);
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to save " + batch.size() + " profile(s)", e);
                // re-mark live sessions dirty so the next autosave retries
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    for (Database.SaveRecord r : batch) {
                        PlayerSession s = sessions.get(r.uuid());
                        if (s != null) s.data.markDirty();
                    }
                });
            }
        });
    }

    /** Shutdown: record logout for everyone, save synchronously (bounded wait). */
    public void shutdown() {
        List<Database.SaveRecord> batch = new ArrayList<>();
        for (PlayerSession s : sessions.values()) {
            plugin.engine().markLogout(s);
            batch.add(snapshot(s));
        }
        sessions.clear();
        try {
            submit(batch).get(30, TimeUnit.SECONDS);
            plugin.getLogger().info("Saved " + batch.size() + " profile(s) on shutdown.");
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Shutdown save did not complete", e);
        }
    }

    // ------------------------------------------------------------------ offline admin edits

    public interface OfflineEdit { void apply(PlayerData d); }

    /**
     * Edits an offline player's profile on the IO thread (ordered with their loads/saves).
     * Completes with false when the player has no profile.
     */
    public CompletableFuture<Boolean> editOffline(UUID uuid, OfflineEdit edit) {
        return plugin.executor().io(() -> {
            try {
                Optional<String> json = plugin.database().load(uuid);
                if (json.isEmpty()) return false;
                PlayerData d = PlayerDataCodec.decode(uuid, null, json.get(), plugin.getLogger());
                edit.apply(d);
                var rec = new Database.SaveRecord(uuid, d.name(), PlayerDataCodec.encode(d),
                        new double[]{log(d.counter(PlayerData.C_LIFETIME)), 0, d.counter(PlayerData.C_PURCHASES).doubleValue(),
                                d.counter("prestige_count").doubleValue(), d.counter("ascension_count").doubleValue(),
                                d.counter("singularity_count").doubleValue() * 1000 + log(d.counter("essence_total"))},
                        System.currentTimeMillis());
                plugin.database().saveBatch(List.of(rec));
                return true;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public static void adjust(PlayerData d, Currency c, BigDecimal amount, boolean set) {
        if (set) d.setBalance(c, amount);
        else d.addBalance(c, amount);
    }
}
