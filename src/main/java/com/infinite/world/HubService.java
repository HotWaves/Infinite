package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.UpgradeDef;
import com.infinite.service.LeaderboardService;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Vector;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The shared hub. Everyone stands in one void-world build; what each player SEES is personal.
 * <ul>
 *   <li>Machines, stations and decor are block-display models. Machine parts are shared entities shown
 *       per player according to that player's level, so the entity count does not grow with players.</li>
 *   <li>Every hologram with personal numbers is a per-player TextDisplay visible only to its owner.</li>
 *   <li>Everything is used by clicking it: generator machines, stations and wall terminals.</li>
 * </ul>
 * Only the walkable floor is made of real blocks. All entities are non-persistent and rebuilt on enable.
 */
public final class HubService {
    public enum Station { COLLECTOR, ALTAR, REACTOR }

    static final int FLOOR_Y = 63;
    private static final int[] PAD_X = {-12, -6, 0, 6, 12};
    private static final Material[] ACCENTS = {
            Material.LIGHT_BLUE_STAINED_GLASS, Material.WHITE_STAINED_GLASS, Material.LIME_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS,
            Material.PURPLE_STAINED_GLASS, Material.CYAN_STAINED_GLASS, Material.YELLOW_STAINED_GLASS, Material.BLUE_STAINED_GLASS,
            Material.LIGHT_BLUE_STAINED_GLASS, Material.PINK_STAINED_GLASS};

    private final Infinite plugin;
    private final TerminalContent content;
    private World world;
    private Location spawn;
    private final List<Entity> shared = new ArrayList<>();
    private final List<Display> spinners = new ArrayList<>();
    private final List<Display> counterSpinners = new ArrayList<>();
    private final List<MachineModel> machines = new ArrayList<>();
    private final Map<UUID, String> genHitboxes = new HashMap<>();
    private final Map<UUID, Station> stationHitboxes = new HashMap<>();
    private final List<Terminal> terminals = new ArrayList<>();
    private final Map<UUID, Map<String, TextDisplay>> holograms = new HashMap<>();
    private final Map<UUID, List<Set<MachineModel.Part>>> seen = new HashMap<>();
    private final Map<UUID, net.kyori.adventure.bossbar.BossBar> goalBars = new HashMap<>();
    private Tutorial tutorial;
    private final Map<UUID, net.kyori.adventure.bossbar.BossBar> stepBars = new HashMap<>();
    /** What the goal system currently recommends to each player (refreshed every update). */
    record Tip(String text, String target, String label, String upgrade) {}
    private final Map<UUID, Tip> tips = new HashMap<>();
    /** While building a lockable station, its parts are hidden by default and recorded here. */
    private Station decoStation;
    private final Map<Station, List<Display>> stationParts = new java.util.EnumMap<>(Station.class);
    private final Map<UUID, Set<Station>> stationsSeen = new HashMap<>();
    private final Set<String> building = new java.util.HashSet<>();
    private final BuildBar buildBar;
    /** Separate platform for the Production Network and Dimensional Production. */
    private ProductionDeck deck;
    /** Per player: specialization trim currently shown on each pad. */
    private final Map<UUID, String[]> focusState = new HashMap<>();
    private int leaderboardCategory;
    private int lbCountdown;
    private int lbPeriod = 60;
    private LeaderboardService.Category lbCurrent;
    private List<Material> machineBlocks = List.of();

    public HubService(Infinite plugin) {
        this.buildBar = new BuildBar(plugin);
        this.plugin = plugin;
        this.content = new TerminalContent(plugin);
    }

    public World world() { return world; }
    public Location spawn() { return spawn.clone(); }
    public boolean enabled() { return world != null; }

