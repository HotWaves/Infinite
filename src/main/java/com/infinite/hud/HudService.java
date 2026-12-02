package com.infinite.hud;

import com.infinite.Infinite;
import com.infinite.data.PlayerData;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import com.infinite.model.LayerDef;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sidebar HUD. Each player has a private scoreboard; lines use score custom names (no flicker, no
 * team hacks) and a line is only re-sent when its rendered text changed.
 */
public final class HudService {
    private final Infinite plugin;
    private final Map<UUID, Board> boards = new HashMap<>();
    private boolean enabled;
    private String title;
    private List<String> lines;

    private static final class Board {
        final Scoreboard scoreboard;
        final Objective objective;
        final Component[] last;
        String visibleKey = "";

        Board(Scoreboard sb, Objective o, int n) {
            scoreboard = sb;
            objective = o;
            last = new Component[n];
        }
    }

    public HudService(Infinite plugin) { this.plugin = plugin; }

    public void configure(boolean enabled, String title, List<String> lines) {
        this.enabled = enabled;
        this.title = title;
        this.lines = List.copyOf(lines.subList(0, Math.min(15, lines.size())));
        for (UUID id : List.copyOf(boards.keySet())) {
            Player p = Bukkit.getPlayer(id);
            remove(id, p);
            if (p != null) create(p);
        }
    }

    public boolean visible(Player p) {
        PlayerSession s = plugin.players().get(p);
        return enabled && s != null && s.data.settingBool("hud", true);
    }

    public void create(Player p) {
        if (!visible(p)) return;
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective o = sb.registerNewObjective("infinite", Criteria.DUMMY, Text.mm(title));
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        o.numberFormat(NumberFormat.blank());
        boards.put(p.getUniqueId(), new Board(sb, o, lines.size()));
        p.setScoreboard(sb);
        update(p, true);
    }

    public void remove(UUID id, Player p) {
        Board b = boards.remove(id);
        if (b != null && p != null && p.isOnline() && p.getScoreboard() == b.scoreboard)
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    public void toggle(Player p) {
        PlayerSession s = plugin.players().get(p);
        if (s == null) return;
        boolean now = !s.data.settingBool("hud", true);
        s.data.setting("hud", Boolean.toString(now));
        if (now) create(p); else remove(p.getUniqueId(), p);
    }

    /**
     * Lines that show a currency or layer the player hasn't reached yet are hidden, and blank spacer lines
     * collapse so the sidebar never has empty gaps.
     */
    public void update(Player p, boolean force) {
        Board b = boards.get(p.getUniqueId());
        PlayerSession s = plugin.players().get(p);
        if (b == null || s == null) return;
        TagResolver r = placeholders(s);
        int n = lines.size();
        boolean[] show = new boolean[n];
        Component[] rendered = new Component[n];
        boolean lastBlank = true;
        for (int i = 0; i < n; i++) {
            String raw = lines.get(i);
            if (!reached(s, raw)) continue;
            Component c = Text.mm(raw, r);
            boolean blank = Text.strip(raw).isBlank() || net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c).isBlank();
            if (blank && lastBlank) continue;
            show[i] = true;
            rendered[i] = c;
            lastBlank = blank;
        }
        // drop a trailing blank line
        for (int i = n - 1; i >= 0; i--) {
            if (!show[i]) continue;
            if (net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(rendered[i]).isBlank()) show[i] = false;
            break;
        }
        StringBuilder key = new StringBuilder();
        int visible = 0;
        for (boolean v : show) { key.append(v ? '1' : '0'); if (v) visible++; }
        boolean layoutChanged = !key.toString().equals(b.visibleKey);
        b.visibleKey = key.toString();
        int pos = 0;
        for (int i = 0; i < n; i++) {
            String entry = "l" + i;
            if (!show[i]) {
                if (layoutChanged) { b.scoreboard.resetScores(entry); b.last[i] = null; }
                continue;
            }
            Component c = rendered[i];
            var score = b.objective.getScore(entry);
            if (layoutChanged || force) score.setScore(visible - pos);
            pos++;
            if (!force && !layoutChanged && c.equals(b.last[i])) continue;
            b.last[i] = c;
            score.customName(c);
        }
    }

