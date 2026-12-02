package com.infinite;

import com.infinite.command.InfiniteCommand;
import com.infinite.config.GameContent;
import com.infinite.data.DataExecutor;
import com.infinite.data.Database;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.hud.HudService;
import com.infinite.listener.PlayerListener;
import com.infinite.model.AchievementDef;
import com.infinite.service.ActionService;
import com.infinite.service.AutomationService;
import com.infinite.service.LeaderboardService;
import com.infinite.service.PlayerManager;
import com.infinite.util.NumberFormatter;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * INFINITE — incremental generator game for Paper.
 * <p>
 * Architecture: {@link GameEngine} holds all rules (pure Java, unit-tested); services adapt it to Bukkit.
 * One repeating task drives production, automation, achievements, HUD and live menus for every player.
 */
public final class Infinite extends JavaPlugin {
    public record Theme(Material filler, Material accent, String purchaseSound, String errorSound) {}

    private GameEngine engine;
    private Database database;
    private DataExecutor executor;
    private PlayerManager players;
    private ActionService actions;
    private AutomationService automation;
    private LeaderboardService leaderboards;
    private HudService hud;
    private com.infinite.world.HubService hub;
    private PlayerListener playerListener;
    private Theme theme;
    private final List<BukkitTask> tasks = new ArrayList<>();
    private long lastTick;
    private long lastAutosave;
    private int hudCounter;

    /** Bump when the bundled balance changes so existing servers receive it (old files are backed up). */
    private static final int CONTENT_VERSION = 13;
    private static final List<String> BALANCE_FILES = List.of("generators.yml", "upgrades.yml", "prestige.yml", "research.yml", "specializations.yml", "network.yml", "laboratory.yml", "dimensions.yml");

    /**
     * Server copies of the YAML files are never overwritten by a new jar, so balance changes would never
     * arrive. When the bundled content version is newer than the server's, back up and replace the balance
     * files and update the balance keys in config.yml (server settings there are left alone).
     */
    private void upgradeContent() {
        File marker = new File(getDataFolder(), ".content-version");
        int have = 0;
        try { if (marker.exists()) have = Integer.parseInt(java.nio.file.Files.readString(marker.toPath()).trim()); }
        catch (Exception ignored) { /* treat as 0 */ }
        if (have >= CONTENT_VERSION) return;
        File backups = new File(getDataFolder(), "backups");
        backups.mkdirs();
        for (String f : BALANCE_FILES) {
            File cur = new File(getDataFolder(), f);
            try {
                if (cur.exists()) java.nio.file.Files.copy(cur.toPath(), new File(backups, f.replace(".yml", "") + ".v" + have + ".yml").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                saveResource(f, true);
            } catch (Exception e) { getLogger().warning("Could not update " + f + ": " + e.getMessage()); }
        }
        try {
            File cfgFile = new File(getDataFolder(), "config.yml");
            var cfg = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(cfgFile);
            java.nio.file.Files.copy(cfgFile.toPath(), new File(backups, "config.v" + have + ".yml").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            List<String> oldHud = List.of("<dark_gray>――――――――――――――", "<gray>Cash <#5CFF9D><cash>", "<gray>Income <#5CFF9D><income>/s",
                    "<gray>Stored <white><stored></white><dark_gray>/<storage>", "<gray>Generators <white><generators>", " ",
                    "<gray>Energy Cores <#4FD8FF><cores>", "<gray>Quantum Shards <#FF6BE6><shards>", "<gray>Cosmic Essence <#FFD45C><essence>",
                    " ", "<gray>Layer <layer>", "<event>", "<dark_gray>――――――――――――――");
            if (cfg.getStringList("hud.lines").equals(oldHud)) {   // untouched default → new layout with the V2 systems
                var in = getResource("config.yml");
                if (in != null) cfg.set("hud.lines", YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)).getStringList("hud.lines"));
            }
            cfg.set("game.core-bonus-percent", 2);
            cfg.set("game.core-bonus-exponent", 0.5);
            cfg.save(cfgFile);
            java.nio.file.Files.writeString(marker.toPath(), String.valueOf(CONTENT_VERSION));
            getLogger().info("Updated balance files to content version " + CONTENT_VERSION + " (old files saved in backups/).");
        } catch (Exception e) { getLogger().warning("Could not update config.yml balance keys: " + e.getMessage()); }
    }

