package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.gui.AutomationMenu;
import com.infinite.gui.LayersMenu;
import com.infinite.gui.ResearchMenu;
import com.infinite.gui.UpgradeTreeMenu;
import com.infinite.model.Currency;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.service.LeaderboardService;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The shared hub. Everyone stands in the same void-world build; what each player SEES is personal:
 * <ul>
 *   <li>Generator machines are client-side block changes sent only to their owner, growing with level.</li>
 *   <li>Every pad and station has a hologram per player, visible only to that player.</li>
 *   <li>One shared Interaction entity per pad/station routes clicks to the clicking player's profile.</li>
 * </ul>
 * Entities are non-persistent and recreated on enable, so nothing leaks into the world save.
 */
public final class HubService {
    public enum Station { COLLECTOR, UPGRADES, PRESTIGE, RESEARCH, AUTOMATION }

    private static final int FLOOR_Y = 63;
    private static final int MAX_HEIGHT = 4;
    private static final int[] PAD_X = {-12, -6, 0, 6, 12};

    private final Infinite plugin;
    private World world;
    private Location spawn;
    private final Map<UUID, Object> targets = new HashMap<>();          // interaction uuid -> GeneratorDef id (String) or Station
    private final List<Entity> shared = new ArrayList<>();
    private final Map<UUID, Map<String, TextDisplay>> holograms = new HashMap<>();
    private final Map<UUID, Map<String, Integer>> sentMachines = new HashMap<>();
    private final Map<UUID, Long> prestigeArmed = new HashMap<>();
    private TextDisplay leaderboard;
    private List<Material> machineBlocks = List.of();

    public HubService(Infinite plugin) { this.plugin = plugin; }

    public World world() { return world; }
    public Location spawn() { return spawn.clone(); }
    public boolean enabled() { return world != null; }

    // ================================================================== setup

