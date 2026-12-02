package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.config.GameContent.Extractor;
import com.infinite.config.GameContent.NetworkSystem;
import com.infinite.engine.Network;
import com.infinite.engine.PlayerSession;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Production Deck: a separate floating platform south of the hub (through the spawn arch, over a glass
 * bridge) where the Production Network and Dimensional Production live as physical machines.
 * <ul>
 *   <li>Floor, bridge and network machines are shared; dimensional machines are shown per player once unlocked.</li>
 *   <li>Each machine has a per-player hologram (mode, rate, recipe) and a glowing core shown only while that
 *       player's system is actually running.</li>
 *   <li>Right-click a machine: cycle ON / OFF / AUTO. The diversion console: right +5%, left −5% (sneak x2).</li>
 * </ul>
 */
final class ProductionDeck {
    static final int Z0 = 32, Z1 = 58, X = 18;   // platform bounds (x -X..X)

    private final Infinite plugin;
    private final World world;
    private final int floorY;
    private final List<Entity> shared = new ArrayList<>();
    private final List<Display> spin = new ArrayList<>(), counter = new ArrayList<>();
    /** Machine id (system id, extractor id, or "console") → centre. */
    private final Map<String, Location> spots = new HashMap<>();
    private final Map<UUID, String> hitboxes = new HashMap<>();
    private final Map<String, BlockDisplay> cores = new HashMap<>();
    /** Dimensional machines: parts hidden by default, shown per player once unlocked. */
    private final Map<String, List<BlockDisplay>> privateParts = new HashMap<>();
    private final Map<UUID, Map<String, TextDisplay>> labels = new HashMap<>();
    private final Map<UUID, Set<String>> coresShown = new HashMap<>(), partsShown = new HashMap<>();

    ProductionDeck(Infinite plugin, World world, int floorY) {
        this.plugin = plugin;
        this.world = world;
        this.floorY = floorY;
    }

    Location boardAnchor() { return new Location(world, -X + 0.1, floorY + 1, 45.5); }

    Location entrance() { return new Location(world, 0.5, floorY + 1, Z0 + 1.5, 0, 0); }

    // ================================================================== build

    void build() {
        buildFloor();
        var c = plugin.engine().content();
        spots.put("console", loc(0, 37));
        int ex = 0;
        for (Extractor e : c.extractors) spots.put("ex:" + e.id(), loc(ex++ == 0 ? -7 : 7, 38));
        int n = 0, d = 0;
        for (NetworkSystem s : c.systems) {
            if (s.dimensional()) spots.put(s.id(), loc(-7 + 7 * (d % 3), 52 + 6 * (d++ / 3)));
            else spots.put(s.id(), loc(-7 + 7 * (n % 3), 45 + 6 * (n++ / 3)));
        }
        buildConsole(spots.get("console"));
        for (Extractor e : c.extractors) buildExtractor(e, spots.get("ex:" + e.id()));
        for (NetworkSystem s : c.systems) buildSystem(s, spots.get(s.id()));
        // pipes between neighbouring machines (decor, coloured by what flows through them)
        for (Extractor e : c.extractors) for (NetworkSystem s : c.systems)
            if (!s.dimensional() && s.inputs().containsKey(e.resource())) pipe(spots.get("ex:" + e.id()), spots.get(s.id()), glassFor(e.resource()));
        for (NetworkSystem a : c.systems) for (NetworkSystem b : c.systems)
            if (a != b && a.dimensional() == b.dimensional())
                for (var out : a.outputs().keySet()) if (b.inputs().containsKey(out)) pipe(spots.get(a.id()), spots.get(b.id()), glassFor(out));
        // sign
        TextDisplay title = Holo.text(world, new Location(world, 0.5, floorY + 5.2, Z0 + 0.5, 180, 0), true, true, 1.4f);   // faces the bridge
        title.text(Text.mm("<gradient:#FFB86B:#FFE45C><bold>PRODUCTION DECK</bold></gradient>"));
        title.setBillboard(Display.Billboard.FIXED);
        shared.add(title);
    }