    @Override
    public void onEnable() {
        long start = System.currentTimeMillis();
        for (String f : GameContent.FILES) if (!new File(getDataFolder(), f).exists()) saveResource(f, false);
        upgradeContent();
        reloadConfig();
        GameContent content;
        try {
            content = loadContent();
        } catch (GameContent.ContentException e) {
            getLogger().severe(e.getMessage());
            getLogger().severe("INFINITE disabled: fix the configuration errors above.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        applyConfig(getConfig());
        engine = new GameEngine(content, System::currentTimeMillis);

        executor = new DataExecutor();
        try {
            database = openDatabase(getConfig());
            database.migrate();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "INFINITE disabled: could not open the database", e);
            executor.close();
            executor = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        players = new PlayerManager(this);
        actions = new ActionService(this);
        automation = new AutomationService(this);
        leaderboards = new LeaderboardService(this, getConfig().getInt("leaderboards.refresh-seconds", 60), getConfig().getInt("leaderboards.size", 10));
        hud = new HudService(this);
        configureHud();

        hub = new com.infinite.world.HubService(this);
        hub.enable();
        getServer().getPluginManager().registerEvents(new com.infinite.world.HubListener(this), this);

        playerListener = new PlayerListener(this);
        getServer().getPluginManager().registerEvents(playerListener, this);

        InfiniteCommand cmd = new InfiniteCommand(this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("infinite", "INFINITE commands", List.of("inf"), cmd));

        startTasks();
        // players already online (e.g. /reload): load synchronously-safe via async then attach
        for (Player p : getServer().getOnlinePlayers()) {
            // preload blocks on the IO executor, so it must run on a separate async thread
            getServer().getScheduler().runTaskAsynchronously(this, () -> {
                boolean ok = players.preload(p.getUniqueId(), p.getName());
                getServer().getScheduler().runTask(this, () -> {
                    if (ok && p.isOnline() && players.get(p) == null) {
                        players.attach(p);
                        engine.computeOffline(players.get(p));
                        hud.create(p);
                        if (hub.enabled()) { p.teleport(hub.spawn()); hub.addPlayer(p); }
                    }
                });
            });
        }
        getLogger().info("INFINITE enabled in " + (System.currentTimeMillis() - start) + "ms using " + database.dialect() + ".");
    }

    @Override
    public void onDisable() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        if (hud != null) hud.clear();
        if (hub != null) hub.disable();
        if (players != null) players.shutdown();
        if (executor != null) executor.close();
        if (database != null) database.close();
    }

    private Database openDatabase(FileConfiguration c) {
        String type = c.getString("database.type", "sqlite");
        String prefix = c.getString("database.table-prefix", "infinite_").replaceAll("[^A-Za-z0-9_]", "");
        if (type.equalsIgnoreCase("mysql")) {
            return new Database(Database.Dialect.MYSQL, Database.mysqlConfig(
                    c.getString("database.mysql.host", "localhost"), c.getInt("database.mysql.port", 3306),
                    c.getString("database.mysql.database", "infinite"), c.getString("database.mysql.username", "root"),
                    c.getString("database.mysql.password", ""), c.getInt("database.mysql.pool-size", 8),
                    c.getBoolean("database.mysql.ssl", false)), prefix, getLogger());
        }
        File file = new File(getDataFolder(), c.getString("database.sqlite-file", "infinite.db"));
        return new Database(Database.Dialect.SQLITE, Database.sqliteConfig(file), prefix, getLogger());
    }

    private GameContent loadContent() {
        return GameContent.load(name -> {
            File f = new File(getDataFolder(), name);
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            // fill in keys missing from older user files with bundled defaults
            var in = getResource(name);
            if (in != null) {
                YamlConfiguration def = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
                if (name.equals("config.yml") || name.equals("messages.yml")) y.setDefaults(def);
            }
            return y;
        }, getLogger());
    }

    private void applyConfig(FileConfiguration c) {
        NumberFormatter.configure(c.getStringList("format.suffixes"), c.getInt("format.decimals", 2),
                c.getDouble("format.suffix-threshold", 1e6), c.getBoolean("format.scientific", false));
        theme = new Theme(material(c.getString("gui.filler"), Material.BLACK_STAINED_GLASS_PANE),
                material(c.getString("gui.accent"), Material.CYAN_STAINED_GLASS_PANE),
                c.getString("gui.purchase-sound", ""), c.getString("gui.error-sound", ""));
    }

    private static Material material(String s, Material def) {
        Material m = s == null ? null : Material.matchMaterial(s);
        return m == null || !m.isItem() ? def : m;
    }

    private void configureHud() {
        hud.configure(getConfig().getBoolean("hud.enabled", true), getConfig().getString("hud.title", "INFINITE"),
                getConfig().getStringList("hud.lines"));
    }

    /** Reloads every YAML file. Returns null on success or the error text (old content stays active). */
    public String reloadContent() {
        reloadConfig();
        GameContent next;
        try {
            next = loadContent();
        } catch (GameContent.ContentException e) {
            getLogger().severe(e.getMessage());
            return String.join("\n", e.errors);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Reload failed", e);
            return e.toString();
        }
        applyConfig(getConfig());
        engine.content(next);
        automation.reload();
        for (PlayerSession s : players.all()) {
            engine.sanitize(s.data);
            s.invalidate();
            engine.refresh(s);
        }
        configureHud();
        for (Player p : getServer().getOnlinePlayers()) if (players.get(p) != null) hub.addPlayer(p);
        restartTasks();
        return null;
    }

    // ================================================================== scheduled work

    private void restartTasks() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        startTasks();
    }