    /** A layer currency line is shown once that layer was reached (performed or currency held). */
    private boolean currencyReached(PlayerSession s, Currency c) {
        for (var l : plugin.engine().content().layers) if (l.currency() == c) return plugin.engine().layerReached(s, l);
        return s.data.balance(c).signum() > 0;
    }

    /** False for a line about something the player hasn't unlocked yet. */
    private boolean reached(PlayerSession s, String raw) {
        PlayerData d = s.data;
        if (raw.contains("<cores>")) return currencyReached(s, Currency.ENERGY_CORES);
        if (raw.contains("<shards>")) return currencyReached(s, Currency.QUANTUM_SHARDS);
        if (raw.contains("<essence>")) return currencyReached(s, Currency.COSMIC_ESSENCE);
        if (raw.contains("<rp>")) return d.balance(Currency.RESEARCH_POINTS).signum() > 0;
        var eng = plugin.engine();
        if (raw.contains("<cells>")) return eng.network.unlocked(s);
        if (raw.contains("<particles>")) return eng.lab.unlocked(s);
        if (raw.contains("<exotic>")) return eng.network.dimensionsUnlocked(s);
        if (raw.contains("<focus>")) return eng.specFocus(s) != null;
        if (raw.contains("<layer>")) return plugin.engine().highestLayer(s) != null;
        return true;
    }

    private TagResolver placeholders(PlayerSession s) {
        PlayerData d = s.data;
        String layer = "<#9FE7FF>Generators";
        for (LayerDef l : plugin.engine().content().layers) {
            if (d.counterLong(l.id() + "_count") > 0) layer = l.color() + l.name();
        }
        var e = plugin.engine();
        String event = e.eventMultiplier().compareTo(java.math.BigDecimal.ONE) > 0
                ? "<gradient:#FFD45C:#FF6BE6>Event x" + NumberFormatter.format(e.eventMultiplier()) + "</gradient> <gray>" + NumberFormatter.duration(e.eventRemainingMs() / 1000)
                : (e.now() < d.overclockUntil() ? "<#FF5C5C>Overclock <gray>" + NumberFormatter.duration((d.overclockUntil() - e.now()) / 1000)
                : (e.lab.active(s) != null ? "<#C79CFF>◉ " + com.infinite.util.Text.strip(e.lab.active(s).name()) + " <white>" + Math.round(e.lab.progress(s, e.lab.active(s)) * 100) + "%" : " "));
        String focusId = e.specFocus(s);
        var fp = focusId == null ? null : e.content().specPaths.get(focusId);
        return TagResolver.resolver(
                Placeholder.unparsed("cash", "$" + NumberFormatter.format(d.cash())),
                Placeholder.unparsed("income", "$" + NumberFormatter.format(s.income())),
                Placeholder.unparsed("stored", e.autoCollectActive(s) ? "auto" : "$" + NumberFormatter.format(d.uncollected())),
                Placeholder.unparsed("storage", e.autoCollectActive(s) ? "∞" : "$" + NumberFormatter.format(s.storageCap())),
                Placeholder.unparsed("generators", NumberFormatter.format(d.totalOwned())),
                Placeholder.unparsed("cores", NumberFormatter.format(d.balance(Currency.ENERGY_CORES))),
                Placeholder.unparsed("shards", NumberFormatter.format(d.balance(Currency.QUANTUM_SHARDS))),
                Placeholder.unparsed("essence", NumberFormatter.format(d.balance(Currency.COSMIC_ESSENCE))),
                Placeholder.unparsed("rp", NumberFormatter.format(d.balance(Currency.RESEARCH_POINTS))),
                Placeholder.unparsed("cells", NumberFormatter.format(d.balance(Currency.ENERGY_CELLS))),
                Placeholder.unparsed("particles", NumberFormatter.format(d.balance(Currency.QUANTUM_PARTICLES))),
                Placeholder.unparsed("exotic", NumberFormatter.format(d.balance(Currency.EXOTIC_MATTER))),
                Placeholder.parsed("focus", fp == null ? "<gray>none" : fp.color() + fp.name()),
                Placeholder.unparsed("title", d.title()),
                Placeholder.parsed("layer", layer),
                Placeholder.parsed("event", event));
    }

    public void clear() {
        for (UUID id : List.copyOf(boards.keySet())) remove(id, Bukkit.getPlayer(id));
    }
}