    public void enable() {
        var cfg = plugin.getConfig();
        if (!cfg.getBoolean("world.enabled", true)) return;
        String name = cfg.getString("world.name", "infinite");
        world = Bukkit.getWorld(name);
        if (world == null) world = new WorldCreator(name).generator(new VoidGenerator()).generateStructures(false).createWorld();
        if (world == null) { plugin.getLogger().severe("Could not create hub world " + name); return; }
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.SPAWN_MONSTERS, false);
        world.setGameRule(GameRules.FALL_DAMAGE, false);
        world.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        world.setGameRule(GameRules.KEEP_INVENTORY, true);
        world.setTime(18000);
        world.setStorm(false);
        spawn = new Location(world, 0.5, FLOOR_Y + 1, 13.5, 180f, 0f);
        world.setSpawnLocation(spawn);
        machineBlocks = new ArrayList<>();
        for (String m : cfg.getStringList("world.machine-blocks")) {
            Material mat = Material.matchMaterial(m);
            if (mat != null && mat.isBlock()) machineBlocks.add(mat);
        }
        if (machineBlocks.isEmpty()) machineBlocks = List.of(Material.COPPER_BLOCK);
        // keep the hub loaded so its (non-persistent) entities are never unloaded
        for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 1; cz++) world.getChunkAt(cx, cz).addPluginChunkTicket(plugin);
        build();
        spawnShared();
    }

    public void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) removePlayer(p);
        shared.forEach(Entity::remove);
        if (world != null) world.removePluginChunkTickets(plugin);
        shared.clear();
        targets.clear();
        if (leaderboard != null) leaderboard.remove();
    }

    /** Generator pad position for generator index i (two rows of five; back row raised). */
    private int[] pad(int i) {
        int row = i / PAD_X.length, col = i % PAD_X.length;
        int z = row == 0 ? -5 : -12;
        int y = row == 0 ? FLOOR_Y : FLOOR_Y + 3;
        return new int[]{PAD_X[col], y, z};
    }

    private int[] station(Station s) {
        return new int[]{-12 + s.ordinal() * 6, FLOOR_Y, 5};
    }

    private void set(int x, int y, int z, Material m) {
        world.getBlockAt(x, y, z).setType(m, false);
    }

    /** Builds the shared hub with real blocks (idempotent). */
    private void build() {
        // main floor
        for (int x = -18; x <= 18; x++) for (int z = -18; z <= 18; z++) {
            boolean edge = Math.abs(x) == 18 || Math.abs(z) == 18;
            boolean line = (x % 6 == 0 && z > -2) || z == 9;
            set(x, FLOOR_Y, z, edge ? Material.CYAN_STAINED_GLASS : line ? Material.POLISHED_BLACKSTONE_BRICKS : Material.BLACK_CONCRETE);
            for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 12; y++) if (!(z <= -9 && y <= FLOOR_Y + 3)) set(x, y, z, Material.AIR);
        }
        // raised back dais (z -18..-9) with steps
        for (int x = -18; x <= 18; x++) for (int z = -18; z <= -9; z++) {
            for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 2; y++) set(x, y, z, Material.POLISHED_BLACKSTONE);
            set(x, FLOOR_Y + 3, z, Math.abs(x) == 18 || z == -18 ? Material.CYAN_STAINED_GLASS : Material.BLACK_CONCRETE);
        }
        for (int x = -2; x <= 2; x++) {
            set(x, FLOOR_Y + 1, -8, Material.POLISHED_BLACKSTONE_BRICK_STAIRS);
            set(x, FLOOR_Y + 2, -9, Material.POLISHED_BLACKSTONE_BRICK_STAIRS);
            set(x, FLOOR_Y + 3, -9, Material.AIR);
        }
        for (int x = -2; x <= 2; x++) {
            var b = world.getBlockAt(x, FLOOR_Y + 1, -8);
            if (b.getBlockData() instanceof org.bukkit.block.data.type.Stairs st) { st.setFacing(org.bukkit.block.BlockFace.NORTH); b.setBlockData(st, false); }
            var b2 = world.getBlockAt(x, FLOOR_Y + 2, -9);
            if (b2.getBlockData() instanceof org.bukkit.block.data.type.Stairs st) { st.setFacing(org.bukkit.block.BlockFace.NORTH); b2.setBlockData(st, false); }
        }
        // lights under the glass edge
        for (int x = -18; x <= 18; x += 6) { set(x, FLOOR_Y - 1, 18, Material.SEA_LANTERN); set(x, FLOOR_Y - 1, -18, Material.SEA_LANTERN); }
        // generator pads
        List<GeneratorDef> gens = plugin.engine().content().generators;
        for (int i = 0; i < Math.min(10, gens.size()); i++) {
            int[] p = pad(i);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                set(p[0] + dx, p[1], p[2] + dz, dx == 0 && dz == 0 ? Material.SEA_LANTERN : Material.CYAN_TERRACOTTA);
            for (int y = p[1] + 1; y <= p[1] + MAX_HEIGHT; y++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) set(p[0] + dx, y, p[2] + dz, Material.AIR);
        }
        // stations
        Material[][] looks = {
                {Material.LODESTONE, Material.HOPPER},           // collector
                {Material.SMITHING_TABLE, Material.ANVIL},        // upgrades
                {Material.CRYING_OBSIDIAN, Material.BEACON},      // prestige
                {Material.BOOKSHELF, Material.ENCHANTING_TABLE},  // research
                {Material.PISTON, Material.OBSERVER}};            // automation
        for (Station s : Station.values()) {
            int[] p = station(s);
            set(p[0], p[1], p[2], Material.SEA_LANTERN);
            set(p[0], p[1] + 1, p[2], looks[s.ordinal()][0]);
            set(p[0], p[1] + 2, p[2], looks[s.ordinal()][1]);
        }
    }

    private Location center(int x, double y, int z) { return new Location(world, x + 0.5, y, z + 0.5); }

    private void spawnShared() {
        List<GeneratorDef> gens = plugin.engine().content().generators;
        for (int i = 0; i < Math.min(10, gens.size()); i++) {
            int[] p = pad(i);
            Interaction in = world.spawn(center(p[0], p[1] + 1, p[2]), Interaction.class, e -> {
                e.setInteractionWidth(3.1f);
                e.setInteractionHeight(MAX_HEIGHT + 0.2f);
                e.setResponsive(true);
                e.setPersistent(false);
            });
            shared.add(in);
            targets.put(in.getUniqueId(), gens.get(i).id());
        }
        for (Station s : Station.values()) {
            int[] p = station(s);
            Interaction in = world.spawn(center(p[0], p[1] + 1, p[2]), Interaction.class, e -> {
                e.setInteractionWidth(1.6f);
                e.setInteractionHeight(2.2f);
                e.setResponsive(true);
                e.setPersistent(false);
            });
            shared.add(in);
            targets.put(in.getUniqueId(), s);
        }
        leaderboard = world.spawn(new Location(world, 16.5, FLOOR_Y + 3.5, 12.5), TextDisplay.class, t -> {
            style(t);
            t.setPersistent(false);
        });
        updateLeaderboard();
    }

    private static void style(TextDisplay t) {
        t.setBillboard(Display.Billboard.CENTER);
        t.setBackgroundColor(Color.fromARGB(150, 10, 12, 20));
        t.setShadowed(true);
        t.setLineWidth(220);
        t.setViewRange(0.6f);
        t.setBrightness(new Display.Brightness(15, 15));
    }

    // ================================================================== per-player

    public void addPlayer(Player p) {
        if (!enabled()) return;
        removePlayer(p);
        Map<String, TextDisplay> map = new HashMap<>();
        List<GeneratorDef> gens = plugin.engine().content().generators;
        for (int i = 0; i < Math.min(10, gens.size()); i++) {
            int[] pd = pad(i);
            map.put("gen:" + gens.get(i).id(), personal(p, center(pd[0], pd[1] + MAX_HEIGHT + 1.3, pd[2])));
        }
        for (Station s : Station.values()) {
            int[] st = station(s);
            map.put("st:" + s.name(), personal(p, center(st[0], st[1] + 3.4, st[2])));
        }
        map.put("board", personal(p, new Location(world, 0.5, FLOOR_Y + 10, -17.5)));
        holograms.put(p.getUniqueId(), map);
        sentMachines.put(p.getUniqueId(), new HashMap<>());
        update(p, true);
    }

    private TextDisplay personal(Player owner, Location loc) {
        TextDisplay t = world.spawn(loc, TextDisplay.class, e -> {
            style(e);
            e.setPersistent(false);
            e.setVisibleByDefault(false);
        });
        owner.showEntity(plugin, t);
        return t;
    }

    public void removePlayer(Player p) {
        Map<String, TextDisplay> map = holograms.remove(p.getUniqueId());
        if (map != null) map.values().forEach(Entity::remove);
        sentMachines.remove(p.getUniqueId());
        prestigeArmed.remove(p.getUniqueId());
    }

    /** Refreshes this player's holograms (only changed text is sent) and machines. */
    public void update(Player p, boolean forceMachines) {
        Map<String, TextDisplay> map = holograms.get(p.getUniqueId());
        PlayerSession s = plugin.players().get(p);
        if (map == null || s == null) return;
        GameEngine e = plugin.engine();
        List<GeneratorDef> gens = e.content().generators;
        Map<Position, BlockData> changes = new HashMap<>();
        Map<String, Integer> sent = sentMachines.get(p.getUniqueId());
        for (int i = 0; i < Math.min(10, gens.size()); i++) {
            GeneratorDef g = gens.get(i);
            setText(map.get("gen:" + g.id()), generatorText(s, g));
            long owned = s.data.owned(g.id());
            int height = owned <= 0 ? 0 : (int) Math.min(MAX_HEIGHT, 1 + g.level(owned));
            if (forceMachines || sent.getOrDefault(g.id(), -1) != height) {
                sent.put(g.id(), height);
                machine(changes, i, height, machineBlocks.get(Math.min(i, machineBlocks.size() - 1)));
            }
        }
        if (!changes.isEmpty()) p.sendMultiBlockChange(changes);
        for (Station st : Station.values()) setText(map.get("st:" + st.name()), stationText(p, s, st));
        setText(map.get("board"), boardText(p, s));
    }

    private void machine(Map<Position, BlockData> out, int index, int height, Material block) {
        int[] p = pad(index);
        BlockData air = Material.AIR.createBlockData();
        BlockData core = block.createBlockData();
        BlockData glass = Material.TINTED_GLASS.createBlockData();
        BlockData light = Material.END_ROD.createBlockData();
        for (int dy = 1; dy <= MAX_HEIGHT; dy++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            BlockData d = air;
            if (dy <= height) {
                if (dx == 0 && dz == 0) d = core;
                else if (Math.abs(dx) == 1 && Math.abs(dz) == 1) d = dy == height ? light : glass;
            }
            out.put(Position.block(p[0] + dx, p[1] + dy, p[2] + dz), d);
        }
    }

    private static void setText(TextDisplay t, String mm) {
        if (t == null || !t.isValid()) return;
        Component c = Text.mm(mm);
        if (!c.equals(t.text())) t.text(c);
    }

    // ================================================================== text

    private String modeLabel(PlayerSession s) { return s.buyMode.equals("max") ? "MAX" : "x" + s.buyMode; }

    private String generatorText(PlayerSession s, GeneratorDef g) {
        GameEngine e = plugin.engine();
        long owned = s.data.owned(g.id());
        if (!e.generatorUnlocked(s, g)) {
            return "<#5A6072>🔒 <bold>LOCKED</bold>\n<#8C93A8>" + String.join("\n", g.unlock().describe());
        }
        StringBuilder sb = new StringBuilder();
        sb.append(g.name()).append(" <#5A6072>×<white>").append(NumberFormatter.format(owned)).append('\n');
        sb.append("<#5CFF9D>$").append(NumberFormatter.format(s.generatorIncome(g.id()))).append("/s");
        if (g.milestoneEvery() > 0) {
            long lvl = g.level(owned);
            double frac = (owned % g.milestoneEvery()) / (double) g.milestoneEvery();
            sb.append(" <#5A6072>| <#8C93A8>Lv <white>").append(lvl).append('\n').append(bar(frac, 12))
                    .append(" <#8C93A8>").append((lvl + 1) * g.milestoneEvery() - owned).append(" to x").append(NumberFormatter.format(g.milestoneMultiplier()));
        }
        GameEngine.Purchase q = e.quote(s, g, s.buyMode);
        sb.append('\n');
        if (!e.bulkUnlocked(s, s.buyMode)) sb.append("<#FF5C5C>Buy ").append(modeLabel(s)).append(" locked");
        else if (q.status() == GameEngine.Status.MAXED) sb.append("<#5CFF9D>MAXED");
        else sb.append(q.status() == GameEngine.Status.OK ? "<#5CFF9D>▶ " : "<#FF5C5C>✖ ")
                    .append("Buy ").append(modeLabel(s)).append(q.quantity() > 1 || s.buyMode.equals("max") ? " (" + q.quantity() + ")" : "")
                    .append(": $").append(NumberFormatter.format(q.cost()));
        sb.append("\n<#5A6072>R-click buy · L-click x1 · Sneak+R mode");
        return sb.toString();
    }

    private static String bar(double f, int w) {
        f = Math.max(0, Math.min(1, f));
        int n = (int) Math.round(f * w);
        return "<#5CFF9D>" + "▌".repeat(n) + "<#3A3F4E>" + "▌".repeat(w - n);
    }

    private String stationText(Player p, PlayerSession s, Station st) {
        GameEngine e = plugin.engine();
        return switch (st) {
            case COLLECTOR -> {
                if (e.autoCollectActive(s)) yield "<#5CFF9D><bold>COLLECTOR</bold>\n<#8C93A8>Auto Collect active\n<#5CFF9D>+$" + NumberFormatter.format(s.income()) + "/s";
                double f = s.storageCap().signum() > 0 ? BigMath.div(s.data.uncollected(), s.storageCap()).doubleValue() : 0;
                String off = s.data.offlinePending().signum() > 0 ? "\n<#B98CFF>+ $" + NumberFormatter.format(s.data.offlinePending()) + " offline" : "";
                yield "<#5CFF9D><bold>COLLECTOR</bold>\n<white>$" + NumberFormatter.format(s.data.uncollected()) + " <#5A6072>/ $" + NumberFormatter.format(s.storageCap())
                        + "\n" + bar(f, 16) + (f >= 1 ? "\n<#FF5C5C><bold>FULL!</bold>" : "") + off + "\n<#5A6072>Click to collect";
            }
            case UPGRADES -> {
                long affordable = e.content().tree("upgrades").stream().filter(u -> e.upgradeStatus(s, u) == GameEngine.Status.OK).count();
                yield "<#4FD8FF><bold>UPGRADES</bold>\n" + (affordable > 0 ? "<#5CFF9D>" + affordable + " affordable!" : "<#8C93A8>Nothing affordable")
                        + "\n<#5A6072>Click to browse";
            }
            case PRESTIGE -> {
                LayerDef l = e.content().layers.getFirst();
                BigDecimal pending = e.pendingReward(s, l);
                boolean ready = e.layerUnlocked(s, l) && pending.signum() > 0 && pending.compareTo(l.minimumReward()) >= 0;
                boolean armed = prestigeArmed.getOrDefault(p.getUniqueId(), 0L) > e.now();
                String head = l.color() + "<bold>" + l.name().toUpperCase() + "</bold>\n<#8C93A8>Cores <#4FD8FF>⚡" + NumberFormatter.format(s.data.balance(Currency.ENERGY_CORES))
                        + "\n<#8C93A8>Pending <#4FD8FF>+" + NumberFormatter.format(pending);
                if (!e.layerUnlocked(s, l)) yield head + "\n<#FF5C5C>🔒 " + String.join(", ", l.unlock().describe()) + "\n<#5A6072>Sneak-click: all layers";
                if (armed) yield head + "\n<#FF5C5C><bold>CLICK AGAIN TO CONFIRM</bold>";
                yield head + "\n" + (ready ? "<#5CFF9D>▶ Click to prestige" : "<#8C93A8>Next at $" + NumberFormatter.format(e.nextRewardAt(s, l)))
                        + "\n<#5A6072>Sneak-click: all layers";
            }
            case RESEARCH -> e.meets(s, e.content().researchPoints.unlock())
                    ? "<#B98CFF><bold>RESEARCH LAB</bold>\n<#B98CFF>✎ " + NumberFormatter.format(s.data.balance(Currency.RESEARCH_POINTS))
                      + " <#5A6072>(+" + NumberFormatter.format(s.researchRate()) + "/s)\n<#5A6072>Click to research"
                    : "<#B98CFF><bold>RESEARCH LAB</bold>\n<#FF5C5C>🔒 " + String.join(", ", e.content().researchPoints.unlock().describe());
            case AUTOMATION -> {
                StringBuilder sb = new StringBuilder("<#4FD8FF><bold>AUTOMATION</bold>");
                for (var def : e.content().automation.values()) {
                    boolean un = e.automationUnlocked(s, def.id());
                    boolean on = un && plugin.automation().enabled(s, def.id());
                    sb.append('\n').append(!un ? "<#5A6072>🔒 " : on ? "<#5CFF9D>● " : "<#FF5C5C>○ ").append("<#8C93A8>").append(Text.strip(def.name()));
                }
                yield sb.append("\n<#5A6072>Click to configure").toString();
            }
        };
    }

    private String boardText(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        StringBuilder sb = new StringBuilder("<gradient:#4FD8FF:#B98CFF><bold>").append(p.getName().toUpperCase()).append("'S EMPIRE</bold></gradient>\n");
        sb.append("<#8C93A8>Cash <#5CFF9D>$").append(NumberFormatter.format(s.data.cash()))
                .append("   <#8C93A8>Income <#5CFF9D>$").append(NumberFormatter.format(s.income())).append("/s\n");
        sb.append("<#8C93A8>Multiplier <white>").append(NumberFormatter.multiplier(s.globalMultiplier()))
                .append("   <#8C93A8>Generators <white>").append(NumberFormatter.format(s.data.totalOwned()));
        for (Currency c : new Currency[]{Currency.ENERGY_CORES, Currency.QUANTUM_SHARDS, Currency.COSMIC_ESSENCE})
            if (s.data.balance(c).signum() > 0) sb.append("\n<#8C93A8>").append(c.display).append(' ').append(c.color).append(c.symbol).append(NumberFormatter.format(s.data.balance(c)));
        // next goal: first locked generator or next layer
        String goal = null;
        for (GeneratorDef g : e.content().generators) if (!e.generatorUnlocked(s, g)) { goal = "Unlock " + Text.strip(g.name()) + ": " + String.join(", ", g.unlock().describe()); break; }
        LayerDef l = e.content().layers.getFirst();
        if (goal == null && !e.layerUnlocked(s, l)) goal = "Unlock " + l.name() + ": " + String.join(", ", l.unlock().describe());
        if (goal != null) sb.append("\n<#FFD45C>Next goal: <white>").append(goal);
        sb.append("\n<#5A6072>Buy mode: <white>").append(modeLabel(s));
        return sb.toString();
    }

    public void updateLeaderboard() {
        if (leaderboard == null || !leaderboard.isValid()) return;
        StringBuilder sb = new StringBuilder("<#FFD45C><bold>TOP EARNERS</bold>");
        int rank = 1;
        for (LeaderboardService.Entry en : plugin.leaderboards().top(LeaderboardService.Category.LIFETIME)) {
            if (rank > 10) break;
            String c = rank == 1 ? "<#FFD45C>" : rank == 2 ? "<#C7C7C7>" : rank == 3 ? "<#FF9D5C>" : "<#8C93A8>";
            sb.append('\n').append(c).append('#').append(rank++).append(" <white>").append(Text.escape(en.name())).append(" <#5A6072>").append(en.display());
        }
        if (rank == 1) sb.append("\n<#8C93A8>No entries yet");
        setText(leaderboard, sb.toString());
    }

    // ================================================================== clicks

    /** Returns true if the entity belongs to the hub and the click was handled. */
    public boolean click(Player p, Entity target, boolean left) {
        Object t = targets.get(target.getUniqueId());
        if (t == null) return false;
        PlayerSession s = plugin.players().get(p);
        if (s == null) return true;
        if (t instanceof String genId) {
            if (!left && p.isSneaking()) {
                String[] modes = {"1", "10", "100", "max"};
                int idx = java.util.Arrays.asList(modes).indexOf(s.buyMode);
                for (int k = 1; k <= modes.length; k++) {
                    String m = modes[(idx + k) % modes.length];
                    if (plugin.engine().bulkUnlocked(s, m)) { s.buyMode = m; break; }
                }
                p.sendActionBar(Text.mm("<#8C93A8>Buy mode: <white><bold>" + modeLabel(s)));
                plugin.actions().sound(p, "minecraft:ui.button.click");
            } else {
                plugin.actions().buyGenerator(p, genId, left ? "1" : s.buyMode);
            }
        } else if (t instanceof Station st) {
            switch (st) {
                case COLLECTOR -> plugin.actions().collect(p);
                case UPGRADES -> new UpgradeTreeMenu(plugin, p, "upgrades", null, "production").open();
                case RESEARCH -> {
                    if (plugin.engine().meets(s, plugin.engine().content().researchPoints.unlock())) new ResearchMenu(plugin, p).open();
                    else plugin.actions().error(p, "locked");
                }
                case AUTOMATION -> new AutomationMenu(plugin, p).open();
                case PRESTIGE -> prestigeClick(p, s);
            }
        }
        update(p, false);
        return true;
    }

    private void prestigeClick(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        if (p.isSneaking()) { new LayersMenu(plugin, p).open(); return; }
        LayerDef l = e.content().layers.getFirst();
        BigDecimal pending = e.pendingReward(s, l);
        if (!e.layerUnlocked(s, l) || pending.signum() <= 0 || pending.compareTo(l.minimumReward()) < 0) {
            plugin.actions().error(p, "reset-not-ready", "layer", l.name());
            return;
        }
        long armedUntil = prestigeArmed.getOrDefault(p.getUniqueId(), 0L);
        if (armedUntil > e.now()) {
            prestigeArmed.remove(p.getUniqueId());
            plugin.actions().reset(p, l.id(), false);
        } else {
            prestigeArmed.put(p.getUniqueId(), e.now() + 5000);
            p.sendActionBar(Text.mm("<#FF5C5C>Click again within 5s to " + l.name() + " for <#4FD8FF>+" + NumberFormatter.format(pending) + " cores"));
            plugin.actions().sound(p, "minecraft:block.beacon.activate");
        }
    }

    public boolean isHubEntity(Entity e) {
        return targets.containsKey(e.getUniqueId()) || shared.contains(e);
    }
}
