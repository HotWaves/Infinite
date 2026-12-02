package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.engine.PlayerSession;
import com.infinite.util.Text;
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

    /** A clickable line. {@code lore} is shown in the inspector panel when the row is selected. */
    /** {@code highlight}: the row the tutorial or goal tip wants the player to use (gold glow + arrow). */
    public record Row(String text, Action action, java.util.function.Supplier<List<String>> lore, boolean highlight) {
        public Row(String text, Action action, java.util.function.Supplier<List<String>> lore) { this(text, action, lore, false); }
        public Row(String text, Action action) { this(text, action, null, false); }
        public static Row info(String text) { return new Row(text, null, null); }
    }

    /** {@code done}: when true the tab name is shown in lime (e.g. every upgrade in it is maxed). */
    /**
     * {@code done}: tab name shown in lime (e.g. every upgrade maxed). {@code fresh}: number of newly unlocked
     * entries the player hasn't looked at yet (shown as "+N NEW"). {@code viewed}: called while the tab is open.
     */
    public record Tab(String name, Predicate<PlayerSession> visible, BiFunction<Player, PlayerSession, List<Row>> rows,
                      Predicate<PlayerSession> done, java.util.function.ToIntFunction<PlayerSession> fresh,
                      java.util.function.Consumer<PlayerSession> viewed) {
        public Tab(String name, Predicate<PlayerSession> visible, BiFunction<Player, PlayerSession, List<Row>> rows) { this(name, visible, rows, null, null, null); }
        public Tab(String name, Predicate<PlayerSession> visible, BiFunction<Player, PlayerSession, List<Row>> rows, Predicate<PlayerSession> done) { this(name, visible, rows, done, null, null); }
    }

    private final Infinite plugin;
    private final String title;
    private final String subtitle;
    private final List<String> guide;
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
    private final Map<UUID, Integer> selected = new HashMap<>();   // player -> absolute row index
    private final java.util.Set<UUID> shownTo = new java.util.HashSet<>();
    private Predicate<PlayerSession> unlocked;

    public Terminal(Infinite plugin, World world, Location anchor, Vector facing, String title, String subtitle, List<String> guide, List<Tab> tabs) {
        this.plugin = plugin;
        this.world = world;
        this.anchor = anchor.clone();
        this.facing = facing.clone().normalize();
        this.right = this.facing.clone().multiply(-1).crossProduct(new Vector(0, 1, 0)).normalize();
        this.yaw = (float) Math.toDegrees(Math.atan2(-this.facing.getX(), this.facing.getZ()));
        this.title = title;
        this.subtitle = subtitle;
        this.guide = guide;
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

    private static <T extends Entity> List<T> hidden(List<T> list) {
        for (T e : list) e.setVisibleByDefault(false);
        return list;
    }

    /** The whole terminal (frame, text, hitboxes) is only shown to players this returns true for. */
    public Terminal visibleWhen(Predicate<PlayerSession> p) { this.unlocked = p; return this; }

    private void setShown(Player p, boolean show, TextDisplay[] t) {
        for (Entity e : shared) { if (show) p.showEntity(plugin, e); else p.hideEntity(plugin, e); }
        if (t != null) for (TextDisplay d : t) { if (show) p.showEntity(plugin, d); else p.hideEntity(plugin, d); }
        if (show) shownTo.add(p.getUniqueId()); else shownTo.remove(p.getUniqueId());
    }

    private void build() {
        Location base = at(0, 0, 0.02);
        // backdrop panel + glowing frame
        shared.addAll(hidden(Holo.blocks(world, base, Material.BLACK_STAINED_GLASS, 4.0f, 4.3f, 0.04f, 0.6f, true, false)));
        shared.addAll(hidden(Holo.blocks(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.06f, 0.08f, 4.9f, true, true)));
        shared.addAll(hidden(Holo.blocks(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.06f, 0.08f, 0.55f, true, true)));
        shared.addAll(hidden(Holo.blocks(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.03f, 0.08f, 4.2f, true, true)));
        shared.addAll(hidden(Holo.blocks(world, base, Material.CYAN_STAINED_GLASS, 4.2f, 0.03f, 0.08f, 0.95f, true, true)));
        // side pylons
        for (int s = -1; s <= 1; s += 2) {
            shared.addAll(hidden(Holo.blocks(world, at(s * 2.2, 0, 0.05), Material.POLISHED_BLACKSTONE_BRICKS, 0.25f, 5.0f, 0.25f, 0f, true, false)));
            shared.addAll(hidden(Holo.blocks(world, at(s * 2.2, 0, 0.05), Material.SEA_LANTERN, 0.3f, 0.3f, 0.3f, 5.0f, true, true)));
        }
        // inspector panel (lore) to the viewer's right
        Location ins = at(3.75, 0, 0.02);
        shared.addAll(hidden(Holo.blocks(world, ins, Material.BLACK_STAINED_GLASS, 2.7f, 3.9f, 0.04f, 0.9f, true, false)));
        shared.addAll(hidden(Holo.blocks(world, ins, Material.PURPLE_STAINED_GLASS, 2.8f, 0.05f, 0.08f, 4.8f, true, true)));
        shared.addAll(hidden(Holo.blocks(world, ins, Material.PURPLE_STAINED_GLASS, 2.8f, 0.05f, 0.08f, 0.85f, true, true)));
        shared.addAll(hidden(Holo.blocks(world, at(5.2, 0, 0.05), Material.POLISHED_BLACKSTONE_BRICKS, 0.2f, 4.9f, 0.2f, 0f, true, false)));
        shared.addAll(hidden(Holo.blocks(world, at(5.2, 0, 0.05), Material.AMETHYST_BLOCK, 0.26f, 0.26f, 0.26f, 4.9f, true, true)));
        // shared hitboxes. Interaction boxes are axis-aligned and as deep as they are wide, so use thin
        // 0.2 cells centred ON the panel plane: the front face lands right at the text (no box floating
        // in front of it) and the shallow depth removes the row-above/below parallax.
        final float cell = 0.2f;
        final int cols = 19;   // 3.8 blocks
        double x0 = -cols * cell / 2 + cell / 2;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < cols; c++) {
                Interaction in = Holo.hitbox(world, at(x0 + c * cell, rowY(r) - ROW_GAP / 2, 0.0), cell, (float) ROW_GAP);
                in.setVisibleByDefault(false);
                shared.add(in);
                rowHit.put(in.getUniqueId(), r);
            }
        }
        int[] codes = {-1, -2, -3};
        for (int c = 0; c < cols; c++) {
            Interaction in = Holo.hitbox(world, at(x0 + c * cell, 0.55, 0.0), cell, 0.4f);
            in.setVisibleByDefault(false);
            shared.add(in);
            int third = Math.min(2, c * 3 / cols);
            rowHit.put(in.getUniqueId(), codes[third]);
        }
    }

    // ---------------------------------------------------------------- players

    public void addPlayer(Player p) {
        removePlayer(p);
        TextDisplay[] t = new TextDisplay[ROWS + 3];
        t[0] = Holo.text(world, at(0, 4.3, 0.08), true, false, 0.7f);
        for (int r = 0; r < ROWS; r++) t[r + 1] = Holo.text(world, at(0, rowY(r) - 0.09, 0.08), true, false, 0.6f);
        t[ROWS + 1] = Holo.text(world, at(0, 0.6, 0.08), true, false, 0.55f);
        t[ROWS + 2] = Holo.text(world, at(3.75, 1.0, 0.08), true, false, 0.45f);
        t[ROWS + 2].setLineWidth(210);
        for (TextDisplay d : t) {
            if (d != t[ROWS + 2]) d.setAlignment(TextDisplay.TextAlignment.CENTER);
            else d.setAlignment(TextDisplay.TextAlignment.LEFT);
        }
        texts.put(p.getUniqueId(), t);
        state.putIfAbsent(p.getUniqueId(), new int[]{0, 0});
        render(p);
    }

    public void removePlayer(Player p) {
        TextDisplay[] t = texts.remove(p.getUniqueId());
        if (t != null) for (TextDisplay d : t) d.remove();
        if (shownTo.contains(p.getUniqueId()) && p.isOnline()) setShown(p, false, null);
        shownTo.remove(p.getUniqueId());
        lastRows.remove(p.getUniqueId());
        selected.remove(p.getUniqueId());
    }

    public void forget(UUID id) { state.remove(id); shownTo.remove(id); }

    private List<Tab> visibleTabs(PlayerSession s) {
        List<Tab> out = new ArrayList<>();
        for (Tab t : tabs) if (t.visible() == null || t.visible().test(s)) out.add(t);
        return out;
    }

    public void render(Player p) {
        TextDisplay[] t = texts.get(p.getUniqueId());
        PlayerSession s = plugin.players().get(p);
        if (t == null || s == null) return;
        boolean open = unlocked == null || unlocked.test(s);
        if (open != shownTo.contains(p.getUniqueId())) setShown(p, open, t);
        if (!open) return;
        int[] st = state.get(p.getUniqueId());
        List<Tab> vis = visibleTabs(s);
        if (vis.isEmpty()) return;
        if (st[0] >= vis.size()) st[0] = 0;
        Tab tab = vis.get(st[0]);
        if (tab.viewed() != null && p.getWorld().equals(world) && p.getLocation().distanceSquared(anchor) < 100) tab.viewed().accept(s);
        List<Row> rows = tab.rows().apply(p, s);
        int pages = Math.max(1, (rows.size() + ROWS - 1) / ROWS);
        if (st[1] >= pages) st[1] = pages - 1;
        int start = st[1] * ROWS;
        Integer sel = selected.get(p.getUniqueId());
        List<Row> shown = new ArrayList<>();
        Row selRow = null;
        for (int i = 0; i < ROWS; i++) {
            Row r = start + i < rows.size() ? rows.get(start + i) : null;
            shown.add(r);
            boolean isSel = r != null && sel != null && sel == start + i;
            if (isSel) selRow = r;
            boolean hl = r != null && r.highlight();
            // the recommended row always wins over the remembered selection, so it can't be hidden by it
            String txt = r == null ? "" : hl ? "<#FFD98A><bold>➜</bold></#FFD98A> " + r.text() + " <#FFD98A><bold>←</bold>"
                    : isSel ? "<#7FD4FF>▸ </#7FD4FF>" + r.text() + "<#7FD4FF> ◂" : r.text();
            Holo.fit(t[i + 1], txt, 0.6f, 3.7);
            t[i + 1].setBackgroundColor(hl ? org.bukkit.Color.fromARGB(((int) (System.currentTimeMillis() / 500) % 2 == 0) ? 90 : 45, 255, 200, 90)
                    : isSel ? org.bukkit.Color.fromARGB(60, 79, 160, 255)
                    : org.bukkit.Color.fromARGB(0, 0, 0, 0));
        }
        if (sel != null && sel < rows.size() && selRow == null) selRow = rows.get(sel);
        lastRows.put(p.getUniqueId(), shown);
        Holo.fit(t[0], title + "\n<#8C93A8><italic>" + subtitle, 0.7f, 3.7);
        // which other tab holds the recommended upgrade (shown in gold so the player knows where to go)
        int hlTab = -1;
        for (int ti = 0; ti < vis.size() && hlTab < 0; ti++) {
            if (ti == st[0]) continue;
            for (Row r : vis.get(ti).rows().apply(p, s)) if (r.highlight()) { hlTab = ti; break; }
        }
        StringBuilder tabsLine = new StringBuilder();
        for (int i = 0; i < vis.size(); i++) {
            if (i > 0) tabsLine.append(" <#2A2F3C>│ ");
            String n = Text.strip(vis.get(i).name());
            boolean done = vis.get(i).done() != null && vis.get(i).done().test(s);
            int fresh = vis.get(i).fresh() == null ? 0 : vis.get(i).fresh().applyAsInt(s);
            boolean suggested = i == hlTab;
            String col = suggested ? "<#FFD98A>" : done ? "<#7FE8B6>" : i == st[0] ? "<#4FD8FF>" : "<#5A6072>";
            tabsLine.append(i == st[0] ? col + "<bold>" + n + "</bold>" : col + (suggested ? "➜ " : "") + n).append(done && !suggested ? " ✔" : "");
            if (fresh > 0 && i != st[0]) tabsLine.append(" <#FF9EE6><bold>+").append(fresh).append(" NEW</bold>");
        }
        // the highlighted (recommended) row lives on another tab or page: say where
        String where = null;
        boolean onScreen = shown.stream().anyMatch(r -> r != null && r.highlight());
        if (!onScreen) {
            for (int ti = 0; ti < vis.size() && where == null; ti++) {
                List<Row> rs = ti == st[0] ? rows : vis.get(ti).rows().apply(p, s);
                for (int ri = 0; ri < rs.size(); ri++) if (rs.get(ri).highlight()) {
                    where = ti == st[0] ? "page " + (ri / ROWS + 1) : Text.strip(vis.get(ti).name()) + " tab";
                    break;
                }
            }
        }
        if (where != null) tabsLine.append("\n<#FFD98A><bold>➜</bold> Recommended upgrade on the ").append(where);
        Holo.fit(t[ROWS + 1], tabsLine + "\n" + (st[1] > 0 ? "<white>◀ Prev" : "<#2A2F3C>◀ Prev")
                + "      <#8C93A8>◀ Tab ▶ <#5A6072>(left / right click) Page " + (st[1] + 1) + "/" + pages + "      "
                + (st[1] < pages - 1 ? "<white>Next ▶" : "<#2A2F3C>Next ▶"), 0.55f, 3.8);
        List<String> lore = selRow != null && selRow.lore() != null ? selRow.lore().get() : null;
        StringBuilder li = new StringBuilder();
        if (lore != null) {
            li.append("<#B98CFF><bold>INSPECTOR</bold>\n");
            for (String l : lore) li.append(l).append('\n');
        } else {
            li.append("<#B98CFF><bold>HOW TO USE</bold>\n");
            for (String l : guide) li.append("<#8C93A8>").append(l).append('\n');
            li.append("\n<#5A6072>Left-click any line to inspect it.\n<#5A6072>Right-click to use it.");
        }
        Holo.set(t[ROWS + 2], li.toString().strip());
    }

    /** Returns true if the entity is one of this terminal's hitboxes. */
    public boolean click(Player p, Entity target, boolean left) {
        Integer code = rowHit.get(target.getUniqueId());
        if (code == null) return false;
        if (!shownTo.contains(p.getUniqueId())) return true;   // locked: ignore clicks
        int[] st = state.computeIfAbsent(p.getUniqueId(), k -> new int[]{0, 0});
        switch (code) {
            case -1 -> { if (st[1] > 0) st[1]--; selected.remove(p.getUniqueId()); }
            case -3 -> { st[1]++; selected.remove(p.getUniqueId()); }
            case -2 -> {   // left-click: previous tab, right-click: next tab (wraps around)
                int n = Math.max(1, visibleTabs(plugin.players().get(p)).size());
                st[0] = ((left ? st[0] - 1 : st[0] + 1) % n + n) % n;
                st[1] = 0;
                selected.remove(p.getUniqueId());
            }
            default -> {
                List<Row> rows = lastRows.get(p.getUniqueId());
                Row r = rows == null || code >= rows.size() ? null : rows.get(code);
                if (r != null) {
                    if (r.lore() != null) selected.put(p.getUniqueId(), st[1] * ROWS + code);
                    boolean inspectOnly = left && r.lore() != null;
                    if (r.action() != null && !inspectOnly) r.action().click(p, left, p.isSneaking());
                }
            }
        }
        plugin.actions().sound(p, "minecraft:ui.button.click");
        render(p);
        return true;
    }

    public Location anchor() { return anchor.clone().add(facing.clone().multiply(2.5)); }

    public boolean owns(Entity e) { return rowHit.containsKey(e.getUniqueId()) || shared.contains(e); }

    public void remove() {
        shared.forEach(Entity::remove);
        shared.clear();
        for (TextDisplay[] t : texts.values()) for (Display d : t) d.remove();
        texts.clear();
    }
}