    private Location loc(double x, double z) { return new Location(world, x + 0.5, floorY + 1, z + 0.5); }

    private void set(int x, int y, int z, Material m) { world.getBlockAt(x, y, z).setType(m, false); }

    private void buildFloor() {
        for (int x = -X - 1; x <= X + 1; x++) for (int z = Z0 - 1; z <= Z1 + 1; z++) {
            for (int y = floorY - 1; y <= floorY + 10; y++) set(x, y, z, Material.AIR);
            boolean edge = Math.abs(x) == X + 1 || z == Z0 - 1 || z == Z1 + 1;
            boolean rim = Math.abs(x) == X || z == Z0 || z == Z1;
            Material m = edge ? Material.ORANGE_STAINED_GLASS : rim ? Material.POLISHED_BLACKSTONE_BRICKS
                    : ((x + z) % 2 == 0 ? Material.BLACK_CONCRETE : Material.GRAY_CONCRETE);
            if (!edge && !rim && (x == 0 || x == 1) ) m = Material.ORANGE_STAINED_GLASS;   // walkway
            set(x, floorY, z, m);
            set(x, floorY - 1, z, edge || m == Material.ORANGE_STAINED_GLASS ? Material.SHROOMLIGHT : Material.POLISHED_BLACKSTONE);
        }
        // glass bridge from the hub's front edge (through the spawn arch) to the deck
        for (int z = 20; z < Z0 - 1; z++) for (int x = -1; x <= 2; x++) {
            boolean side = x == -1 || x == 2;
            set(x, floorY, z, side ? Material.ORANGE_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS);
            set(x, floorY - 1, z, side ? Material.SHROOMLIGHT : Material.SEA_LANTERN);
            for (int y = floorY + 1; y <= floorY + 4; y++) set(x, y, z, Material.AIR);
        }
    }

    private BlockDisplay part(Location c, Material m, float sx, float sy, float sz, float ox, float y, float oz, float tilt, boolean glow, int spinDir, String privateKey) {
        BlockDisplay last = null;
        for (BlockDisplay d : Holo.blocks(world, c, m, sx, sy, sz, ox, y, oz, tilt, privateKey == null, glow)) {
            shared.add(d);
            if (privateKey != null) privateParts.computeIfAbsent(privateKey, k -> new ArrayList<>()).add(d);
            if (spinDir > 0) spin.add(d); else if (spinDir < 0) counter.add(d);
            last = d;
        }
        return last;
    }

    private void pad(Location c, Material trim, String key) {
        part(c, Material.POLISHED_BLACKSTONE, 3.2f, 0.15f, 3.2f, 0, 0, 0, 0, false, 0, key);
        part(c, trim, 3.3f, 0.04f, 3.3f, 0, 0.15f, 0, 0, true, 0, key);
    }

    private void hitbox(String id, Location c, float w, float h) {
        Interaction in = Holo.hitbox(world, c, w, h);
        shared.add(in);
        hitboxes.put(in.getUniqueId(), id);
    }

    private void core(String id, Location c, Material m, float size, float y, String key) {
        BlockDisplay d = Holo.block(world, c, m, size, size, size, 0, y, 0, 45, false, true);
        d.setGlowing(true);
        shared.add(d);
        spin.add(d);
        cores.put(id, d);
    }

    private void buildConsole(Location c) {
        part(c, Material.POLISHED_BLACKSTONE_BRICKS, 1.6f, 1.0f, 0.8f, 0, 0, 0, 0, false, 0, null);
        part(c, Material.ORANGE_STAINED_GLASS, 1.4f, 0.5f, 0.05f, 0, 0.45f, -0.42f, 0, true, 0, null);
        part(c, Material.LEVER, 0.5f, 0.5f, 0.5f, 0, 1.0f, 0, 0, false, 0, null);
        part(c, Material.REDSTONE_LAMP, 0.25f, 0.25f, 0.25f, 0.55f, 1.0f, 0, 0, true, 0, null);
        hitbox("console", c, 1.8f, 1.6f);
    }