    private void startTasks() {
        int interval = engine.content().settings.tickInterval();
        lastTick = System.currentTimeMillis();
        lastAutosave = lastTick;
        tasks.add(getServer().getScheduler().runTaskTimer(this, this::gameTick, interval, interval));
        int lbSeconds = Math.max(10, getConfig().getInt("leaderboards.refresh-seconds", 60));
        tasks.add(getServer().getScheduler().runTaskTimer(this, () -> hub.tickLeaderboard(lbSeconds), 20L, 20L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, hub::tickTutorial, 40L, 5L));
        // client-side machines can be lost on chunk resend; resend everyone's every 15s
        tasks.add(getServer().getScheduler().runTaskTimer(this, () -> {
            hub.animate();
        }, 40L, 40L));
    }

    /** The single game loop: production, automation, achievements, HUD, live menus, autosave. */
    private void gameTick() {
        long now = System.currentTimeMillis();
        double dt = Math.min(5.0, Math.max(0, (now - lastTick) / 1000.0)); // clamp lag spikes
        lastTick = now;
        double achInterval = getConfig().getDouble("game.achievement-check-seconds", 2);
        int hudEvery = Math.max(1, getConfig().getInt("hud.update-ticks", 20) / engine.content().settings.tickInterval());
        boolean hudDue = ++hudCounter >= hudEvery;
        if (hudDue) hudCounter = 0;
        for (Player p : getServer().getOnlinePlayers()) {
            PlayerSession s = players.get(p);
            if (s == null) continue;
            try {
                engine.tick(s, dt);
                automation.run(p, s);
                if (engine.achievementCheckDue(s, dt, achInterval)) {
                    List<AchievementDef> got = engine.checkAchievements(s);
                    if (got.size() == 1) {
                        AchievementDef a = got.getFirst();
                        p.sendMessage(engine.content().messages.get(a.milestone() ? "milestone" : "achievement",
                                "name", a.name(), "description", com.infinite.util.Text.escape(a.description())));
                    } else if (got.size() > 1) {
                        // several at once (e.g. after a big purchase): one compact line instead of a wall of text
                        StringBuilder names = new StringBuilder();
                        for (AchievementDef a : got) names.append(names.isEmpty() ? "" : "<gray>, ").append(a.name());
                        p.sendMessage(com.infinite.util.Text.mm("<#FFD45C><bold>✦ " + got.size() + " ACHIEVEMENTS</bold> " + names));
                    }
                    if (!got.isEmpty()) actions.sound(p, "minecraft:ui.toast.challenge_complete");
                }
                if (!s.storageWarned && !engine.autoCollectActive(s) && s.storageCap().signum() > 0
                        && s.data.uncollected().compareTo(s.storageCap()) >= 0) {
                    s.storageWarned = true;
                    actions.send(p, "storage-full");
                }
                if (hudDue) hud.update(p, false);
                if (hudDue) hub.update(p);
            } catch (Exception e) {
                getLogger().log(Level.SEVERE, "Error ticking " + p.getName(), e);
            }
        }
        long autosaveMs = Math.max(30, getConfig().getLong("database.autosave-seconds", 180)) * 1000;
        if (now - lastAutosave >= autosaveMs) {
            lastAutosave = now;
            players.saveDirty(false);
        }
    }

    // ================================================================== accessors

    public GameEngine engine() { return engine; }
    public Database database() { return database; }
    public DataExecutor executor() { return executor; }
    public PlayerManager players() { return players; }
    public ActionService actions() { return actions; }
    public AutomationService automation() { return automation; }
    public LeaderboardService leaderboards() { return leaderboards; }
    public HudService hud() { return hud; }
    public com.infinite.world.HubService hub() { return hub; }
    public Theme theme() { return theme; }
}
