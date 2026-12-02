package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.engine.PlayerSession;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * A holographic wall terminal: header, {@value #ROWS} clickable rows and a footer with
 * previous / tab / next buttons. Backdrop and hitboxes are shared; text is per player.
 */
public final class Terminal {
    public static final int ROWS = 6;
    private static final double ROW_GAP = 0.42;

    /** left = left-click (attack), sneak = player sneaking. */
    public interface Action { void click(Player p, boolean left, boolean sneak); }

    public record Row(String text, Action action) {
        public static Row info(String text) { return new Row(text, null); }
    }

    public record Tab(String name, Predicate<PlayerSession> visible, BiFunction<Player, PlayerSession, List<Row>> rows) {}

    private final Infinite plugin;
    private final String title;
    private final List<Tab> tabs;
    private final World world;
    private final Location anchor;   // on the wall, panel centre, at floor height
    private final Vector facing;     // into the room
    private final Vector right;      // viewer's right
    private final float yaw;
    private final List<Entity> shared = new ArrayList<>();
    private final Map<UUID, Integer> rowHit = new HashMap<>();  // hitbox -> row, -1 prev, -2 tab, -3 next
    private final Map<UUID, TextDisplay[]> texts = new HashMap<>();
    private final Map<UUID, int[]> state = new HashMap<>();     // player -> {tab, page}
    private final Map<UUID, List<Row>> lastRows = new HashMap<>();

    public Terminal(Infinite plugin, World world, Location anchor, Vector facing, String title, List<Tab> tabs) {
        this.plugin = plugin;
        this.world = world;
        this.anchor = anchor.clone();
        this.facing = facing.clone().normalize();
        this.right = this.facing.clone().multiply(-1).crossProduct(new Vector(0, 1, 0)).normalize();
        this.yaw = (float) Math.toDegrees(Math.atan2(-this.facing.getX(), this.facing.getZ()));
        this.title = title;
        this.tabs = tabs;
        build();
    }

    private double rowY(int i) { return 3.35 - i * ROW_GAP; }

    private Location at(double side, double y, double out) {
        Location l = anchor.clone().add(right.clone().multiply(side)).add(facing.clone().multiply(out));
        l.setY(anchor.getY() + y);
        l.setYaw(yaw);
        l.setPitch(0);
        return l;
    }

    private void build() {
        Location base = at(0, 0, 0.02);
        // backdrop panel + glowing frame
        shared.add(Holo.block(world, base, Material.BLACK_STAINED_GLASS, 4.0f, 4.3f, 0.04f, 0.6f, true, false));
        shared.add(Holo.block(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.06f, 0.08f, 4.9f, true, true));
        shared.add(Holo.block(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.06f, 0.08f, 0.55f, true, true));
        shared.add(Holo.block(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.03f, 0.08f, 4.2f, true, true));
        shared.add(Holo.block(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.03f, 0.08f, 0.95f, true, true));
        // side pylons
        for (int s = -1; s <= 1; s += 2) {
            shared.add(Holo.block(world, at(s * 2.2, 0, 0.05), Material.POLISHED_BLACKSTONE_BRICKS, 0.25f, 5.0f, 0.25f, 0f, true, false));
            shared.add(Holo.block(world, at(s * 2.2, 0, 0.05), Material.SEA_LANTERN, 0.3f, 0.3f, 0.3f, 5.0f, true, true));
        }
        // shared hitboxes: 3 cells per row, 3 footer buttons
        for (int r = 0; r < ROWS; r++) {
            for (int c = -1; c <= 1; c++) {
                Interaction in = Holo.hitbox(world, at(c * 1.15, rowY(r) - 0.2, 0.55), 1.1f, 0.4f);
                shared.add(in);
                rowHit.put(in.getUniqueId(), r);
            }
        }
        int[] codes = {-1, -2, -3};
        for (int c = -1; c <= 1; c++) {
            Interaction in = Holo.hitbox(world, at(c * 1.15, 0.6, 0.55), 1.1f, 0.4f);
            shared.add(in);
            rowHit.put(in.getUniqueId(), codes[c + 1]);
        }
    }

    // ---------------------------------------------------------------- players

    public void addPlayer(Player p) {
        removePlayer(p);
        TextDisplay[] t = new TextDisplay[ROWS + 2];
        t[0] = Holo.text(world, at(0, 4.35, 0.08), true, false, 0.9f);
        for (int r = 0; r < ROWS; r++) t[r + 1] = Holo.text(world, at(0, rowY(r) - 0.1, 0.08), true, false, 0.6f);
        t[ROWS + 1] = Holo.text(world, at(0, 0.6, 0.08), true, false, 0.55f);
        for (TextDisplay d : t) {
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
            p.showEntity(plugin, d);
        }
        texts.put(p.getUniqueId(), t);
        state.putIfAbsent(p.getUniqueId(), new int[]{0, 0});
        render(p);
    }

    public void removePlayer(Player p) {
        TextDisplay[] t = texts.remove(p.getUniqueId());
        if (t != null) for (TextDisplay d : t) d.remove();
        lastRows.remove(p.getUniqueId());
    }

    public void forget(UUID id) { state.remove(id); }

    private List<Tab> visibleTabs(PlayerSession s) {
        List<Tab> out = new ArrayList<>();
        for (Tab t : tabs) if (t.visible() == null || t.visible().test(s)) out.add(t);
        return out;
    }

    public void render(Player p) {
        TextDisplay[] t = texts.get(p.getUniqueId());
        PlayerSession s = plugin.players().get(p);
        if (t == null || s == null) return;
        int[] st = state.get(p.getUniqueId());
        List<Tab> vis = visibleTabs(s);
        if (vis.isEmpty()) return;
        if (st[0] >= vis.size()) st[0] = 0;
        Tab tab = vis.get(st[0]);
        List<Row> rows = tab.rows().apply(p, s);
        int pages = Math.max(1, (rows.size() + ROWS - 1) / ROWS);
        if (st[1] >= pages) st[1] = pages - 1;
        int start = st[1] * ROWS;
        List<Row> shown = new ArrayList<>();
        for (int i = 0; i < ROWS; i++) {
            Row r = start + i < rows.size() ? rows.get(start + i) : null;
            shown.add(r);
            Holo.set(t[i + 1], r == null ? "" : r.text());
        }
        lastRows.put(p.getUniqueId(), shown);
        Holo.set(t[0], title + (vis.size() > 1 ? "\n<#8C93A8>" + tab.name() : "\n<#8C93A8>" + tab.name()));
        String tabsLine = vis.size() > 1 ? "<#4FD8FF>⟳ " + tab.name() + " <#5A6072>(" + (st[0] + 1) + "/" + vis.size() + ")" : "<#5A6072>" + tab.name();
        Holo.set(t[ROWS + 1], (st[1] > 0 ? "<white>◀ Prev" : "<#2A2F3C>◀ Prev") + "       " + tabsLine + "       "
                + (st[1] < pages - 1 ? "<white>Next ▶" : "<#2A2F3C>Next ▶") + "\n<#5A6072>Page " + (st[1] + 1) + "/" + pages
                + "  ·  Right-click: use  ·  Left-click: info");
    }

    /** Returns true if the entity is one of this terminal's hitboxes. */
    public boolean click(Player p, Entity target, boolean left) {
        Integer code = rowHit.get(target.getUniqueId());
        if (code == null) return false;
        int[] st = state.computeIfAbsent(p.getUniqueId(), k -> new int[]{0, 0});
        switch (code) {
            case -1 -> { if (st[1] > 0) st[1]--; }
            case -3 -> st[1]++;
            case -2 -> { st[0]++; st[1] = 0; }
            default -> {
                List<Row> rows = lastRows.get(p.getUniqueId());
                Row r = rows == null || code >= rows.size() ? null : rows.get(code);
                if (r != null && r.action() != null) r.action().click(p, left, p.isSneaking());
            }
        }
        plugin.actions().sound(p, "minecraft:ui.button.click");
        render(p);
        return true;
    }

    public boolean owns(Entity e) { return rowHit.containsKey(e.getUniqueId()) || shared.contains(e); }

    public void remove() {
        shared.forEach(Entity::remove);
        shared.clear();
        for (TextDisplay[] t : texts.values()) for (Display d : t) d.remove();
        texts.clear();
    }
}