    // ================================================================== lifecycle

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
        spawn = new Location(world, 0.5, FLOOR_Y + 1, 14.5, 180f, 0f);
        world.setSpawnLocation(spawn);
        machineBlocks = new ArrayList<>();
        for (String m : cfg.getStringList("world.machine-blocks")) {
            Material mat = Material.matchMaterial(m);
            if (mat != null && mat.isBlock()) machineBlocks.add(mat);
        }
        if (machineBlocks.isEmpty()) machineBlocks = List.of(Material.COPPER_BLOCK);
        for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 3; cz++) world.getChunkAt(cx, cz).addPluginChunkTicket(plugin);   // hub + Production Deck
        // clear stray displays from a previous crash (non-persistent entities normally never survive)
        for (Entity e : world.getEntities()) if (!(e instanceof Player)) e.remove();
        buildFloor();
        deck = new ProductionDeck(plugin, world, FLOOR_Y);
        deck.build();
        buildMachines();
        buildStations();
        buildTerminals();
        buildDecor();
        buildLeaderboard();
        tutorial = new Tutorial(plugin, this::tutorialTarget);
        updateLeaderboard();
        lbCountdown = 5; // first real data arrives shortly after startup
        animate(lbFill, barTf(1f), 5 * 20);
    }

    public void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) removePlayer(p);
        if (deck != null) deck.remove();
        terminals.forEach(Terminal::remove);
        terminals.clear();
        machines.forEach(MachineModel::remove);
        machines.clear();
        shared.forEach(Entity::remove);
        shared.clear();
        spinners.clear();
        counterSpinners.clear();
        lbRows.clear();
        genHitboxes.clear();
        stationHitboxes.clear();
        if (world != null) world.removePluginChunkTickets(plugin);
    }

    // ================================================================== layout

    /** Generator pad i: front row of five on the floor, back row of five on the raised dais. */
    private Location pad(int i) {
        int row = i / PAD_X.length, col = i % PAD_X.length;
        int z = row == 0 ? -4 : -12;
        int y = row == 0 ? FLOOR_Y + 1 : FLOOR_Y + 4;
        return new Location(world, PAD_X[col] + 0.5, y, z + 0.5);
    }

    private boolean stationUnlocked(PlayerSession s, Station st) {
        GameEngine e = plugin.engine();
        return switch (st) {
            case COLLECTOR -> true;
            case ALTAR -> e.layerUnlocked(s, e.content().layers.getFirst());
            case REACTOR -> s.stats().has("unlock.overclock");
        };
    }

    private boolean tutorialAt(PlayerSession s, int minStep) {
        if (tutorial == null || !tutorial.active(s)) return true;
        return tutorial.stepIndex(s) >= minStep;
    }

    private Location tutorialTarget(String t) {
        String[] a = t.split(":", 2);
        return switch (a[0]) {
            case "pad" -> pad(Integer.parseInt(a[1]));
            case "station" -> station(Station.valueOf(a[1]));
            default -> {
                int i = Integer.parseInt(a[1]);
                yield i < terminals.size() ? terminals.get(i).anchor() : spawn;
            }
        };
    }

    public Tutorial tutorial() { return tutorial; }

    /** Teleports the player a few blocks in front of a hub feature, facing it. Returns false for unknown names. */
    public boolean goTo(Player p, String what) {
        Location target = switch (what) {
            case "menu" -> null;
            case "generators" -> pad(0);
            case "upgrades" -> tutorialTarget("terminal:0");
            case "research" -> tutorialTarget("terminal:1");
            case "prestige" -> tutorialTarget("terminal:2");
            case "stats", "automation", "achievements" -> tutorialTarget("terminal:3");
            case "leaderboard" -> new Location(world, -15.5, FLOOR_Y + 1, 13.5);
            default -> { yield null; }
        };
        if (what.equals("menu")) { p.teleport(spawn); return true; }
        if (target == null) return false;
        Location from = target.clone();
        Vector toward = spawn.toVector().subtract(target.toVector()).setY(0);
        if (what.equals("upgrades") || what.equals("research") || what.equals("prestige") || what.startsWith("stat") || what.equals("automation") || what.equals("achievements")) toward = new Vector(0, 0, 0);
        if (what.equals("leaderboard")) toward = new Vector(1, 0, 0);
        if (toward.lengthSquared() > 0) from.add(toward.normalize().multiply(5));
        from.setY(Math.max(from.getY(), FLOOR_Y + 1));
        Vector look = target.toVector().add(new Vector(0, 1.5, 0)).subtract(from.toVector().add(new Vector(0, 1.6, 0)));
        from.setDirection(look);
        p.teleport(from);
        return true;
    }

    /** Every 5 ticks: tutorial guidance for everyone in the hub. */
    public void tickTutorial() {
        if (!enabled() || tutorial == null) return;
        for (Player p : world.getPlayers()) {
            if (!holograms.containsKey(p.getUniqueId())) continue;
            PlayerSession s = plugin.players().get(p);
            if (s == null) continue;
            if (tutorial.active(s)) { tutorial.tick(p); continue; }
            Tip t = tips.get(p.getUniqueId());
            if (t == null) tutorial.unguide(p);
            else tutorial.guide(p, tutorialTarget(t.target()), t.target(), t.label());
        }
    }

    private Location station(Station s) {
        return switch (s) {
            case COLLECTOR -> new Location(world, -5.5, FLOOR_Y + 1, 6.5);
            case ALTAR -> new Location(world, 0.5, FLOOR_Y + 1, 4.5);
            case REACTOR -> new Location(world, 6.5, FLOOR_Y + 1, 6.5);
        };
    }

    private void set(int x, int y, int z, Material m) { world.getBlockAt(x, y, z).setType(m, false); }

    /** The only real blocks: a walkable, patterned floor with a raised back dais. Idempotent. */
    private void buildFloor() {
        for (int x = -19; x <= 19; x++) for (int z = -19; z <= 19; z++) {
            for (int y = FLOOR_Y - 1; y <= FLOOR_Y + 14; y++) set(x, y, z, Material.AIR);
            int ax = Math.abs(x), az = Math.abs(z);
            Material m;
            if (ax == 19 || az == 19) m = Material.CYAN_STAINED_GLASS;
            else if (ax == 18 || az == 18) m = Material.POLISHED_BLACKSTONE_BRICKS;
            else if ((x + z) % 2 == 0) m = Material.BLACK_CONCRETE;
            else m = Material.GRAY_CONCRETE;
            if (az < 18 && ax < 18 && (x == 0 || z == 9) && z > -8) m = Material.LIGHT_BLUE_STAINED_GLASS; // glowing walkways
            set(x, FLOOR_Y, z, m);
            if (m == Material.LIGHT_BLUE_STAINED_GLASS || m == Material.CYAN_STAINED_GLASS) set(x, FLOOR_Y - 1, z, Material.SEA_LANTERN);
            else set(x, FLOOR_Y - 1, z, Material.POLISHED_BLACKSTONE);
        }
        // dais (back third), 3 high, with a wide staircase in the middle
        for (int x = -18; x <= 18; x++) for (int z = -18; z <= -8; z++) {
            for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 2; y++) set(x, y, z, Material.POLISHED_BLACKSTONE);
            set(x, FLOOR_Y + 3, z, z == -8 ? Material.CYAN_STAINED_GLASS : ((x + z) % 2 == 0 ? Material.BLACK_CONCRETE : Material.GRAY_CONCRETE));
        }
        for (int x = -2; x <= 2; x++) {
            stairs(x, FLOOR_Y + 1, -7);
            stairs(x, FLOOR_Y + 2, -8);
            stairs(x, FLOOR_Y + 3, -9);
            set(x, FLOOR_Y + 3, -8, Material.AIR);
            set(x, FLOOR_Y + 4, -9, Material.AIR);
        }
        // pads: glowing ring set into the floor
        for (int i = 0; i < 10; i++) {
            Location p = pad(i);
            int px = p.getBlockX(), py = p.getBlockY() - 1, pz = p.getBlockZ();
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                boolean ring = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                set(px + dx, py, pz + dz, ring ? Material.CYAN_STAINED_GLASS : Material.POLISHED_BLACKSTONE_BRICKS);
                set(px + dx, py - 1, pz + dz, ring ? Material.SEA_LANTERN : Material.POLISHED_BLACKSTONE);
            }
        }
    }

    private void stairs(int x, int y, int z) {
        var b = world.getBlockAt(x, y, z);
        b.setType(Material.POLISHED_BLACKSTONE_BRICK_STAIRS, false);
        if (b.getBlockData() instanceof org.bukkit.block.data.type.Stairs st) {
            st.setFacing(org.bukkit.block.BlockFace.NORTH);
            b.setBlockData(st, false);
        }
    }

    private void buildMachines() {
        List<GeneratorDef> gens = plugin.engine().content().generators;
        for (int i = 0; i < Math.min(10, gens.size()); i++) {
            Location c = pad(i);
            MachineModel model = new MachineModel(world, c, machineBlocks.get(Math.min(i, machineBlocks.size() - 1)), ACCENTS[i % ACCENTS.length], i);
            model.addFocusTrim("industrial", Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
            model.addFocusTrim("efficiency", Material.LIME_STAINED_GLASS, Material.EMERALD_BLOCK);
            model.addFocusTrim("automation", Material.LIGHT_BLUE_STAINED_GLASS, Material.PRISMARINE);
            machines.add(model);
            var hit = Holo.hitbox(world, c, 3.2f, 3.9f);
            shared.add(hit);
            genHitboxes.put(hit.getUniqueId(), gens.get(i).id());
        }
    }

    private BlockDisplay deco(Location c, Material m, float sx, float sy, float sz, float ox, float y, float oz, float tilt, boolean glow, int spin) {
        List<BlockDisplay> ds = Holo.blocks(world, c, m, sx, sy, sz, ox, y, oz, tilt, decoStation == null, glow);
        for (BlockDisplay d : ds) {
            shared.add(d);
            if (decoStation != null) stationParts.computeIfAbsent(decoStation, k -> new ArrayList<>()).add(d);
            if (spin > 0) spinners.add(d); else if (spin < 0) counterSpinners.add(d);
        }
        return ds.getFirst();
    }

    private void buildStations() {
        // Collector: a vault with a spinning gold core inside a glass cylinder
        Location c = station(Station.COLLECTOR);
        deco(c, Material.POLISHED_BLACKSTONE, 1.8f, 0.3f, 1.8f, 0, 0, 0, 0, false, 0);
        deco(c, Material.LIME_STAINED_GLASS, 1.95f, 0.05f, 1.95f, 0, 0.3f, 0, 0, true, 0);
        deco(c, Material.LIME_STAINED_GLASS, 1.2f, 1.6f, 1.2f, 0, 0.35f, 0, 0, true, -1);
        deco(c, Material.GOLD_BLOCK, 0.55f, 0.55f, 0.55f, 0, 0.85f, 0, 45, true, 1);
        deco(c, Material.POLISHED_BLACKSTONE, 1.6f, 0.2f, 1.6f, 0, 1.95f, 0, 0, false, 0);
        deco(c, Material.HOPPER, 0.6f, 0.6f, 0.6f, 0, 2.15f, 0, 0, false, 0);
        // Prestige altar: obsidian steps, beacon heart, orbiting shards
        c = station(Station.ALTAR);
        decoStation = Station.ALTAR;
        deco(c, Material.CRYING_OBSIDIAN, 2.4f, 0.25f, 2.4f, 0, 0, 0, 0, true, 0);
        deco(c, Material.OBSIDIAN, 1.6f, 0.5f, 1.6f, 0, 0.25f, 0, 0, false, 0);
        deco(c, Material.BEACON, 0.8f, 0.8f, 0.8f, 0, 0.75f, 0, 0, true, 0);
        deco(c, Material.LIGHT_BLUE_STAINED_GLASS, 0.5f, 0.5f, 0.5f, 0, 1.9f, 0, 45, true, 1);
        for (int k = 0; k < 4; k++) {
            double a = Math.toRadians(k * 90);
            deco(c, Material.AMETHYST_BLOCK, 0.22f, 0.22f, 0.22f, (float) (Math.cos(a) * 1.1), 1.6f, (float) (Math.sin(a) * 1.1), 45, true, -1);
        }
        // Reactor (Overclock): coil tower with a red core
        c = station(Station.REACTOR);
        decoStation = Station.REACTOR;
        deco(c, Material.POLISHED_BLACKSTONE, 1.8f, 0.3f, 1.8f, 0, 0, 0, 0, false, 0);
        deco(c, Material.RED_STAINED_GLASS, 1.95f, 0.05f, 1.95f, 0, 0.3f, 0, 0, true, 0);
        for (int k = 0; k < 4; k++) deco(c, Material.COPPER_BLOCK, 1.3f - k * 0.2f, 0.12f, 1.3f - k * 0.2f, 0, 0.5f + k * 0.45f, 0, 0, false, k % 2 == 0 ? 1 : -1);
        deco(c, Material.REDSTONE_BLOCK, 0.4f, 1.8f, 0.4f, 0, 0.35f, 0, 0, true, 0);
        deco(c, Material.RED_STAINED_GLASS, 0.6f, 0.6f, 0.6f, 0, 2.25f, 0, 45, true, 1);
        decoStation = null;
        for (Station s : Station.values()) {
            var hit = Holo.hitbox(world, station(s), 2.2f, 2.8f);
            shared.add(hit);
            stationHitboxes.put(hit.getUniqueId(), s);
        }
    }

    private void buildTerminals() {
        // west wall faces east, east wall faces west
        terminals.add(new Terminal(plugin, world, new Location(world, -17.9, FLOOR_Y + 1, 0.5), new Vector(1, 0, 0),
                "<#4FD8FF><bold>UPGRADE FORGE", "Boosts bought with cash", List.of("Spend cash on boosts that last", "until your next prestige.", "", "<#7FE8B6>◆<#A3AEC7> affordable   <#6B7488>◇<#A3AEC7> too expensive", "<#7FE8B6>✔<#A3AEC7> maxed   <#7FD4FF>●<#A3AEC7> level dots"), content.upgradeTabs()).visibleWhen(s -> tutorialAt(s, 4)));
        terminals.add(new Terminal(plugin, world, new Location(world, -17.9, FLOOR_Y + 1, 9.5), new Vector(1, 0, 0),
                "<#B98CFF><bold>RESEARCH LAB", "Science that survives every prestige", List.of("Research Points (✎) trickle in", "over time once the lab unlocks.", "", "Each branch is a tech tree:", "finish nodes to reveal the next."), content.researchTabs()).visibleWhen(s -> plugin.engine().meets(s, plugin.engine().content().researchPoints.unlock())
                        || s.data.balance(Currency.RESEARCH_POINTS).signum() > 0));
        terminals.add(new Terminal(plugin, world, new Location(world, 18.9, FLOOR_Y + 1, 0.5), new Vector(-1, 0, 0),
                "<#FF6BE6><bold>ASCENSION CORE", "Reset to grow stronger", List.of("Reset layers trade progress for", "permanent currencies.", "", "Right-click twice to confirm.", "Spend the rewards in the shops", "on the other tabs."), content.ascensionTabs()).visibleWhen(s -> plugin.engine().layerUnlocked(s, plugin.engine().content().layers.getFirst())
                        || (tutorial != null && tutorial.active(s) && tutorial.stepIndex(s) == tutorial.stepCount() - 1)));
        terminals.add(new Terminal(plugin, world, new Location(world, 18.9, FLOOR_Y + 1, 9.5), new Vector(-1, 0, 0),
                "<#5CFFEA><bold>CONTROL ROOM", "Automation, records and settings", List.of("Turn automation on and off,", "track achievements and stats,", "and change your settings.", "", "Sneak + right-click an automation", "to change how it behaves."), content.controlTabs()).visibleWhen(s -> tutorial == null || !tutorial.active(s)));
        // front wall (faces north into the hub), revealed as their systems unlock
        terminals.add(new Terminal(plugin, world, new Location(world, -7.5, FLOOR_Y + 1, 18.9), new Vector(0, 0, -1),
                "<#FFD98A><bold>SPECIALIZATIONS", "Shape how your generators work", List.of("Pick ONE focus path: its", "upgrades are 50% stronger,", "the other paths cost double.", "", "Changing focus refunds 75%", "of the cores you spent."),
                content.specializationTabs()).visibleWhen(plugin.engine()::specUnlocked));
        terminals.add(new Terminal(plugin, world, deck.boardAnchor(), new Vector(1, 0, 0),
                "<#FFB86B><bold>PRODUCTION", "Resources, refining and dimensions", List.of("Divert part of your cash into", "raw materials, refine them", "and build Energy Cells.", "", "After a Singularity, dimensional", "systems appear here too."),
                content.productionTabs()).visibleWhen(s -> plugin.engine().network.unlocked(s) || plugin.engine().network.dimensionsUnlocked(s)
                        || s.data.counterLong("prestige_count") >= 1));
    }

    private void buildDecor() {
        // giant halo floating above the hub
        Location centre = new Location(world, 0.5, FLOOR_Y + 13, 0.5);
        for (int k = 0; k < 12; k++) {
            double a = Math.toRadians(k * 30);
            float ox = (float) (Math.cos(a) * 7), oz = (float) (Math.sin(a) * 7);
            deco(centre, k % 2 == 0 ? Material.CYAN_STAINED_GLASS : Material.PURPLE_STAINED_GLASS, 0.5f, 0.5f, 0.5f, ox, 0, oz, 45, true, 1);
        }
        deco(centre, Material.SEA_LANTERN, 1.2f, 1.2f, 1.2f, 0, -0.6f, 0, 45, true, -1);
        // corner obelisks with floating crystals
        int[][] corners = {{-17, -17}, {17, -17}, {-17, 17}, {17, 17}};
        for (int[] k : corners) {
            Location l = new Location(world, k[0] + 0.5, k[1] < 0 ? FLOOR_Y + 4 : FLOOR_Y + 1, k[1] + 0.5);
            deco(l, Material.POLISHED_BLACKSTONE_BRICKS, 0.9f, 4.0f, 0.9f, 0, 0, 0, 0, false, 0);
            deco(l, Material.CYAN_STAINED_GLASS, 1.0f, 0.08f, 1.0f, 0, 1.3f, 0, 0, true, 0);
            deco(l, Material.CYAN_STAINED_GLASS, 1.0f, 0.08f, 1.0f, 0, 2.6f, 0, 0, true, 0);
            deco(l, Material.DIAMOND_BLOCK, 0.6f, 0.6f, 0.6f, 0, 4.6f, 0, 45, true, 1);
        }
        // empire board frame on the back wall
        Location board = new Location(world, 0.5, FLOOR_Y + 4, -18.3, 0, 0);
        deco(board, Material.BLACK_STAINED_GLASS, 9.0f, 4.2f, 0.05f, 0, 3.0f, 0, 0, false, 0);
        deco(board, Material.CYAN_STAINED_GLASS, 9.2f, 0.08f, 0.1f, 0, 7.2f, 0, 0, true, 0);
        deco(board, Material.CYAN_STAINED_GLASS, 9.2f, 0.08f, 0.1f, 0, 2.95f, 0, 0, true, 0);
        // spawn arch
        Location arch = new Location(world, 0.5, FLOOR_Y + 1, 16.5);
        deco(arch, Material.POLISHED_BLACKSTONE_BRICKS, 0.6f, 4.5f, 0.6f, -3f, 0, 0, 0, false, 0);
        deco(arch, Material.POLISHED_BLACKSTONE_BRICKS, 0.6f, 4.5f, 0.6f, 3f, 0, 0, 0, false, 0);
        deco(arch, Material.CYAN_STAINED_GLASS, 6.6f, 0.3f, 0.5f, 0, 4.5f, 0, 0, true, 0);
        TextDisplay welcome = Holo.text(world, new Location(world, 0.5, FLOOR_Y + 5.4, 16.5, 180, 0), true, true, 1.6f);
        welcome.text(Text.mm("<gradient:#4FD8FF:#B98CFF><bold>INFINITE</bold></gradient>"));
        shared.add(welcome);
    }

    // ================================================================== per-player

    public void addPlayer(Player p) {
        if (!enabled()) return;
        removePlayer(p);
        Map<String, TextDisplay> map = new HashMap<>();
        List<GeneratorDef> gens = plugin.engine().content().generators;
        for (int i = 0; i < Math.min(10, gens.size()); i++)
            map.put("gen:" + gens.get(i).id(), personal(p, pad(i).add(0, 4.1, 0), 0.55f));
        for (Station s : Station.values()) map.put("st:" + s.name(), personal(p, station(s).add(0, 3.0, 0), 0.85f));
        TextDisplay board = Holo.text(world, new Location(world, 0.5, FLOOR_Y + 7.6, -18.2, 0, 0), true, false, 1.25f);
        p.showEntity(plugin, board);
        map.put("board", board);
        TextDisplay sign = Holo.text(world, new Location(world, 0.5, FLOOR_Y + 4.85, 16.5, 180, 0), true, false, 0.7f);
        sign.text(Text.mm("<#A3AEC7>" + Text.escape(p.getName()) + "'s Factory"));
        p.showEntity(plugin, sign);
        map.put("sign", sign);
        holograms.put(p.getUniqueId(), map);
        List<Set<MachineModel.Part>> state = new ArrayList<>();
        for (int i = 0; i < machines.size(); i++) state.add(null);
        seen.put(p.getUniqueId(), state);
        for (Terminal t : terminals) t.addPlayer(p);
        deck.addPlayer(p);
        if (tutorial != null) tutorial.join(p);
        update(p);
    }

    private TextDisplay personal(Player owner, Location loc, float scale) {
        TextDisplay t = Holo.text(world, loc, false, false, scale);
        t.setLineWidth(170);
        t.setBackgroundColor(org.bukkit.Color.fromARGB(150, 8, 10, 18));
        owner.showEntity(plugin, t);
        return t;
    }

    /** Player left for good: drop all per-player state. */
    public void forget(Player p) {
        removePlayer(p);
        for (Terminal t : terminals) t.forget(p.getUniqueId());
        content.forget(p.getUniqueId());
        stationsSeen.remove(p.getUniqueId());
        building.removeIf(k -> k.startsWith(p.getUniqueId().toString()));
        buildBar.clear(p);
    }

    public void removePlayer(Player p) {
        stationsSeen.remove(p.getUniqueId());
        if (tutorial != null) tutorial.clear(p);
        hideGoalBars(p);
        Map<String, TextDisplay> map = holograms.remove(p.getUniqueId());
        if (map != null) map.values().forEach(Entity::remove);
        List<Set<MachineModel.Part>> state = seen.remove(p.getUniqueId());
        if (state != null && p.isOnline()) for (int i = 0; i < machines.size(); i++) machines.get(i).apply(plugin, p, state.get(i), EnumSet.noneOf(MachineModel.Part.class));
        String[] focus = focusState.remove(p.getUniqueId());
        if (focus != null && p.isOnline()) for (int i = 0; i < machines.size() && i < focus.length; i++) machines.get(i).applyFocus(plugin, p, focus[i], null);
        for (Terminal t : terminals) t.removePlayer(p);
        if (deck != null) deck.removePlayer(p);
    }

    /** Refreshes this player's machines, holograms and terminals (only changes are sent). */
    public void update(Player p) {
        Map<String, TextDisplay> map = holograms.get(p.getUniqueId());
        PlayerSession s = plugin.players().get(p);
        if (map == null || s == null) return;
        GameEngine e = plugin.engine();
        List<GeneratorDef> gens = e.content().generators;
        List<Set<MachineModel.Part>> state = seen.get(p.getUniqueId());
        boolean shownLocked = false;
        for (int i = 0; i < machines.size() && i < gens.size(); i++) {
            GeneratorDef g = gens.get(i);
            long owned = s.data.owned(g.id());
            boolean unlocked = e.generatorUnlocked(s, g);
            // only the NEXT locked machine is shown (as a sealed crate); later ones stay hidden
            boolean hiddenMachine = !unlocked && owned <= 0 && shownLocked;
            if (!unlocked && owned <= 0) shownLocked = true;
            int height = owned <= 0 ? 0 : (int) Math.min(4, 1 + g.level(owned));
            Set<MachineModel.Part> now = hiddenMachine ? EnumSet.noneOf(MachineModel.Part.class) : MachineModel.visible(unlocked, owned, height);
            Set<MachineModel.Part> prev = state.get(i);
            if (prev != null && prev.contains(MachineModel.Part.BLUEPRINT) && now.contains(MachineModel.Part.BASE)) {
                state.set(i, now);
                buildAnimation(p, i, now);
            } else if (prev != null && !now.equals(prev) && prev.contains(MachineModel.Part.BASE) && now.contains(MachineModel.Part.BASE)
                    && !building.contains(p.getUniqueId() + ":" + i) && now.stream().mapToInt(Enum::ordinal).max().orElse(0) > prev.stream().mapToInt(Enum::ordinal).max().orElse(0)) {
                state.set(i, now);
                tierAnimation(p, i, prev, now);
            } else if (!now.equals(prev) && !building.contains(p.getUniqueId() + ":" + i)) {
                if (prev != null && !prev.contains(MachineModel.Part.LOCKED) && !now.contains(MachineModel.Part.LOCKED))
                    p.spawnParticle(Particle.END_ROD, pad(i).add(0, 1.5, 0), 25, 0.8, 1, 0.8, 0.03);
                machines.get(i).apply(plugin, p, state.get(i), now);
                state.set(i, now);
            }
            // specialization trim on every built machine (per player)
            String focus = owned > 0 && !hiddenMachine && !building.contains(p.getUniqueId() + ":" + i) ? e.specFocus(s) : null;
            String[] focusSeen = focusState.computeIfAbsent(p.getUniqueId(), k -> new String[machines.size()]);
            if (!java.util.Objects.equals(focusSeen[i], focus)) {
                machines.get(i).applyFocus(plugin, p, focusSeen[i], focus);
                if (focus != null && focusSeen[i] != null) p.spawnParticle(Particle.WAX_ON, pad(i).add(0, 0.4, 0), 20, 1.2, 0.1, 1.2, 0);
                focusSeen[i] = focus;
            }
            TextDisplay label = map.get("gen:" + g.id());
            Holo.set(label, hiddenMachine ? "" : generatorText(s, g, unlocked));
            if (label != null) label.setBackgroundColor(hiddenMachine ? org.bukkit.Color.fromARGB(0, 0, 0, 0) : org.bukkit.Color.fromARGB(150, 8, 10, 18));
        }
        Set<Station> seenSt = stationsSeen.computeIfAbsent(p.getUniqueId(), k -> EnumSet.noneOf(Station.class));
        for (Station st : Station.values()) {
            boolean open = stationUnlocked(s, st);
            List<Display> parts = stationParts.get(st);
            if (parts != null && open != seenSt.contains(st)) {
                for (Display d : parts) { if (open) p.showEntity(plugin, d); else p.hideEntity(plugin, d); }
                if (open) { seenSt.add(st); p.spawnParticle(Particle.END_ROD, station(st).add(0, 1.2, 0), 30, 0.7, 0.9, 0.7, 0.03); }
                else seenSt.remove(st);
            }
            TextDisplay label = map.get("st:" + st.name());
            // the altar is the next big goal, so while locked it still shows where it will be and how close you are
            String lockedText = !open && st == Station.ALTAR ? lockedAltarText(s) : "";
            Holo.set(label, open ? stationText(p, s, st) : lockedText);
            if (label != null) label.setBackgroundColor(open || !lockedText.isEmpty() ? org.bukkit.Color.fromARGB(150, 8, 10, 18) : org.bukkit.Color.fromARGB(0, 0, 0, 0));
        }
        Holo.set(map.get("board"), boardText(p, s));
        researchHelp(p, s);
        networkHelp(p, s);
        labHelp(p, s);
        dimensionHelp(p, s);
        labCompletion(p, s);
        updateGoalBar(p, s);
        for (Terminal t : terminals) t.render(p);
        deck.update(p);
    }

    // ================================================================== text

    /** Experiment completion fanfare (the engine sets labCompleted). */
    private void labCompletion(Player p, PlayerSession s) {
        String done = s.labCompleted;
        if (done == null) return;
        s.labCompleted = null;
        String[] parts = done.split("\\|");
        var x = plugin.engine().content().experimentById.get(parts[0]);
        if (x == null) return;
        boolean first = s.data.counterLong("exp_" + x.id()) == 1;
        p.showTitle(net.kyori.adventure.title.Title.title(Text.mm("<#C79CFF><bold>EXPERIMENT COMPLETE"),
                Text.mm(x.name() + " <#5A6072>· <#C79CFF>+" + parts[1] + " ◇")));
        p.sendMessage(Text.mm("<#C79CFF>◇ <white>" + x.name() + " <gray>complete! <#C79CFF>+" + parts[1] + " Quantum Particles"
                + (first ? "\n<#FFD98A>✦ New Discovery available in Lab Research!" : "")));
        p.playSound(p.getLocation(), org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.3f);
        p.spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 80, 0.6, 1, 0.6, 0.05);
    }

    /** One-time explainer when Dimensional Production unlocks. */
    private void dimensionHelp(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        if (s.data.settingBool("help.dimensions", false) || !e.network.dimensionsUnlocked(s)) return;
        s.data.setting("help.dimensions", "true");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.showTitle(net.kyori.adventure.title.Title.title(Text.mm("<gradient:#FF9CF5:#9CFFE0><bold>DIMENSIONAL PRODUCTION"), Text.mm("<#C9D2E3>Production Deck · through the spawn arch")));
            for (String line : List.of(
                    "<gradient:#FF9CF5:#9CFFE0><bold>✺ DIMENSIONAL PRODUCTION</bold></gradient> <#5A6072>— Production Deck (cross the bridge behind spawn)",
                    "<#C9D2E3>Your cosmic generators make <#8A7BFF>Dark Matter</#8A7BFF>. The <#FF9CF5>Stellar Collider</#FF9CF5> burns it with Energy Cells",
                    "<#C9D2E3>into <#FF9CF5>Cosmic Energy</#FF9CF5>; the <#9CFFE0>Exotic Reactor</#9CFFE0> makes <#9CFFE0>Exotic Matter</#9CFFE0> but is <white>rate-limited</white>.",
                    "<#C9D2E3>Collider + Reactor running together = <white>synergy</white> (+50% speed each).",
                    "<#C9D2E3>Held Exotic Matter boosts all production; Cosmic Energy boosts cosmic generators.",
                    "<#C9D2E3>Spend both on <white>Dim. Research</white>. Everything here is kept through Singularity."))
                p.sendMessage(Text.mm(line));
            p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_END_PORTAL_SPAWN, 0.6f, 1.2f);
        }, 120L);
    }

    /** One-time explainer when the Quantum Laboratory unlocks. */
    private void labHelp(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        if (s.data.settingBool("help.lab", false) || !e.lab.unlocked(s)) return;
        s.data.setting("help.lab", "true");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.showTitle(net.kyori.adventure.title.Title.title(Text.mm("<#C79CFF><bold>QUANTUM LABORATORY"), Text.mm("<#C9D2E3>Research Lab · Experiments tab")));
            for (String line : List.of(
                    "<#C79CFF><bold>◇ QUANTUM LABORATORY</bold> <#5A6072>— Research Lab terminal (west wall)",
                    "<#C9D2E3><white>Experiments</white> restart your run under strange rules (half production, only Basic",
                    "<#C9D2E3>generators, no upgrades...). Reach the goal to earn <#C79CFF>Quantum Particles ◇</#C79CFF>.",
                    "<#C9D2E3>Each first completion unlocks a <#FFD98A>Discovery</#FFD98A>: a brand new mechanic in <white>Lab Research</white>.",
                    "<#C9D2E3>Experiments are repeatable: goals and rewards grow every time."))
                p.sendMessage(Text.mm(line));
            p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_BEACON_POWER_SELECT, 1f, 0.8f);
        }, 100L);
    }

    /** One-time explainer when the Production Network unlocks. */
    private void networkHelp(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        if (s.data.settingBool("help.network", false) || !e.network.unlocked(s)) return;
        s.data.setting("help.network", "true");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.showTitle(net.kyori.adventure.title.Title.title(Text.mm("<#FFB86B><bold>PRODUCTION NETWORK"), Text.mm("<#C9D2E3>Production Deck · through the spawn arch")));
            for (String line : List.of(
                    "<#FFB86B><bold>⚙ PRODUCTION NETWORK</bold> <#5A6072>— Production Deck: walk through the spawn arch and over the bridge",
                    "<#C9D2E3>1. Use the <#FFD98A>Diversion console</#FFD98A>: part of your cash production becomes <#C8A27A>Raw Ore</#C8A27A> (Basic/Steam/Nuclear)",
                    "<#C9D2E3>   and <#7FE8FF>Crystal</#7FE8FF> (Plasma+). Less cash now, materials instead.",
                    "<#C9D2E3>2. <#B8C4D6>Smelter</#B8C4D6> → Alloy, <#FFB86B>Assembler</#FFB86B> → Components, <#FFE45C>Cell Fabricator</#FFE45C> → Energy Cells.",
                    "<#C9D2E3>3. <#FFE45C>Energy Cells ▮</#FFE45C> boost ALL production while you hold them.",
                    "<#C9D2E3>Spend Alloy and Components on <white>Net Upgrades</white>. Prestige keeps the whole network."))
                p.sendMessage(Text.mm(line));
            p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_SMITHING_TABLE_USE, 1f, 1f);
        }, 80L);
    }

    /** One-time explainer the first time Research is available (right after the first Prestige). */
    private void researchHelp(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        if (s.data.settingBool("help.prestige.v2", false) || !e.meets(s, e.content().researchPoints.unlock())) return;
        s.data.setting("help.prestige.v2", "true");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.showTitle(net.kyori.adventure.title.Title.title(Text.mm("<#FFD98A><bold>2 NEW SYSTEMS"),
                    Text.mm("<#C9D2E3>Specializations and the Research Lab")));
            for (String line : List.of(
                    "<#FFD98A><bold>★ SPECIALIZATIONS</bold> <#5A6072>— Specializations board (front wall, left of spawn)",
                    "<#C9D2E3>Spend <#4FD8FF>Energy Cores ⚡</#4FD8FF> on one of three paths: <#FF9D5C>Industrial</#FF9D5C> (raw power),",
                    "<#5CFF9D>Efficiency</#5CFF9D> (discounts & refunds) or <#7FD4FF>Automation</#7FD4FF> (the game plays itself).",
                    "<#C9D2E3>Your <white>focus</white> path is 50% stronger; the others cost double. Choose wisely!",
                    "",
                    "<#B98CFF><bold>✎ RESEARCH LAB</bold> <#5A6072>— west wall, next to the Upgrade Forge",
                    "<#C9D2E3>You now earn <#B98CFF>Research Points (✎)</#B98CFF> every second, even while you play normally.",
                    "<#C9D2E3>Research is <white>never reset</white> by Prestige: it's how each run gets faster.",
                    "<#8C93A8> • <white>Industrial</white> boosts generators  • <white>Economic</white> cuts costs",
                    "<#8C93A8> • <white>Automation</white> collects & buys for you  • <white>Quantum</white> boosts resets",
                    "<#7FE8B6>➜ Follow the arrow: the goal bar points at research you can afford."))
                p.sendMessage(Text.mm(line));
            p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.2f);
        }, 60L);
    }

    private String lockedAltarText(PlayerSession s) {
        LayerDef l = plugin.engine().content().layers.getFirst();
        double f = plugin.engine().progress(s, l.unlock());
        return "<#5A6072>🔒 " + l.color() + "<bold>" + l.name().toUpperCase() + " ALTAR</bold>\n<#8C93A8>Unlocks at " + String.join(", ", l.unlock().describe())
                + "\n" + Holo.bar(f, 18) + " <white>" + Math.round(f * 100) + "%\n<#5A6072>Prestige here to unlock Research";
    }

    private String generatorText(PlayerSession s, GeneratorDef g, boolean unlocked) {
        GameEngine e = plugin.engine();
        if (e.lab.generatorBlocked(s, g.id()))
            return "<#A3AEC7>" + Text.strip(g.name()) + "\n<#FF8A8A>⛔ Disabled by " + e.lab.active(s).name();
        if (!unlocked) return "<#A3AEC7>🔒 " + Text.strip(g.name()) + "\n<#FFD98A>" + String.join("\n", g.unlock().describe());
        long owned = s.data.owned(g.id());
        String mode = s.buyMode.equals("max") ? "MAX" : "x" + s.buyMode;
        StringBuilder sb = new StringBuilder();
        sb.append(g.name()).append(" <#5A6072>×<white>").append(NumberFormatter.format(owned)).append('\n');
        if (owned == 0) sb.append("<#8C93A8>Blueprint — buy one to build it\n");
        else {
            sb.append("<#5CFF9D>$").append(NumberFormatter.format(s.generatorIncome(g.id()))).append("/s");
            // Production Network: what this generator feeds into its extractor
            double div = e.network.divert(s);
            if (div > 0) for (var ex : e.content().extractors) if (ex.generators().contains(g.id())) {
                double r = div * ex.perGenerator() * owned * (1 + s.stats().additive(ex.stat()));
                sb.append(" <#5A6072>· ").append(ex.resource().color).append('+').append(NumberFormatter.format(BigMath.of(r))).append(ex.resource().symbol).append("/s");
            }
        }
        if (g.milestoneEvery() > 0 && owned > 0) {
            long lvl = g.level(owned);
            sb.append(" <#5A6072>· <#8C93A8>Lv <white>").append(lvl).append('\n')
                    .append(Holo.bar((owned % g.milestoneEvery()) / (double) g.milestoneEvery(), 10))
                    .append(" <#8C93A8>x").append(NumberFormatter.format(g.milestoneMultiplier())).append(" <#5A6072>in <#8C93A8>").append((lvl + 1) * g.milestoneEvery() - owned).append('\n');
        }
        GameEngine.Purchase q = e.quote(s, g, s.buyMode);
        if (!e.bulkUnlocked(s, s.buyMode)) sb.append("<#FF5C5C>Buy ").append(mode).append(" locked");
        else if (q.status() == GameEngine.Status.MAXED) sb.append("<#5CFF9D>MAXED");
        else sb.append(q.status() == GameEngine.Status.OK ? "<#5CFF9D>▶ " : "<#FF5C5C>✖ ").append("Buy ").append(mode)
                    .append(q.quantity() > 1 || s.buyMode.equals("max") ? " (" + q.quantity() + ")" : "").append(" <white>$").append(NumberFormatter.format(q.cost()));
        return sb.toString();
    }

    private String stationText(Player p, PlayerSession s, Station st) {
        GameEngine e = plugin.engine();
        return switch (st) {
            case COLLECTOR -> {
                String off = s.data.offlinePending().signum() > 0 ? "\n<#B98CFF>+$" + NumberFormatter.format(s.data.offlinePending()) + " offline earnings" : "";
                if (e.autoCollectActive(s)) yield "<#5CFF9D><bold>COLLECTOR</bold>\n<#8C93A8>Auto Collect <#5CFF9D>ON" + off
                        + (off.isEmpty() ? "" : "\n<#5A6072>Click to claim");
                double f = s.storageCap().signum() > 0 ? BigMath.div(s.data.uncollected(), s.storageCap()).doubleValue() : 0;
                yield "<#5CFF9D><bold>COLLECTOR</bold>\n<white>$" + NumberFormatter.format(s.data.uncollected()) + " <#5A6072>/ $" + NumberFormatter.format(s.storageCap())
                        + "\n" + Holo.bar(f, 18) + (f >= 1 ? "\n<#FF5C5C><bold>STORAGE FULL</bold>" : "") + off + "\n<#5A6072>Click to collect";
            }
            case ALTAR -> {
                LayerDef l = e.content().layers.getFirst();
                BigDecimal pending = e.pendingReward(s, l);
                String head = l.color() + "<bold>" + l.name().toUpperCase() + " ALTAR</bold>\n<#8C93A8>Cores <#4FD8FF>⚡" + NumberFormatter.format(s.data.balance(Currency.ENERGY_CORES))
                        + "  <#8C93A8>Pending <#4FD8FF>+" + NumberFormatter.format(pending);
                if (!e.layerUnlocked(s, l)) yield head + "\n<#FF5C5C>🔒 " + String.join(", ", l.unlock().describe());
                if (content.altarArmed(p)) yield head + "\n<#FF5C5C><bold>CLICK AGAIN TO CONFIRM</bold>";
                boolean ready = pending.signum() > 0 && pending.compareTo(l.minimumReward()) >= 0;
                yield head + "\n" + (ready ? "<#5CFF9D>▶ Click to prestige" : "<#8C93A8>Next core at $" + NumberFormatter.format(e.nextRewardAt(s, l)));
            }
            case REACTOR -> {
                long now = e.now();
                String head = "<#FF5C5C><bold>OVERCLOCK REACTOR</bold>\n<#8C93A8>x" + NumberFormatter.format(BigMath.of(e.overclockMultiplier(s))) + " production surge";
                if (!s.stats().has("unlock.overclock")) yield head + "\n<#5A6072>🔒 Energy Shop: Overclock Core";
                if (now < s.data.overclockUntil()) yield head + "\n<#5CFF9D><bold>ACTIVE</bold> <white>" + NumberFormatter.duration((s.data.overclockUntil() - now) / 1000);
                if (now < s.data.overclockReadyAt()) yield head + "\n<#8C93A8>Recharging " + Holo.bar(1 - (s.data.overclockReadyAt() - now)
                        / (double) Math.max(1, e.content().settings.overclockCooldownSec() * 1000), 12);
                yield head + "\n<#5CFF9D>▶ READY — click to ignite";
            }
        };
    }

    private String boardText(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        StringBuilder sb = new StringBuilder("<gradient:#4FD8FF:#B98CFF><bold>").append(p.getName().toUpperCase()).append("'S EMPIRE</bold></gradient>");
        if (!s.data.title().isEmpty()) sb.append(" <#FFD45C>[").append(Text.escape(s.data.title())).append("]");
        sb.append("\n<#8C93A8>Cash <#5CFF9D>$").append(NumberFormatter.format(s.data.cash()))
                .append("    <#8C93A8>Income <#5CFF9D>$").append(NumberFormatter.format(s.income())).append("/s\n")
                .append("<#8C93A8>Multiplier <white>").append(NumberFormatter.multiplier(s.globalMultiplier()))
                .append("    <#8C93A8>Generators <white>").append(NumberFormatter.format(s.data.totalOwned()));
        StringBuilder cur = new StringBuilder();
        for (Currency c : new Currency[]{Currency.ENERGY_CORES, Currency.RESEARCH_POINTS, Currency.QUANTUM_SHARDS, Currency.COSMIC_ESSENCE})
            if (s.data.balance(c).signum() > 0) cur.append("   ").append(c.color).append(c.symbol).append(' ').append(NumberFormatter.format(s.data.balance(c)));
        if (!cur.isEmpty()) sb.append('\n').append(cur.toString().trim());
        String focus = e.specFocus(s);
        var top = e.highestLayer(s);
        StringBuilder status = new StringBuilder();
        if (top != null) status.append(top.color()).append("◆ ").append(top.name());
        if (focus != null) { var fp = e.content().specPaths.get(focus); status.append(status.isEmpty() ? "" : "   ").append(fp.color()).append("★ ").append(fp.name()); }
        if (e.network.unlocked(s)) status.append(status.isEmpty() ? "" : "   ").append("<#FFB86B>⚙ Network ").append(Math.round(e.network.divert(s) * 100)).append('%')
                .append(" <#FFE45C>▮ ").append(NumberFormatter.format(s.data.balance(Currency.ENERGY_CELLS)));
        if (!status.isEmpty()) sb.append('\n').append(status);
        var exp = e.lab.active(s);
        if (exp != null) {
            double f = e.lab.progress(s, exp);
            sb.append("\n<#C79CFF>◉ EXPERIMENT ").append(exp.name()).append(' ').append(Holo.bar(f, 12)).append(" <white>").append(Math.round(f * 100)).append('%');
        }
        if (e.eventMultiplier().compareTo(BigDecimal.ONE) > 0)
            sb.append("\n<gradient:#FFD45C:#FF6BE6>EVENT x").append(NumberFormatter.format(e.eventMultiplier())).append("</gradient> <#8C93A8>")
                    .append(NumberFormatter.duration(e.eventRemainingMs() / 1000));
        return sb.toString();
    }

    /**
     * "Next goal" boss bar. The goal (next locked generator, else the first reset layer) is split into 10
     * checkpoints between where the player stood when the goal started and the target, so there is always a
     * near, concrete step, plus a tip for the best thing to do right now.
     */
    private void updateGoalBar(Player p, PlayerSession s) {
        GameEngine e = plugin.engine();
        if (tutorial != null && tutorial.active(s)) { hideGoalBars(p); return; }   // the tutorial's own bar takes this slot
        String name = null;
        com.infinite.model.Requirement req = null;
        for (GeneratorDef g : e.content().generators)
            if (!e.generatorUnlocked(s, g)) { name = "Unlock " + Text.strip(g.name()); req = g.unlock(); break; }
        LayerDef l = e.content().layers.getFirst();
        if (name == null && !e.layerUnlocked(s, l)) { name = "Unlock " + Text.strip(l.name()); req = l.unlock(); }
        var bar = goalBars.get(p.getUniqueId());
        if (name == null) { hideGoalBars(p); return; }
        // first unmet condition is the one we guide toward
        com.infinite.model.Requirement.Condition cond = null;
        for (var c : req.conditions()) if (!c.test(e.metric(s, c.key()))) { cond = c; break; }
        if (cond == null) return;
        double actual = e.metric(s, cond.key()).doubleValue();
        double target = cond.value().doubleValue();
        String id = name + "|" + cond.key() + "|";
        String saved = s.data.settingOr("goal", "");
        double start;
        try {
            if (!saved.startsWith(id)) throw new NumberFormatException();
            start = Double.parseDouble(saved.substring(id.length()));
        } catch (NumberFormatException ex) { start = actual; s.data.setting("goal", id + actual); }
        start = Math.min(start, actual);
        boolean geometric = start > 0 && target / start >= 20;
        double[] cp = new double[11];
        for (int k = 0; k <= 10; k++) {
            double f = k / 10.0;
            cp[k] = geometric ? start * Math.pow(target / start, f) : start + (target - start) * f;
            if (k > 0 && cp[k] >= 1) cp[k] = niceRound(cp[k]);
        }
        cp[10] = target;
        int step = 1;
        while (step < 10 && actual >= cp[step]) step++;
        double lo = cp[step - 1], hi = cp[step];
        double frac = hi <= lo ? 1 : geometric && lo > 0 && actual > 0
                ? Math.log(actual / lo) / Math.log(hi / lo) : (actual - lo) / (hi - lo);
        frac = Math.max(0, Math.min(1, frac));
        float progress = (float) Math.max(0, Math.min(1, (step - 1 + frac) / 10.0));
        String stepText = new com.infinite.model.Requirement.Condition(cond.key(), ">=", java.math.BigDecimal.valueOf(Math.ceil(cp[step]))).describe();
        Tip tip = bestTip(s, cond.key());
        tips.put(p.getUniqueId(), tip);
        var goalTitle = Text.mm("<#FFD98A><bold>GOAL</bold> <white>" + Text.escape(name) + " <#5A6072>· <#A3AEC7>" + Text.escape(cond.describe()));
        var stepTitle = Text.mm("<#7FD4FF><bold>STEP " + step + "/10</bold> <#C9D2E3>" + Text.escape(stepText)
                + (tip == null ? "" : " <#5A6072>· <#7FE8B6>➜ " + Text.escape(tip.text())));
        if (bar == null) {
            bar = net.kyori.adventure.bossbar.BossBar.bossBar(goalTitle, progress, net.kyori.adventure.bossbar.BossBar.Color.YELLOW, net.kyori.adventure.bossbar.BossBar.Overlay.NOTCHED_10);
            goalBars.put(p.getUniqueId(), bar);
            p.showBossBar(bar);
        } else {
            if (!goalTitle.equals(bar.name())) bar.name(goalTitle);
            if (Math.abs(bar.progress() - progress) > 0.001f) bar.progress(progress);
        }
        var sb = stepBars.get(p.getUniqueId());
        float sp = (float) frac;
        if (sb == null) {
            sb = net.kyori.adventure.bossbar.BossBar.bossBar(stepTitle, sp, net.kyori.adventure.bossbar.BossBar.Color.BLUE, net.kyori.adventure.bossbar.BossBar.Overlay.PROGRESS);
            stepBars.put(p.getUniqueId(), sb);
            p.showBossBar(sb);
        } else {
            if (!stepTitle.equals(sb.name())) sb.name(stepTitle);
            if (Math.abs(sb.progress() - sp) > 0.001f) sb.progress(sp);
        }
    }

    private void hideGoalBars(Player p) {
        var a = goalBars.remove(p.getUniqueId());
        if (a != null) p.hideBossBar(a);
        var b = stepBars.remove(p.getUniqueId());
        if (b != null) p.hideBossBar(b);
        tips.remove(p.getUniqueId());
    }

    /** Upgrade to highlight on the boards: the tutorial's current one, else the goal tip's. */
    public String recommendedUpgrade(PlayerSession s) {
        if (tutorial != null && tutorial.active(s)) {
            String f = tutorial.focusUpgrade(s);
            return f == null || f.isEmpty() ? null : f;
        }
        Tip t = tips.get(s.data.uuid());
        return t == null ? null : t.upgrade();
    }

    /**
     * Picks the purchase that pays for itself soonest: for every next generator and every production upgrade,
     * estimate the income it adds, then score = cost / added income (payback) + time still needed to afford
     * it. Non-production upgrades (offline, storage...) are never suggested. Suggests collecting when the
     * Collector holds the missing cash.
     */
    private Tip bestTip(PlayerSession s, String goalKey) {
        GameEngine e = plugin.engine();
        // permanent progress first: research and Energy Shop purchases are cheap, permanent and easy to forget
        if (e.specUnlocked(s) && e.specFocus(s) == null)
            return new Tip("choose a Specialization focus (Specializations board)", "terminal:4", "Choose a Specialization", null);
        UpgradeDef spec = bestPermanent(s, GameEngine.SPEC_TREE, 0);
        if (spec != null) return new Tip("specialize: " + Text.strip(spec.name()) + " (Specializations board)", "terminal:4", "Buy " + Text.strip(spec.name()), spec.id());
        if (e.network.unlocked(s) && e.network.divert(s) <= 0)
            return new Tip("set a Diversion on the Production Deck", "terminal:5", "Start the Production Network", null);
        UpgradeDef netUp = bestPermanent(s, "network", 0);
        if (netUp != null) return new Tip("network: " + Text.strip(netUp.name()) + " (Production Deck)", "terminal:5", "Buy " + Text.strip(netUp.name()), netUp.id());
        UpgradeDef dimUp = bestPermanent(s, "dimension", 0);
        if (dimUp != null) return new Tip("dimensional research: " + Text.strip(dimUp.name()) + " (Production Deck)", "terminal:5", "Buy " + Text.strip(dimUp.name()), dimUp.id());
        UpgradeDef labUp = bestPermanent(s, "lab", 0);
        if (labUp != null) return new Tip("lab research: " + Text.strip(labUp.name()) + " (Research Lab)", "terminal:1", "Buy " + Text.strip(labUp.name()), labUp.id());
        UpgradeDef rp = bestPermanent(s, "research", s.researchRate().doubleValue());
        if (rp != null) return new Tip("research " + Text.strip(rp.name()) + " (Research Lab)", "terminal:1", "Research " + Text.strip(rp.name()), rp.id());
        UpgradeDef shop = bestPermanent(s, "prestige_shop", 0);
        if (shop != null) return new Tip("buy " + Text.strip(shop.name()) + " (Energy Shop)", "terminal:2", "Buy " + Text.strip(shop.name()), shop.id());
        if (goalKey.endsWith("_count")) return new Tip("reset at the Ascension Core", "terminal:2", "Ascension Core", null);
        double income = Math.max(1e-9, s.income().doubleValue());
        double cash = s.data.cash().doubleValue();
        double stored = e.autoCollectActive(s) ? 0 : s.data.uncollected().doubleValue();
        double global = s.globalMultiplier().doubleValue();
        double bestScore = Double.MAX_VALUE, bestCost = 0;
        Tip best = null;
        List<GeneratorDef> gens = e.content().generators;
        for (int i = 0; i < gens.size() && i < machines.size(); i++) {
            GeneratorDef g = gens.get(i);
            if (!e.generatorUnlocked(s, g)) continue;
            var q = e.quote(s, g, "1");
            if (q.status() == GameEngine.Status.MAXED || q.status() == GameEngine.Status.LOCKED || q.cost().signum() <= 0) continue;
            long owned = s.data.owned(g.id());
            double genInc = s.generatorIncome(g.id()).doubleValue();
            double per = owned > 0 ? genInc / owned : g.baseProduction().doubleValue() * global;
            double gain = per;
            if (g.milestoneEvery() > 0 && (owned + 1) % g.milestoneEvery() == 0) gain += (genInc + per) * (g.milestoneMultiplier().doubleValue() - 1);
            double cost = q.cost().doubleValue();
            double score = score(cost, gain, cash + stored, income);
            if (score < bestScore) { bestScore = score; bestCost = cost; best = new Tip("buy a " + Text.strip(g.name()), "pad:" + i, "Buy " + Text.strip(g.name()), null); }
        }
        for (var u : e.content().tree("upgrades")) {
            GameEngine.Status st = e.upgradeStatus(s, u);
            if (st != GameEngine.Status.OK && st != GameEngine.Status.NOT_ENOUGH) continue;
            double gain = value(s, u) * income;   // same value model as research / Energy Shop tips
            if (gain <= 0) continue;
            double cost = e.upgradeCost(s, u).doubleValue();
            double score = score(cost, gain, cash + stored, income);
            if (score < bestScore) { bestScore = score; bestCost = cost; best = new Tip("buy " + Text.strip(u.name()) + " (Upgrade Forge)", "terminal:0", "Buy " + Text.strip(u.name()), u.id()); }
        }
        if (best == null) return null;
        if (cash < bestCost && cash + stored >= bestCost)
            return new Tip("collect, then " + best.text(), "station:COLLECTOR", "Collect your cash", best.upgrade());
        return best;
    }

    /**
     * Best node of a permanent tree (research, Energy Shop): highest estimated value per cost, counting the
     * wait until it is affordable ({@code rate} = currency per second, 0 = only what you have now). Returns
     * it only when it can be bought right now; otherwise null (the tip falls back to cash purchases).
     */
    private UpgradeDef bestPermanent(PlayerSession s, String tree, double rate) {
        GameEngine e = plugin.engine();
        UpgradeDef best = null;
        double bestScore = Double.MAX_VALUE;
        for (UpgradeDef u : e.content().tree(tree)) {
            GameEngine.Status st = e.upgradeStatus(s, u);
            if (st != GameEngine.Status.OK && !(st == GameEngine.Status.NOT_ENOUGH && rate > 0)) continue;
            double value = value(s, u);
            if (value <= 0) continue;
            double cost = e.upgradeCost(s, u).doubleValue();
            double have = s.data.balance(u.currency()).doubleValue();
            double score = cost / value + (rate > 0 ? Math.max(0, cost - have) / rate : 0);
            if (score < bestScore) { bestScore = score; best = u; }
        }
        return best != null && e.upgradeStatus(s, best) == GameEngine.Status.OK ? best : null;
    }

    /** Rough "how much faster does this make me" estimate (0.5 = +50% progress speed) for one more level. */
    private double value(PlayerSession s, UpgradeDef u) {
        double income = Math.max(1e-9, s.income().doubleValue());
        double v = 0;
        for (var ef : u.effects()) {
            String stat = ef.stat();
            boolean mult = ef.mode() == com.infinite.model.Effect.Mode.MULT, add = ef.mode() == com.infinite.model.Effect.Mode.ADD;
            boolean flag = ef.mode() == com.infinite.model.Effect.Mode.FLAG;
            if (flag && s.stats().has(stat)) continue;   // already unlocked
            if (stat.startsWith("production.gen.") && mult)
                v += s.generatorIncome(stat.substring("production.gen.".length())).doubleValue() / income * (ef.value() - 1);
            else if ((stat.equals("production.global") || stat.equals("production.generators")) && mult) v += ef.value() - 1;
            else if ((stat.equals("production.global") || stat.equals("production.generators")) && add) v += ef.value() / (1 + s.stats().additive(stat));
            else if (stat.equals("cost.generators") && mult) v += (1 / ef.value() - 1) * 0.6;
            else if (stat.equals("cost.upgrades") && mult) v += (1 / ef.value() - 1) * 0.3;
            else if (stat.equals("prestige.core_bonus")) {
                double cores = s.data.balance(Currency.ENERGY_CORES).doubleValue();
                double eff = Math.pow(Math.max(cores, 10), plugin.engine().content().settings.coreBonusExponent());
                double now = (plugin.engine().content().settings.coreBonusPercent() + s.stats().additive(stat)) / 100.0;
                v += eff * (ef.value() / 100.0) / (1 + now * eff);
            }
            else if (stat.startsWith("network.")) v += 0.25 * ef.value();   // feeds Energy Cells
            else if (stat.equals("lab.observer")) v += ef.value();
            else if (stat.startsWith("dimension.") || stat.equals("cosmic.production")) v += 0.4;
            else if (stat.equals("lab.free_divert") || stat.equals("lab.resonance")) v += 0.5;
            else if (stat.startsWith("lab.")) v += 0.3;
            else if (stat.equals("cost.research") && ef.mode() == com.infinite.model.Effect.Mode.MULT) v += (1 / ef.value() - 1) * 0.4;
            else if (stat.equals("spec.chain")) v += ef.value() * 3;            // ~10 levels of the tier below
            else if (stat.equals("spec.milestone")) v += ef.value() * 1.2;
            else if (stat.equals("spec.refund")) v += ef.value() * 0.8;
            else if (stat.equals("spec.bulk_discount")) v += ef.value() * 0.5;
            else if (stat.equals("spec.automated")) v += s.stats().has("unlock.auto_buy") ? ef.value() : ef.value() * 0.5;
            else if (stat.startsWith("gain.")) v += (mult ? ef.value() - 1 : ef.value() / (1 + s.stats().additive(stat))) * 0.5;
            else if (stat.equals("research.speed")) v += ef.value() / (1 + s.stats().additive(stat)) * 0.3;
            else if (stat.startsWith("unlock.auto_") || stat.startsWith("keep.tree.")) v += 0.5;
            else if (stat.equals("unlock.overclock")) v += 0.3;
            else if (stat.startsWith("unlock.") && !stat.startsWith("unlock.offline")) v += 0.15;
            else if (stat.startsWith("quantum.") || stat.startsWith("retain.")) v += 0.3 * ef.value();
            // offline, storage, overclock tuning...: never suggested (they don't speed up active play)
        }
        return v;
    }

    private static double score(double cost, double gain, double have, double income) {
        return cost / gain + Math.max(0, (cost - have) / income);
    }

    /**
     * First purchase of a machine: a ~10 s construction cinematic, seen only by the buyer.
     * <ol>
     *   <li>The wireframe bursts away; a glowing holographic preview of every part is printed bottom-up.</li>
     *   <li>Each real part (bottom to top) is first shown as a temporary per-player copy that drops in from
     *       above, spinning and growing from nothing, then lands with sparks and a note; the shared part
     *       replaces it on landing. The scan plane rises with the build.</li>
     *   <li>A boss bar (shared by all running builds) shows progress, leaving the action bar to the tutorial.</li>
     *   <li>Finale: the scan plane flashes out, the blueprint dissolves, light beam + "ONLINE!".</li>
     * </ol>
     */
    private void buildAnimation(Player p, int i, Set<MachineModel.Part> now) {
        MachineModel m = machines.get(i);
        List<BlockDisplay> add = new ArrayList<>();
        for (MachineModel.Part part : now) if (part != MachineModel.Part.BLUEPRINT) add.addAll(m.parts(part));
        construct(p, i, List.of(), add, m.parts(MachineModel.Part.BLUEPRINT), "Constructing", "ONLINE!", 190);
    }

    /** Tier-up: the old tier takes itself apart (top-down), then the new tier is built like a blueprint. */
    private void tierAnimation(Player p, int i, Set<MachineModel.Part> prev, Set<MachineModel.Part> now) {
        MachineModel m = machines.get(i);
        List<BlockDisplay> remove = new ArrayList<>(), add = new ArrayList<>();
        for (MachineModel.Part part : prev) if (!now.contains(part)) remove.addAll(m.parts(part));
        for (MachineModel.Part part : now) if (!prev.contains(part)) add.addAll(m.parts(part));
        int tier = now.contains(MachineModel.Part.TIER4) ? 4 : now.contains(MachineModel.Part.TIER3) ? 3 : 2;
        construct(p, i, remove, add, List.of(), "Upgrading to Tier " + tier, "TIER " + tier + "!", 140);
    }

    private static float holoPitch(long delay, long lead) { return Math.min(1f, delay / (float) Math.max(10, lead + 8)); }

    private void construct(Player p, int i, List<BlockDisplay> removeList, List<BlockDisplay> addList, List<BlockDisplay> fadeOut,
                           String verb, String finaleWord, long buildTicks) {
        MachineModel m = machines.get(i);
        String key = p.getUniqueId() + ":" + i;
        building.add(key);
        List<BlockDisplay> pieces = new ArrayList<>(addList);
        pieces.sort(java.util.Comparator.comparingDouble(d -> d.getTransformation().getTranslation().y()));
        List<BlockDisplay> old = new ArrayList<>(removeList);
        old.sort(java.util.Comparator.comparingDouble(d -> -d.getTransformation().getTranslation().y()));
        Location pad = pad(i);
        String gname = Text.strip(plugin.engine().content().generators.get(i).name());
        Material accent = ACCENTS[i % ACCENTS.length];
        int n = Math.max(1, pieces.size());
        final long total = buildTicks;
        final long lead = old.isEmpty() ? 0 : 40;   // time spent dismantling the old tier first
        // dismantle: each old part lifts off, spins and shrinks away (top first)
        for (int k = 0; k < old.size(); k++) {
            BlockDisplay real = old.get(k);
            long delay = (long) k * 36 / Math.max(1, old.size());
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !real.isValid()) return;
                org.bukkit.util.Transformation fin = real.getTransformation();
                var tr = fin.getTranslation(); var sc = fin.getScale();
                org.joml.Vector3f centre = new org.joml.Vector3f(tr).add(sc.x() / 2f, sc.y() / 2f, sc.z() / 2f);
                BlockDisplay ghost = world.spawn(real.getLocation(), BlockDisplay.class, d -> {
                    d.setBlock(real.getBlock());
                    d.setPersistent(false);
                    d.setVisibleByDefault(false);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTransformation(fin);
                });
                p.showEntity(plugin, ghost);
                p.hideEntity(plugin, real);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!ghost.isValid()) return;
                    ghost.setInterpolationDelay(0);
                    ghost.setInterpolationDuration(7);
                    ghost.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(centre).add(0, 1.4f, 0),
                            new org.joml.Quaternionf().rotateY((float) Math.PI), new org.joml.Vector3f(0.001f), new org.joml.Quaternionf()));
                }, 1L);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    ghost.remove();
                    if (p.isOnline()) p.spawnParticle(Particle.END_ROD, pad.clone().add(centre.x(), centre.y() + 1.4, centre.z()), 2, 0.05, 0.05, 0.05, 0.02);
                }, 9L);
                p.playSound(pad, org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_STEP, 0.4f, 1.8f - 0.8f * delay / 40f);
            }, delay);
        }

        // scan plane that rises with the build
        BlockDisplay scan = world.spawn(pad, BlockDisplay.class, d -> {
            d.setBlock(Material.LIGHT_BLUE_STAINED_GLASS.createBlockData());
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(org.bukkit.Color.fromRGB(127, 212, 255));
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(-1.6f, 0.05f, -1.6f), new org.joml.Quaternionf(), new org.joml.Vector3f(3.2f, 0.02f, 3.2f), new org.joml.Quaternionf()));
        });
        // (scan plane is no longer shown: players found it distracting; kept invisible so timing code stays simple)
        p.playSound(pad, org.bukkit.Sound.BLOCK_BEACON_POWER_SELECT, 0.7f, 0.7f);
        // Blueprint: the old wireframe (first build) bursts away, and a glowing holographic preview of every
        // new part is "printed" bottom-up. Each preview is replaced by the real part when that part lands.
        for (BlockDisplay d : fadeOut) {
            p.hideEntity(plugin, d);
            var t0 = d.getTransformation().getTranslation();
            p.spawnParticle(Particle.END_ROD, pad.clone().add(t0.x(), t0.y() + 0.1, t0.z()), 1, 0.05, 0.05, 0.05, 0.03);
        }
        Map<BlockDisplay, BlockDisplay> preview = new HashMap<>();
        for (int k = 0; k < pieces.size(); k++) {
            BlockDisplay real = pieces.get(k);
            org.bukkit.util.Transformation fin = real.getTransformation();
            var tr = fin.getTranslation();
            var sc = fin.getScale();
            org.joml.Vector3f grown = new org.joml.Vector3f(sc).mul(1.04f);
            org.joml.Vector3f grownTr = new org.joml.Vector3f(tr).sub(sc.x() * 0.02f, 0, sc.z() * 0.02f);
            BlockDisplay holo = world.spawn(real.getLocation(), BlockDisplay.class, d -> {
                d.setBlock(Material.LIGHT_BLUE_STAINED_GLASS.createBlockData());
                d.setPersistent(false);
                d.setVisibleByDefault(false);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setGlowing(true);
                d.setGlowColorOverride(org.bukkit.Color.fromRGB(127, 212, 255));
                d.setTransformation(new org.bukkit.util.Transformation(grownTr, fin.getLeftRotation(),
                        new org.joml.Vector3f(grown.x(), 0.001f, grown.z()), fin.getRightRotation()));
            });
            preview.put(real, holo);
            long delay = (long) k * Math.max(10, lead + 8) / n;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !holo.isValid()) return;
                p.showEntity(plugin, holo);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!holo.isValid()) return;
                    holo.setInterpolationDelay(0);
                    holo.setInterpolationDuration(6);
                    holo.setTransformation(new org.bukkit.util.Transformation(grownTr, fin.getLeftRotation(), grown, fin.getRightRotation()));
                }, 1L);
                if (delay % 3 == 0) p.playSound(pad, org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.25f, 1.4f + 0.6f * holoPitch(delay, lead));
            }, delay);
        }

        for (int k = 0; k < pieces.size(); k++) {
            BlockDisplay real = pieces.get(k);
            long delay = lead + 10 + (long) k * total / n;
            float pitch = 0.6f + 1.3f * k / n;
            int idx = k;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !real.isValid()) return;
                org.bukkit.util.Transformation fin = real.getTransformation();
                var tr = fin.getTranslation();
                var sc = fin.getScale();
                org.joml.Vector3f centre = new org.joml.Vector3f(tr).add(sc.x() / 2f, sc.y() / 2f, sc.z() / 2f);
                // temporary copy: starts tiny, spun and 1.4 above, then drops into place
                BlockDisplay ghost = world.spawn(real.getLocation(), BlockDisplay.class, d -> {
                    d.setBlock(real.getBlock());
                    d.setPersistent(false);
                    d.setVisibleByDefault(false);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(centre).add(0, 1.4f, 0),
                            new org.joml.Quaternionf().rotateY((float) Math.PI), new org.joml.Vector3f(0.001f), new org.joml.Quaternionf()));
                });
                p.showEntity(plugin, ghost);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!ghost.isValid()) return;
                    ghost.setInterpolationDelay(0);
                    ghost.setInterpolationDuration(6);
                    ghost.setTransformation(fin);
                }, 1L);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    ghost.remove();
                    BlockDisplay hol = preview.remove(real);
                    if (hol != null) hol.remove();
                    if (!p.isOnline()) return;
                    p.showEntity(plugin, real);
                    Location at = pad.clone().add(centre.x(), centre.y(), centre.z());
                    p.spawnParticle(Particle.ELECTRIC_SPARK, at, 6, 0.15, 0.15, 0.15, 0.08);
                    p.spawnParticle(Particle.WAX_ON, at, 2, 0.1, 0.1, 0.1, 0);
                    p.playSound(at, org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING, 0.3f, pitch);
                    if (idx % 3 == 0) p.playSound(at, org.bukkit.Sound.BLOCK_ANVIL_PLACE, 0.12f, 1.6f);
                    // scan plane follows the build height
                    if (scan.isValid()) {
                        scan.setInterpolationDelay(0);
                        scan.setInterpolationDuration(5);
                        scan.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(-1.6f, tr.y() + sc.y(), -1.6f), new org.joml.Quaternionf(), new org.joml.Vector3f(3.2f, 0.02f, 3.2f), new org.joml.Quaternionf()));
                    }
                    buildBar.progress(p, key, gname, verb, (idx + 1) / (double) n);
                }, 8L);
            }, delay);
        }
        // finale
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) { scan.remove(); building.remove(key); preview.values().forEach(Entity::remove); return; }
            if (scan.isValid()) {
                scan.setInterpolationDelay(0);
                scan.setInterpolationDuration(8);
                scan.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(-3f, 0.05f, -3f), new org.joml.Quaternionf(), new org.joml.Vector3f(6f, 0.001f, 6f), new org.joml.Quaternionf()));
            }
            preview.values().forEach(Entity::remove);
            preview.clear();
        }, lead + total + 20);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            scan.remove();
            building.remove(key);
            if (!p.isOnline()) return;
            MachineFx.tierUp(plugin, p, pad, accent, "<#7FE8B6><bold>" + Text.escape(gname.toUpperCase(java.util.Locale.ROOT)) + " " + finaleWord);
            buildBar.finish(p, key, Text.escape(gname) + " " + (fadeOut.isEmpty() ? "upgraded" : "is online"));
        }, lead + total + 32);
    }

    /**
     * Reset cinematic (~3 s, only the resetting player sees it): the screen darkens, energy spirals inward
     * while every machine is dismantled in a puff, then a flash, a shockwave in the layer's colour, a big
     * title with the reward and a fountain of sparks.
     */
    public void resetAnimation(Player p, LayerDef l, String reward) {
        if (!enabled() || !p.getWorld().equals(world)) return;
        Material glass = switch (l.id()) {
            case "ascension" -> Material.MAGENTA_STAINED_GLASS;
            case "singularity" -> Material.YELLOW_STAINED_GLASS;
            default -> Material.LIGHT_BLUE_STAINED_GLASS;
        };
        org.bukkit.Color col = org.bukkit.Color.fromRGB(Integer.parseInt(l.color().replaceAll("[^0-9A-Fa-f]", "").substring(0, 6), 16));
        Particle.DustOptions dust = new Particle.DustOptions(col, 1.4f);
        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 50, 0, false, false, false));
        p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_BEACON_DEACTIVATE, 1f, 0.6f);
        p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_PORTAL_TRIGGER, 0.35f, 1.4f);
        // implosion: rings of particles closing in on the player
        for (int k = 0; k < 15; k++) {
            final double r = 4.0 - k * 0.24;
            final double yOff = 0.2 + k * 0.08;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                Location c = p.getLocation();
                for (int a = 0; a < 24; a++) {
                    double ang = Math.toRadians(a * 15 + r * 40);
                    Location at = c.clone().add(Math.cos(ang) * r, yOff + Math.sin(ang * 3) * 0.2, Math.sin(ang) * r);
                    p.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust);
                    if (a % 4 == 0) p.spawnParticle(Particle.REVERSE_PORTAL, at, 1, 0, 0, 0, 0);
                }
            }, k * 2L);
        }
        // machines are dismantled one after another
        for (int i = 0; i < machines.size(); i++) {
            Location pad = pad(i);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                p.spawnParticle(Particle.CLOUD, pad.clone().add(0, 1.2, 0), 25, 0.8, 0.8, 0.8, 0.02);
                p.spawnParticle(Particle.DUST, pad.clone().add(0, 1.5, 0), 20, 0.7, 1, 0.7, 0, dust);
                p.playSound(pad, org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.5f, 0.8f);
            }, 4L + i * 2L);
        }
        // flash + shockwave + title
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            Location c = p.getLocation();
            try { p.spawnParticle(Particle.FLASH, c.clone().add(0, 1.2, 0), 1, 0, 0, 0, 0, org.bukkit.Color.WHITE); }
            catch (IllegalArgumentException ignored) { p.spawnParticle(Particle.FLASH, c.clone().add(0, 1.2, 0), 1); }
            p.spawnParticle(Particle.FIREWORK, c.clone().add(0, 1, 0), 120, 0.3, 0.3, 0.3, 0.35);
            p.spawnParticle(Particle.END_ROD, c.clone().add(0, 1, 0), 60, 0.2, 0.2, 0.2, 0.25);
            MachineFx.shockwave(plugin, p, c.clone().add(0, 0.1, 0), glass, 0.5f, 16f, 16);
            Bukkit.getScheduler().runTaskLater(plugin, () -> MachineFx.shockwave(plugin, p, c.clone().add(0, 0.1, 0), Material.WHITE_STAINED_GLASS, 0.5f, 11f, 14), 4);
            p.showTitle(net.kyori.adventure.title.Title.title(
                    Text.mm(l.color() + "<bold>" + l.name().toUpperCase(java.util.Locale.ROOT)),
                    Text.mm("<white>+" + reward + " " + l.currency().color + l.currency().display),
                    net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofMillis(150), java.time.Duration.ofMillis(2600), java.time.Duration.ofMillis(900))));
            p.playSound(c, org.bukkit.Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.4f);
            p.playSound(c, org.bukkit.Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.2f);
            p.playSound(c, org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
        }, 32L);
        // fountain of sparks while the title is up
        for (int k = 0; k < 10; k++) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1.5, 0), 12, 0.3, 0.6, 0.3, 0.5);
        }, 36L + k * 3L);
    }

    /** Rounds to 2 significant digits so checkpoints read as $1.2K, $45M, not $1,237.6. */
    private static double niceRound(double v) {
        double mag = Math.pow(10, Math.floor(Math.log10(v)) - 1);
        return Math.ceil(v / mag) * mag;
    }


    // ================================================================== leaderboard

    private static final float LB_TEXT = 0.55f;
    private static final float LB_BAR_W = 2.8f;
    private final List<TextDisplay> lbRows = new ArrayList<>();
    private TextDisplay lbHeader, lbFooter;
    private BlockDisplay lbFill;

    /** A framed board facing into the hub: header, 10 rows that wipe in/out, a timer and a live progress bar. */
    private void buildLeaderboard() {
        Location c = new Location(world, -15.5, FLOOR_Y + 1, 13.5);
        float yaw = -90f; // faces +x, into the hub
        for (int side = -1; side <= 1; side += 2) {
            Location pl = c.clone().add(0, 0, side * 1.75);
            deco(pl, Material.POLISHED_BLACKSTONE_BRICKS, 0.22f, 3.6f, 0.22f, 0, 0, 0, 0, false, 0);
            deco(pl, Material.GOLD_BLOCK, 0.28f, 0.28f, 0.28f, 0, 3.6f, 0, 0, true, 0);
        }
        Location back = c.clone().add(-0.06, 0, 0);
        back.setYaw(yaw);
        deco(back, Material.BLACK_STAINED_GLASS, 3.3f, 3.1f, 0.04f, 0, 0.45f, 0, 0, false, 0);
        deco(back, Material.YELLOW_STAINED_GLASS, 3.4f, 0.05f, 0.08f, 0, 3.55f, 0, 0, true, 0);
        deco(back, Material.YELLOW_STAINED_GLASS, 3.4f, 0.05f, 0.08f, 0, 0.42f, 0, 0, true, 0);
        deco(back, Material.YELLOW_STAINED_GLASS, 3.0f, 0.02f, 0.06f, 0, 2.97f, 0, 0, true, 0);
        lbHeader = lbText(c, yaw, 3.02, 0.75f);
        for (int r = 0; r < 10; r++) lbRows.add(lbText(c, yaw, 2.7 - r * 0.2, LB_TEXT));
        lbFooter = lbText(c, yaw, 0.72, 0.45f);
        // progress bar: dark track + fill that grows across the whole period via client interpolation
        Location bar = c.clone().add(0.0, 0, 0);
        bar.setYaw(yaw);
        deco(bar, Material.GRAY_STAINED_GLASS, LB_BAR_W, 0.08f, 0.03f, 0, 0.58f, 0, 0, false, 0);
        lbFill = Holo.block(world, bar, Material.LIME_STAINED_GLASS, 0.001f, 0.08f, 0.04f, 0, 0.58f, 0.01f, 0, true, true);
        lbFill.setTeleportDuration(0);
        shared.add(lbFill);
    }

    private TextDisplay lbText(Location c, float yaw, double y, float scale) {
        Location t = c.clone().add(0.02, y, 0);
        t.setYaw(yaw);
        TextDisplay d = Holo.text(world, t, true, true, scale);
        d.setLineWidth(260);
        d.setAlignment(TextDisplay.TextAlignment.CENTER);
        shared.add(d);
        return d;
    }

    private static org.bukkit.util.Transformation tf(float tx, float sx, float sy) {
        return new org.bukkit.util.Transformation(new org.joml.Vector3f(tx, 0, 0), new org.joml.Quaternionf(), new org.joml.Vector3f(sx, sy, sy), new org.joml.Quaternionf());
    }

    private static void animate(Display d, org.bukkit.util.Transformation t, int ticks) {
        if (!d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(t);
    }

    private String lbRowText(int rank, List<LeaderboardService.Entry> top) {
        String col = rank == 1 ? "<#FFD45C>" : rank == 2 ? "<#D9DDE6>" : rank == 3 ? "<#FF9D5C>" : "<#5A6072>";
        String num = col + (rank <= 3 ? "<b>#" + rank + "</b>" : "#" + rank);
        if (rank > top.size()) return num + " <#2A2F3C>— — —";
        LeaderboardService.Entry en = top.get(rank - 1);
        return num + " <white>" + Text.escape(en.name()) + " <#8C93A8>" + en.display();
    }

    /** Rotates to the next category; each row wipes out to the right and the new one wipes in from the left. */
    public void updateLeaderboard() {
        if (lbHeader == null || !lbHeader.isValid()) return;
        var cats = LeaderboardService.Category.values();
        lbCurrent = cats[leaderboardCategory++ % cats.length];
        List<LeaderboardService.Entry> top = plugin.leaderboards().top(lbCurrent);
        lbCountdown = lbPeriod;
        String header = "<#FFD45C><bold>🏆 LEADERBOARD</bold>\n<#8C93A8>" + lbCurrent.display;
        lbWipe(lbHeader, header, 0.75f, 0);
        for (int r = 0; r < lbRows.size(); r++) lbWipe(lbRows.get(r), lbRowText(r + 1, top), LB_TEXT, 3 + r * 2);
        renderLeaderboard();
        // progress bar: snap to empty, then grow over the full period (smooth, client-side)
        lbFill.setInterpolationDuration(0);
        lbFill.setTransformation(barTf(0f));
        Bukkit.getScheduler().runTaskLater(plugin, () -> animate(lbFill, barTf(1f), lbPeriod * 20), 2L);
        world.spawnParticle(Particle.END_ROD, lbHeader.getLocation().add(0.2, 0, 0), 12, 0.05, 0.2, 1.4, 0.01);
    }

    private org.bukkit.util.Transformation barTf(float f) {
        float w = Math.max(0.001f, LB_BAR_W * f);
        return new org.bukkit.util.Transformation(new org.joml.Vector3f(-LB_BAR_W / 2f, 0.58f, -0.0f), new org.joml.Quaternionf(),
                new org.joml.Vector3f(w, 0.08f, 0.04f), new org.joml.Quaternionf());
    }

    private void lbWipe(TextDisplay d, String text, float sc, int delay) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> animate(d, tf(1.6f, 0f, sc), 4), delay);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!d.isValid()) return;
            Holo.set(d, text);
            d.setInterpolationDuration(0);
            d.setTransformation(tf(-1.6f, 0f, sc));
        }, delay + 5L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> animate(d, tf(0f, sc, sc), 5), delay + 7L);
    }

    /** Called once per second: counts down and refreshes when the timer runs out. */
    public void tickLeaderboard(int periodSeconds) {
        lbPeriod = Math.max(5, periodSeconds);
        if (lbHeader == null || lbCurrent == null) return;
        if (--lbCountdown <= 0) { plugin.leaderboards().refresh(); updateLeaderboard(); }
        else renderLeaderboard();
    }

    private void renderLeaderboard() {
        var cats = LeaderboardService.Category.values();
        String next = cats[leaderboardCategory % cats.length].display;
        Holo.set(lbFooter, "<#5A6072>Next: <#8C93A8>" + next + " <#5A6072>in <white>" + lbCountdown + "s");
    }

    /** Called every 40 ticks: advances all spinning parts (clients interpolate smoothly). */
    public void animate() {
        if (deck != null) deck.animate();
        for (Display d : spinners) Holo.spin(d, 60);
        for (Display d : counterSpinners) Holo.spin(d, -45);
        machines.forEach(MachineModel::animate);
    }

    // ================================================================== clicks

    /** Returns true if the entity belongs to the hub (the click is then consumed). */
    public boolean click(Player p, Entity target, boolean left) {
        if (!enabled()) return false;
        if (deck.click(p, target, left)) return true;
        for (Terminal t : terminals) {
            if (t.click(p, target, left)) { update(p); return true; }
        }
        PlayerSession s = plugin.players().get(p);
        String genId = genHitboxes.get(target.getUniqueId());
        Station st = stationHitboxes.get(target.getUniqueId());
        if (genId == null && st == null) return isHubEntity(target);
        if (s == null) return true;
        if (st != null && !stationUnlocked(s, st)) return true;
        if (genId != null) {
            if (!left && p.isSneaking()) {
                String[] modes = {"1", "10", "100", "max"};
                int idx = java.util.Arrays.asList(modes).indexOf(s.buyMode);
                for (int k = 1; k <= modes.length; k++) {
                    String m = modes[(idx + k) % modes.length];
                    if (plugin.engine().bulkUnlocked(s, m)) { s.buyMode = m; break; }
                }
                p.sendActionBar(Text.mm("<#8C93A8>Buy amount: <white><bold>" + (s.buyMode.equals("max") ? "MAX" : "x" + s.buyMode)));
                plugin.actions().sound(p, "minecraft:ui.button.click");
            } else {
                GeneratorDef g = plugin.engine().content().generatorById.get(genId);
                int i = plugin.engine().content().generators.indexOf(g);
                long before = s.data.owned(genId);
                long lvlBefore = g == null ? 0 : g.level(before);
                GameEngine.Purchase r = plugin.actions().buyGenerator(p, genId, left && p.isSneaking() ? "1" : s.buyMode);
                if (r != null && g != null && i >= 0) {
                    Location pad = pad(i);
                    Material accent = ACCENTS[i % ACCENTS.length];
                    long after = s.data.owned(genId);
                    if (after > before) {
                        // first build and model tier changes get their own construction cinematic (see update)
                        boolean modelChanges = before == 0 || Math.min(4, 1 + g.level(after)) > Math.min(4, 1 + lvlBefore);
                        if (modelChanges) MachineFx.purchase(plugin, p, pad, accent, "<#5CFF9D>+" + (after - before));
                        else if (g.level(after) > lvlBefore) MachineFx.tierUp(plugin, p, pad, accent, "<#FFD45C><bold>LEVEL " + g.level(after) + "!");
                        else MachineFx.purchase(plugin, p, pad, accent, "<#5CFF9D>+" + (after - before));
                    } else MachineFx.denied(plugin, p, pad);
                }
            }
        } else {
            switch (st) {
                case COLLECTOR -> {
                    plugin.actions().collect(p);
                    p.spawnParticle(Particle.HAPPY_VILLAGER, station(st).add(0, 1.5, 0), 15, 0.5, 0.6, 0.5, 0);
                }
                case ALTAR -> content.altarClick(p, s);
                case REACTOR -> plugin.actions().overclock(p);
            }
        }
        update(p);
        return true;
    }

    public boolean isHubEntity(Entity e) {
        if (genHitboxes.containsKey(e.getUniqueId()) || stationHitboxes.containsKey(e.getUniqueId()) || shared.contains(e)) return true;
        for (Terminal t : terminals) if (t.owns(e)) return true;
        if (deck != null && deck.owns(e)) return true;
        return false;
    }
}