    private void buildExtractor(Extractor e, Location c) {
        pad(c, glassFor(e.resource()), null);
        boolean ore = e.resource() == com.infinite.model.Currency.ORE;
        if (ore) {   // drilling derrick
            for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2)
                part(c, Material.IRON_BARS, 0.15f, 3.2f, 0.15f, sx * 0.9f, 0.15f, sz * 0.9f, 0, false, 0, null);
            part(c, Material.POLISHED_DEEPSLATE, 2.0f, 0.2f, 2.0f, 0, 3.3f, 0, 0, false, 0, null);
            part(c, Material.COPPER_BLOCK, 0.6f, 0.6f, 0.6f, 0, 2.6f, 0, 0, false, 1, null);
            part(c, Material.END_ROD, 0.12f, 2.3f, 0.12f, 0, 0.3f, 0, 0, true, 0, null);
            part(c, Material.RAW_COPPER_BLOCK, 1.0f, 0.4f, 1.0f, 0, 0.15f, 0, 0, false, -1, null);
        } else {     // crystal harvester
            part(c, Material.CALCITE, 1.4f, 0.4f, 1.4f, 0, 0.15f, 0, 0, false, 0, null);
            for (int k = 0; k < 5; k++) {
                double a = Math.toRadians(k * 72);
                part(c, Material.AMETHYST_BLOCK, 0.3f, 0.9f + (k % 2) * 0.5f, 0.3f, (float) Math.cos(a) * 0.55f, 0.5f, (float) Math.sin(a) * 0.55f, 0, true, 0, null);
            }
            part(c, Material.LIGHT_BLUE_STAINED_GLASS, 0.7f, 0.7f, 0.7f, 0, 2.3f, 0, 45, true, 1, null);
        }
        core("ex:" + e.id(), c, ore ? Material.ORANGE_STAINED_GLASS : Material.CYAN_STAINED_GLASS, 0.4f, 1.6f, null);
        hitbox("ex:" + e.id(), c, 2.6f, 3.6f);
    }

    private void buildSystem(NetworkSystem s, Location c) {
        String key = s.dimensional() ? s.id() : null;
        Material out = glassFor(s.outputs().keySet().iterator().next());
        pad(c, out, key);
        switch (s.id()) {
            case "smelter" -> {
                part(c, Material.BLAST_FURNACE, 1.4f, 1.4f, 1.4f, 0, 0.15f, 0, 0, false, 0, key);
                part(c, Material.BRICKS, 0.5f, 1.6f, 0.5f, 0.45f, 1.55f, 0.45f, 0, false, 0, key);
                part(c, Material.CAMPFIRE, 0.5f, 0.4f, 0.5f, 0.45f, 3.15f, 0.45f, 0, true, 0, key);
                part(c, Material.MAGMA_BLOCK, 0.9f, 0.1f, 0.9f, 0, 1.55f, 0, 0, true, 0, key);
            }
            case "assembler" -> {
                part(c, Material.CRAFTER, 1.3f, 1.3f, 1.3f, 0, 0.15f, 0, 0, false, 0, key);
                for (int sx = -1; sx <= 1; sx += 2) {
                    part(c, Material.PISTON, 0.5f, 0.5f, 0.5f, sx * 0.95f, 0.6f, 0, 0, false, 0, key);
                    part(c, Material.IRON_BLOCK, 0.15f, 1.0f, 0.15f, sx * 0.95f, 1.1f, 0, 0, false, 0, key);
                }
                part(c, Material.ORANGE_STAINED_GLASS, 1.6f, 0.08f, 0.08f, 0, 2.2f, 0, 0, true, 1, key);
            }
            case "fabricator" -> {
                part(c, Material.RESPAWN_ANCHOR, 1.2f, 1.2f, 1.2f, 0, 0.15f, 0, 0, true, 0, key);
                part(c, Material.YELLOW_STAINED_GLASS, 1.0f, 1.2f, 1.0f, 0, 1.35f, 0, 0, true, -1, key);
                part(c, Material.GLOWSTONE, 0.35f, 0.35f, 0.35f, 0, 2.7f, 0, 45, true, 1, key);
            }
            case "collider" -> {
                part(c, Material.LODESTONE, 1.0f, 0.8f, 1.0f, 0, 0.15f, 0, 0, false, 0, key);
                for (int k = 0; k < 8; k++) {
                    double a = Math.toRadians(k * 45);
                    part(c, Material.PINK_STAINED_GLASS, 0.3f, 0.3f, 0.3f, (float) Math.cos(a) * 1.1f, 1.6f, (float) Math.sin(a) * 1.1f, 45, true, 1, key);
                }
                part(c, Material.MAGENTA_STAINED_GLASS, 2.4f, 0.06f, 2.4f, 0, 1.6f, 0, 45, true, -1, key);
            }
            case "reactor" -> {
                part(c, Material.OBSIDIAN, 1.2f, 0.4f, 1.2f, 0, 0.15f, 0, 0, false, 0, key);
                part(c, Material.BEACON, 0.8f, 0.8f, 0.8f, 0, 0.55f, 0, 0, true, 0, key);
                part(c, Material.CYAN_STAINED_GLASS, 1.4f, 1.8f, 1.4f, 0, 0.55f, 0, 0, true, 0, key);
                part(c, Material.END_ROD, 0.12f, 1.2f, 0.12f, 0, 2.35f, 0, 0, true, 0, key);
            }
            case "rift" -> {
                part(c, Material.CRYING_OBSIDIAN, 0.4f, 2.6f, 0.4f, -0.9f, 0.15f, 0, 0, true, 0, key);
                part(c, Material.CRYING_OBSIDIAN, 0.4f, 2.6f, 0.4f, 0.9f, 0.15f, 0, 0, true, 0, key);
                part(c, Material.CRYING_OBSIDIAN, 2.2f, 0.4f, 0.4f, 0, 2.75f, 0, 0, true, 0, key);
                part(c, Material.BLACK_STAINED_GLASS, 1.4f, 2.4f, 0.1f, 0, 0.35f, 0, 0, false, 0, key);
                part(c, Material.YELLOW_STAINED_GLASS, 0.5f, 0.5f, 0.5f, 0, 1.4f, 0, 45, true, 1, key);
            }
            default -> {   // any future system gets a generic converter
                part(c, Material.FURNACE, 1.2f, 1.2f, 1.2f, 0, 0.15f, 0, 0, false, 0, key);
                part(c, out, 0.9f, 0.9f, 0.9f, 0, 1.6f, 0, 45, true, 1, key);
            }
        }
        core(s.id(), c, out, 0.35f, 3.1f, key);
        hitbox(s.id(), c, 2.6f, 3.4f);
    }

    private void pipe(Location a, Location b, Material glass) {
        if (a == null || b == null) return;
        double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        // L-shaped pipe at low height: along z, then along x
        Location mid = a.clone();
        part(mid, glass, 0.18f, 0.18f, (float) Math.abs(dz), 0, 0.35f, (float) dz / 2, 0, true, 0, null);
        Location m2 = a.clone().add(0, 0, dz);
        if (Math.abs(dx) > 0.01) part(m2, glass, (float) Math.abs(dx), 0.18f, 0.18f, (float) dx / 2, 0.35f, 0, 0, true, 0, null);
    }

    private static Material glassFor(com.infinite.model.Currency c) {
        return switch (c) {
            case ORE -> Material.ORANGE_STAINED_GLASS;
            case CRYSTAL -> Material.LIGHT_BLUE_STAINED_GLASS;
            case ALLOY -> Material.LIGHT_GRAY_STAINED_GLASS;
            case COMPONENTS -> Material.YELLOW_STAINED_GLASS;
            case ENERGY_CELLS -> Material.LIME_STAINED_GLASS;
            case COSMIC_ENERGY -> Material.MAGENTA_STAINED_GLASS;
            case EXOTIC_MATTER -> Material.CYAN_STAINED_GLASS;
            default -> Material.PURPLE_STAINED_GLASS;
        };
    }

    // ================================================================== players

    void addPlayer(Player p) {
        removePlayer(p);
        Map<String, TextDisplay> map = new HashMap<>();
        for (var e : spots.entrySet()) {
            double h = e.getKey().equals("console") ? 2.0 : 4.3;
            TextDisplay t = Holo.text(world, e.getValue().clone().add(0, h, 0), false, false, 0.75f);
            t.setBackgroundColor(Color.fromARGB(150, 8, 10, 18));
            p.showEntity(plugin, t);
            map.put(e.getKey(), t);
        }
        labels.put(p.getUniqueId(), map);
        coresShown.put(p.getUniqueId(), new HashSet<>());
        partsShown.put(p.getUniqueId(), new HashSet<>());
        update(p);
    }

    void removePlayer(Player p) {
        Map<String, TextDisplay> map = labels.remove(p.getUniqueId());
        if (map != null) map.values().forEach(Entity::remove);
        coresShown.remove(p.getUniqueId());
        partsShown.remove(p.getUniqueId());
    }

    void update(Player p) {
        PlayerSession s = plugin.players().get(p);
        Map<String, TextDisplay> map = labels.get(p.getUniqueId());
        if (s == null || map == null) return;
        var e = plugin.engine();
        var net = e.network;
        Set<String> cs = coresShown.get(p.getUniqueId()), ps = partsShown.get(p.getUniqueId());
        // diversion console
        double div = net.divert(s);
        Holo.set(map.get("console"), !net.unlocked(s)
                ? "<#A3AEC7>🔒 <bold>DIVERSION</bold>\n<#FFD98A>" + String.join(", ", e.content().network.unlock().describe())
                : "<#FFD98A><bold>DIVERSION " + Math.round(div * 100) + "%</bold>\n" + Holo.bar(div / e.content().network.maxDivert(), 12)
                  + "\n<#5A6072>right +" + Math.round(e.content().network.divertStep() * 100) + "% · left −");
        for (Extractor ex : e.content().extractors) {
            double r = net.extractionRate(s, ex);
            Holo.set(map.get("ex:" + ex.id()), !net.unlocked(s) ? "<#A3AEC7>🔒 " + ex.resource().display + " extractor"
                    : ex.resource().color + "<bold>" + ex.resource().display.toUpperCase() + " EXTRACTOR</bold>\n<white>"
                      + ex.resource().symbol + " " + NumberFormatter.format(s.data.balance(ex.resource())) + (r > 0 ? " <#7FE8B6>+" + NumberFormatter.format(BigMath.of(r)) + "/s" : " <#5A6072>idle (set a diversion)"));
            showCore(p, cs, "ex:" + ex.id(), r > 0);
        }
        for (NetworkSystem sys : e.content().systems) {
            boolean groupOpen = sys.dimensional() ? net.dimensionsUnlocked(s) : true;
            if (sys.dimensional()) {
                boolean show = groupOpen;
                if (show != ps.contains(sys.id())) {
                    for (BlockDisplay d : privateParts.getOrDefault(sys.id(), List.of())) { if (show) p.showEntity(plugin, d); else p.hideEntity(plugin, d); }
                    if (show) ps.add(sys.id()); else ps.remove(sys.id());
                }
            }
            TextDisplay label = map.get(sys.id());
            if (!groupOpen) { Holo.set(label, ""); label.setBackgroundColor(Color.fromARGB(0, 0, 0, 0)); showCore(p, cs, sys.id(), false); continue; }
            label.setBackgroundColor(Color.fromARGB(150, 8, 10, 18));
            double crafts = s.netCrafts.getOrDefault(sys.id(), 0d);
            boolean unlocked = net.systemUnlocked(s, sys);
            String text;
            if (!unlocked) text = "<#A3AEC7>🔒 " + Text.strip(sys.name()) + "\n<#FFD98A>" + String.join(", ", sys.unlock().describe());
            else {
                Network.Mode m = net.mode(s, sys);
                String state = m == Network.Mode.OFF ? "<#FF8A8A>OFF" : crafts > 0 ? "<#7FE8B6>" + m.name() + " <white>" + NumberFormatter.format(BigMath.of(crafts)) + "/s"
                        : "<#FFD98A>" + (m == Network.Mode.AUTO ? "AUTO idle" : "starved");
                text = sys.name() + "\n" + recipe(sys) + "\n" + state + "\n<#5A6072>right-click: change mode";
            }
            Holo.set(label, text);
            showCore(p, cs, sys.id(), unlocked && crafts > 0);
        }
    }

    private void showCore(Player p, Set<String> shown, String id, boolean on) {
        BlockDisplay d = cores.get(id);
        if (d == null || on == shown.contains(id)) return;
        if (on) { p.showEntity(plugin, d); shown.add(id); } else { p.hideEntity(plugin, d); shown.remove(id); }
    }

    private static String recipe(NetworkSystem sys) {
        StringBuilder sb = new StringBuilder();
        for (var in : sys.inputs().entrySet()) sb.append(sb.isEmpty() ? "" : " + ").append(in.getKey().color).append(NumberFormatter.format(in.getValue())).append(in.getKey().symbol);
        sb.append(" <#5A6072>→ ");
        for (var out : sys.outputs().entrySet()) sb.append(out.getKey().color).append(NumberFormatter.format(out.getValue())).append(out.getKey().symbol);
        return sb.toString();
    }

    // ================================================================== interaction

    /** Returns true if the entity belongs to the deck (click consumed). */
    boolean click(Player p, Entity target, boolean left) {
        String id = hitboxes.get(target.getUniqueId());
        if (id == null) return false;
        PlayerSession s = plugin.players().get(p);
        if (s == null) return true;
        var e = plugin.engine();
        var net = e.network;
        if (id.equals("console")) {
            if (!net.unlocked(s)) { p.sendActionBar(Text.mm("<#FF8A8A>🔒 " + String.join(", ", e.content().network.unlock().describe()))); return true; }
            double step = e.content().network.divertStep() * (p.isSneaking() ? 2 : 1);
            double v = net.setDivert(s, net.divert(s) + (left ? -step : step));
            p.sendActionBar(Text.mm("<#FFD98A>Diversion <white><bold>" + Math.round(v * 100) + "%</bold> <#5A6072>of cash production goes to the extractors"));
            plugin.actions().sound(p, "minecraft:block.lever.click");
        } else if (id.startsWith("ex:")) {
            p.sendActionBar(Text.mm("<#A3AEC7>Extractors turn your diverted production into raw materials. Use the console to set the diversion."));
        } else {
            NetworkSystem sys = e.content().systems.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
            if (sys == null || !net.systemUnlocked(s, sys)) {
                if (sys != null && (!sys.dimensional() || net.dimensionsUnlocked(s)))
                    p.sendActionBar(Text.mm("<#FF8A8A>🔒 " + String.join(", ", sys.unlock().describe())));
                return true;
            }
            if (left) { p.sendActionBar(Text.mm(sys.name() + " <#5A6072>· " + recipe(sys) + " <#5A6072>· speed <white>" + NumberFormatter.format(BigMath.of(net.speed(s, sys))) + "/s")); return true; }
            Network.Mode m = net.cycleMode(s, sys);
            p.sendActionBar(Text.mm(sys.name() + " <#5A6072>→ <white>" + m.name()));
            plugin.actions().sound(p, "minecraft:ui.button.click");
        }
        update(p);
        return true;
    }

    boolean owns(Entity e) { return hitboxes.containsKey(e.getUniqueId()) || shared.contains(e); }

    void animate() {
        for (Display d : spin) Holo.spin(d, 60);
        for (Display d : counter) Holo.spin(d, -45);
    }

    void remove() {
        shared.forEach(Entity::remove);
        shared.clear();
        for (var m : labels.values()) m.values().forEach(Entity::remove);
        labels.clear();
    }
}
