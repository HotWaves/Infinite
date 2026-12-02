package com.infinite.service;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.GameEngine.Purchase;
import com.infinite.engine.GameEngine.Status;
import com.infinite.engine.PlayerSession;
import com.infinite.model.CosmicGeneratorDef;
import com.infinite.model.Currency;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.math.BigDecimal;

/**
 * Player-facing actions (from menus and commands) with validation, rate limiting and feedback.
 * All calls run on the main thread; the engine re-validates everything server-side.
 */
public final class ActionService {
    private final Infinite plugin;

    public ActionService(Infinite plugin) { this.plugin = plugin; }

    private GameEngine engine() { return plugin.engine(); }

    public void send(Player p, String key, String... args) { p.sendMessage(engine().content().messages.get(key, args)); }

    public void error(Player p, String key, String... args) {
        send(p, key, args);
        sound(p, plugin.theme().errorSound());
    }

    public void sound(Player p, String key) {
        if (key == null || key.isBlank()) return;
        try { p.playSound(Sound.sound(Key.key(key), Sound.Source.MASTER, 0.6f, 1.2f)); }
        catch (Exception ignored) { /* invalid key in config */ }
    }

    private PlayerSession session(Player p) {
        PlayerSession s = plugin.players().get(p);
        if (s == null) send(p, "not-loaded");
        return s;
    }

    private boolean gate(Player p, PlayerSession s) {
        if (engine().tryAction(s)) return true;
        send(p, "slow-down");
        return false;
    }

    /** Returns the purchase result, or null if the action was refused (not loaded / rate-limited). */
    public Purchase buyGenerator(Player p, String id, String mode) {
        PlayerSession s = session(p);
        if (s == null || !gate(p, s)) return null;
        Purchase r = engine().buyGenerator(s, id, mode);
        GeneratorDef g = engine().content().generatorById.get(id);
        report(p, r, g == null ? id : g.name(), Currency.CASH, () -> send(p, "purchase-generator", "amount", NumberFormatter.format(r.quantity()),
                "name", g.name(), "cost", "$" + NumberFormatter.format(r.cost())));
        return r;
    }

    public void buyUpgrade(Player p, String id) {
        PlayerSession s = session(p);
        if (s == null || !gate(p, s)) return;
        UpgradeDef u = engine().content().upgradeById.get(id);
        Purchase r = engine().buyUpgrade(s, id);
        if (u == null) return;
        report(p, r, u.name(), u.currency(), () -> send(p, "purchase-upgrade", "name", u.name(), "level", String.valueOf(s.data.level(id)),
                "cost", u.currency().symbol + NumberFormatter.format(r.cost())));
        if (r.status() == Status.NOT_ENOUGH) error(p, "not-enough", "currency", u.currency().display, "cost", NumberFormatter.format(engine().upgradeCost(s, u)));
    }

    public void buyCosmic(Player p, String id, long qty) {
        PlayerSession s = session(p);
        if (s == null || !gate(p, s)) return;
        Purchase r = engine().buyCosmic(s, id, qty);
        CosmicGeneratorDef g = engine().content().cosmicGenerators.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
        if (g == null) return;
        report(p, r, g.name(), Currency.COSMIC_ESSENCE, () -> send(p, "purchase-generator", "amount", String.valueOf(qty), "name", g.name(),
                "cost", "✦" + NumberFormatter.format(r.cost())));
    }

    private void report(Player p, Purchase r, String name, Currency c, Runnable ok) {
        switch (r.status()) {
            case OK -> { ok.run(); sound(p, plugin.theme().purchaseSound()); }
            case NOT_ENOUGH -> { if (c != null && r.cost().signum() > 0) error(p, "not-enough", "currency", c.display, "cost", NumberFormatter.format(r.cost())); }
            case LOCKED -> error(p, "locked");
            case MAXED -> error(p, "maxed");
            case PREREQUISITE -> error(p, "prerequisite");
            default -> sound(p, plugin.theme().errorSound());
        }
    }

    public void collect(Player p) {
        PlayerSession s = session(p);
        if (s == null || !gate(p, s)) return;
        BigDecimal offline = engine().claimOffline(s);
        if (offline.signum() > 0) send(p, "offline-collected", "amount", NumberFormatter.format(offline));
        BigDecimal got = engine().collect(s);
        if (got.signum() > 0) {
            send(p, "collected", "amount", NumberFormatter.format(got));
            sound(p, plugin.theme().purchaseSound());
        } else if (offline.signum() <= 0) send(p, "nothing-to-collect");
        s.storageWarned = false;
    }

    public void claimOffline(Player p) {
        PlayerSession s = session(p);
        if (s == null || !gate(p, s)) return;
        BigDecimal got = engine().claimOffline(s);
        if (got.signum() > 0) {
            send(p, "offline-collected", "amount", NumberFormatter.format(got));
            sound(p, plugin.theme().purchaseSound());
        } else send(p, "nothing-to-collect");
    }

    public void overclock(Player p) {
        PlayerSession s = session(p);
        if (s == null || !gate(p, s)) return;
        Status st = engine().activateOverclock(s);
        switch (st) {
            case OK -> {
                send(p, "overclock-on", "multiplier", NumberFormatter.format(BigMath.of(engine().overclockMultiplier(s))),
                        "duration", NumberFormatter.duration((s.data.overclockUntil() - engine().now()) / 1000));
                sound(p, "minecraft:entity.blaze.shoot");
            }
            case COOLDOWN -> error(p, "overclock-cooldown", "time", NumberFormatter.duration((s.data.overclockReadyAt() - engine().now()) / 1000));
            default -> error(p, "locked");
        }
    }

    /** Performs a layer reset. {@code automatic} = triggered by Auto Prestige. */
    public boolean reset(Player p, String layerId, boolean automatic) {
        PlayerSession s = session(p);
        if (s == null) return false;
        if (!automatic && !gate(p, s)) return false;
        LayerDef l = engine().content().layer(layerId);
        if (l == null) return false;
        GameEngine.ResetResult r = engine().performReset(s, layerId);
        if (r.status() != Status.OK) {
            if (!automatic) error(p, "reset-not-ready", "layer", l.name());
            return false;
        }
        String reward = NumberFormatter.format(r.reward());
        if (automatic) send(p, "auto-reset", "color", l.color(), "layer", l.name(), "reward", reward, "currency", l.currency().display);
        else {
            send(p, "reset-done", "color", l.color(), "layer", l.name(), "reward", reward, "currency", l.currency().display);
            if (plugin.hub().enabled()) plugin.hub().resetAnimation(p, l, reward);
            else sound(p, "minecraft:ui.toast.challenge_complete");
            if (!l.id().equals(engine().content().layers.getFirst().id())) {
                Bukkit.broadcast(engine().content().messages.get("reset-broadcast", "player", p.getName(), "color", l.color(),
                        "layer", l.name(), "reward", reward, "currency", l.currency().display));
            }
        }
        plugin.hud().update(p, true);
        return true;
    }

    public void toggleAutomation(Player p, String id) {
        PlayerSession s = session(p);
        if (s == null) return;
        if (!engine().automationUnlocked(s, id)) { error(p, "automation-locked"); return; }
        boolean now = !plugin.automation().enabled(s, id);
        s.data.setting("auto." + id, Boolean.toString(now));
        var def = engine().content().automation.get(id);
        send(p, "automation-toggled", "name", def.name(), "status", now ? "<#5CFF9D>ENABLED" : "<#FF5C5C>DISABLED");
        sound(p, "minecraft:ui.button.click");
    }

}
