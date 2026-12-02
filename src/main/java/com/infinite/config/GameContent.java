package com.infinite.config;

import com.infinite.model.AchievementDef;
import com.infinite.model.CosmicGeneratorDef;
import com.infinite.model.Currency;
import com.infinite.model.Effect;
import com.infinite.model.GeneratorDef;
import com.infinite.model.LayerDef;
import com.infinite.model.Requirement;
import com.infinite.model.UpgradeDef;
import com.infinite.util.BigMath;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Immutable snapshot of all game definitions parsed from YAML. A reload builds a new instance and swaps
 * it atomically, so running code never observes half-loaded content.
 */
public final class GameContent {
    public static final List<String> FILES = List.of(
            "config.yml", "generators.yml", "upgrades.yml", "prestige.yml", "research.yml",
            "automation.yml", "achievements.yml", "messages.yml", "specializations.yml", "network.yml", "laboratory.yml", "dimensions.yml");

    public final Settings settings;
    public final List<GeneratorDef> generators;
    public final Map<String, GeneratorDef> generatorById;
    public final List<CosmicGeneratorDef> cosmicGenerators;
    public final Map<String, UpgradeDef> upgradeById;
    public final Map<String, List<UpgradeDef>> trees;
    public final Map<String, ResearchBranch> researchBranches;
    public final List<LayerDef> layers;
    public final Map<String, LayerDef> layerById;
    public final List<AchievementDef> achievements;
    public final Map<String, AchievementDef> achievementById;
    public final Map<String, AutomationDef> automation;
    public final Messages messages;
    public final ResearchPoints researchPoints;
    public final double dimensionBaseExponent;
    public final Map<String, SpecPath> specPaths;
    public final SpecSettings specSettings;
    public final NetworkSettings network;
    public final List<Extractor> extractors;
    public final List<NetworkSystem> systems;
    public final LabSettings lab;
    public final DimensionSettings dimensions;
    public final List<HoldingBonus> holdingBonuses;
    public final List<ExperimentDef> experiments;
    public final Map<String, ExperimentDef> experimentById;

    public record LabSettings(Requirement unlock, List<String> resets) {
        public static final LabSettings NONE = new LabSettings(Requirement.parse("ascension_count >= 1"),
                List.of("cash", "uncollected", "generators", "tree:upgrades", "run", "overclock"));
    }

    /** A repeatable Quantum Laboratory experiment (laboratory.yml). */
    public record ExperimentDef(String id, String name, int difficulty, List<String> description, String icon, List<Effect> effects,
                                List<String> rulesText, String goalMetric, BigDecimal goalBase, double goalScale, double reward,
                                double rewardScale, List<String> onlyGenerators, boolean noCashUpgrades, boolean noNetwork,
                                Requirement unlock, int order) {}

    /** Production Network settings (network.yml). */
    public record NetworkSettings(Requirement unlock, double maxDivert, double divertStep, double cellBonus, double cellExponent, long autoTarget) {
        public static final NetworkSettings NONE = new NetworkSettings(Requirement.parse("prestige_count >= 2"), 0.5, 0.05, 0.05, 0.5, 200);
    }

    /** Turns diverted production of some generators into a raw resource. */
    public record Extractor(String id, Currency resource, List<String> generators, double perGenerator, String stat) {}

    /** A converter: each craft consumes inputs and makes outputs * efficiency. */
    public record NetworkSystem(String id, String name, List<String> description, String icon, Map<Currency, BigDecimal> inputs,
                                Map<Currency, BigDecimal> outputs, double speed, Requirement unlock, int order,
                                String group, double cap, String efficiencyFlag, double baseEfficiency,
                                List<String> synergy, double synergyBonus) {
        /** group: "network" (Production Network) or "dimension" (Dimensional Production). cap: max crafts/s (0 = none). */
        public boolean dimensional() { return "dimension".equals(group); }
    }

    /** Holding bonus: production stat x(1 + bonus * held^exponent). */
    public record HoldingBonus(Currency currency, String stat, double bonus, double exponent) {}

    public record DimensionSettings(Requirement unlock) {
        public static final DimensionSettings NONE = new DimensionSettings(Requirement.parse("singularity_count >= 1"));
    }

    /** A Generator Specialization path (see specializations.yml). */
    public record SpecPath(String id, String name, String color, String icon, List<String> description, String perk, int order) {}

    public record SpecSettings(Requirement unlock, double focusBonus, double offPathCost, double refocusRefund) {
        public static final SpecSettings NONE = new SpecSettings(Requirement.parse("prestige_count >= 1"), 0.5, 2.0, 0.75);
    }

    public record ResearchBranch(String id, String name, String color, String icon, String description, int order) {}

    public record ResearchPoints(Requirement unlock, double perLogIncome, double base) {}

    public record AutomationDef(String id, String name, List<String> description, String icon, List<Requirement> unlockAny,
                                int intervalTicks, Map<String, Object> options) {}

    public record Settings(
            long storageSeconds, double coreBonusPercent, String startingGenerator, long startingAmount,
            double overclockMultiplier, long overclockDurationSec, long overclockCooldownSec,
            Map<String, Requirement> bulkRequirements, long actionCooldownMs, int tickInterval,
            boolean offlineEnabled, double offlineCapHours, double offlineEfficiency, long offlineMinimumSeconds,
            long maxOwnedPerGenerator, double coreBonusExponent) {}

    private GameContent(Builder b) {
        settings = b.settings;
        generators = List.copyOf(b.generators);
        Map<String, GeneratorDef> gm = new LinkedHashMap<>();
        generators.forEach(g -> gm.put(g.id(), g));
        generatorById = Map.copyOf(gm);
        cosmicGenerators = List.copyOf(b.cosmic);
        upgradeById = Map.copyOf(b.upgrades);
        Map<String, List<UpgradeDef>> t = new LinkedHashMap<>();
        b.upgrades.values().stream().sorted(Comparator.comparingInt(UpgradeDef::order).thenComparing(UpgradeDef::id))
                .forEach(u -> t.computeIfAbsent(u.tree(), k -> new ArrayList<>()).add(u));
        t.replaceAll((k, v) -> List.copyOf(v));
        trees = Map.copyOf(t);
        researchBranches = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(b.branches));
        layers = List.copyOf(b.layers);
        Map<String, LayerDef> lm = new LinkedHashMap<>();
        layers.forEach(l -> lm.put(l.id(), l));
        layerById = Map.copyOf(lm);
        achievements = List.copyOf(b.achievements);
        Map<String, AchievementDef> am = new LinkedHashMap<>();
        achievements.forEach(a -> am.put(a.id(), a));
        achievementById = Map.copyOf(am);
        automation = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(b.automation));
        messages = b.messages;
        researchPoints = b.researchPoints;
        dimensionBaseExponent = b.dimensionExponent;
        specPaths = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(b.specPaths));
        specSettings = b.specSettings;
        network = b.network;
        extractors = List.copyOf(b.extractors);
        systems = List.copyOf(b.systems);
        lab = b.lab;
        dimensions = b.dimensions;
        holdingBonuses = List.copyOf(b.holdings);
        experiments = List.copyOf(b.experiments);
        Map<String, ExperimentDef> xm = new LinkedHashMap<>();
        experiments.forEach(x -> xm.put(x.id(), x));
        experimentById = java.util.Collections.unmodifiableMap(xm);
    }

    public List<UpgradeDef> tree(String id) { return trees.getOrDefault(id, List.of()); }

    public List<UpgradeDef> researchBranch(String branch) {
        return tree("research").stream().filter(u -> branch.equals(u.branch())).toList();
    }

    public LayerDef layer(String id) { return layerById.get(id); }

    // ------------------------------------------------------------------------------------ loading

    /** Parses every content file. Throws {@link ContentException} listing all problems found. */
    public static GameContent load(Function<String, YamlConfiguration> files, Logger log) {
        Builder b = new Builder();
        List<String> errors = new ArrayList<>();
        YamlConfiguration config = files.apply("config.yml");
        YamlConfiguration gens = files.apply("generators.yml");
        YamlConfiguration ups = files.apply("upgrades.yml");
        YamlConfiguration prestige = files.apply("prestige.yml");
        YamlConfiguration research = files.apply("research.yml");
        YamlConfiguration auto = files.apply("automation.yml");
        YamlConfiguration ach = files.apply("achievements.yml");
        YamlConfiguration msg = files.apply("messages.yml");
        YamlConfiguration spec = files.apply("specializations.yml");
        YamlConfiguration net = files.apply("network.yml");
        YamlConfiguration labY = files.apply("laboratory.yml");
        YamlConfiguration dimY = files.apply("dimensions.yml");

        b.settings = parseSettings(config, errors);
        b.messages = new Messages(msg);

        ConfigurationSection gs = gens.getConfigurationSection("generators");
        if (gs == null) errors.add("generators.yml: missing 'generators' section");
        else {
            int order = 0;
            for (String id : gs.getKeys(false)) {
                try { b.generators.add(parseGenerator(id, gs.getConfigurationSection(id), order++, b.settings)); }
                catch (Exception e) { errors.add("generators.yml/" + id + ": " + e.getMessage()); }
            }
        }
        ConfigurationSection cs = gens.getConfigurationSection("cosmic-generators");
        if (cs != null) for (String id : cs.getKeys(false)) {
            try {
                ConfigurationSection s = cs.getConfigurationSection(id);
                b.cosmic.add(new CosmicGeneratorDef(id, s.getString("name", id), s.getStringList("description"),
                        s.getString("icon", "END_CRYSTAL"), s.getInt("tier"), big(s, "base-cost"), big(s, "growth"),
                        big(s, "production"), Requirement.parse(s.getString("unlock", ""))));
            } catch (Exception e) { errors.add("generators.yml/cosmic-generators/" + id + ": " + e.getMessage()); }
        }
        b.cosmic.sort(Comparator.comparingInt(CosmicGeneratorDef::tier));
        b.dimensionExponent = gens.getDouble("dimension.base-exponent", 2.0);

        parseTree(ups.getConfigurationSection("upgrades"), "upgrades", Currency.CASH, b, errors, "upgrades.yml");
        parseTree(prestige.getConfigurationSection("energy-shop"), "prestige_shop", Currency.ENERGY_CORES, b, errors, "prestige.yml/energy-shop");
        parseTree(prestige.getConfigurationSection("quantum-upgrades"), "quantum", Currency.QUANTUM_SHARDS, b, errors, "prestige.yml/quantum-upgrades");
        parseTree(prestige.getConfigurationSection("reality-upgrades"), "reality", Currency.COSMIC_ESSENCE, b, errors, "prestige.yml/reality-upgrades");

        // generic layer shops: shops.<tree-id>: {currency, nodes: {...}} — any future layer can add one here
        ConfigurationSection shops = prestige.getConfigurationSection("shops");
        if (shops != null) for (String tree : shops.getKeys(false)) {
            ConfigurationSection sh = shops.getConfigurationSection(tree);
            try {
                parseTree(sh.getConfigurationSection("nodes"), tree, Currency.parse(sh.getString("currency", "ENERGY_CORES")), b, errors, "prestige.yml/shops/" + tree);
            } catch (Exception e) { errors.add("prestige.yml/shops/" + tree + ": " + e.getMessage()); }
        }

        ConfigurationSection ls = prestige.getConfigurationSection("layers");
        if (ls == null) errors.add("prestige.yml: missing 'layers'");
        else {
            int order = 0;
            for (String id : ls.getKeys(false)) {
                try {
                    ConfigurationSection s = ls.getConfigurationSection(id);
                    b.layers.add(new LayerDef(id, s.getString("name", id), s.getString("color", "<white>"),
                            s.getString("icon", "BEACON"), order++, Currency.parse(s.getString("currency", "ENERGY_CORES")),
                            req(s, "metric"), req(s, "claimed-counter"), s.getStringList("gain-counters"),
                            s.getDouble("coefficient", 1), big(s, "divisor"), s.getDouble("exponent", 0.5),
                            BigMath.parse(s.getString("minimum-reward", "1")), Requirement.parse(s.getString("unlock", "")),
                            s.getStringList("resets"), s.getStringList("keeps"), s.getStringList("description"),
                            s.getStringList("requires-layers"), s.getString("shop", ""), s.getString("shop-name", ""),
                            s.getStringList("unlocks")));
                } catch (Exception e) { errors.add("prestige.yml/layers/" + id + ": " + e.getMessage()); }
            }
        }

        for (LayerDef l : b.layers) {
            for (String pre : l.requiresLayers())
                if (b.layers.stream().noneMatch(o -> o.id().equals(pre))) errors.add("prestige.yml/layers/" + l.id() + ": unknown requires-layers '" + pre + "'");
            if (l.hasShop() && b.upgrades.values().stream().noneMatch(u -> u.tree().equals(l.shop())))
                errors.add("prestige.yml/layers/" + l.id() + ": shop '" + l.shop() + "' has no nodes");
        }

        ConfigurationSection rb = research.getConfigurationSection("branches");
        if (rb != null) {
            int order = 0;
            for (String id : rb.getKeys(false)) {
                ConfigurationSection s = rb.getConfigurationSection(id);
                b.branches.put(id, new ResearchBranch(id, s.getString("name", id), s.getString("color", "<white>"),
                        s.getString("icon", "BOOK"), s.getString("description", ""), order++));
            }
        }
        parseTree(research.getConfigurationSection("nodes"), "research", Currency.RESEARCH_POINTS, b, errors, "research.yml/nodes");
        b.researchPoints = new ResearchPoints(Requirement.parse(research.getString("points.unlock", "")),
                research.getDouble("points.per-log-income", 0.25), research.getDouble("points.base", 0.1));
        for (UpgradeDef u : b.upgrades.values()) {
            if (u.tree().equals("research") && (u.branch() == null || !b.branches.containsKey(u.branch())))
                errors.add("research.yml/nodes/" + u.id() + ": unknown branch '" + u.branch() + "'");
        }

        // ---- generator specializations
        if (spec != null) {
            b.specSettings = new SpecSettings(Requirement.parse(spec.getString("settings.unlock", "prestige_count >= 1")),
                    spec.getDouble("settings.focus-bonus", 0.5), spec.getDouble("settings.off-path-cost", 2.0),
                    Math.max(0, Math.min(1, spec.getDouble("settings.refocus-refund", 0.75))));
            ConfigurationSection ps = spec.getConfigurationSection("paths");
            int po = 0;
            if (ps != null) for (String id : ps.getKeys(false)) {
                ConfigurationSection s = ps.getConfigurationSection(id);
                b.specPaths.put(id, new SpecPath(id, s.getString("name", id), s.getString("color", "<white>"), s.getString("icon", "BOOK"),
                        s.getStringList("description"), s.getString("perk", ""), po++));
            }
            parseTree(spec.getConfigurationSection("nodes"), "specialization", Currency.ENERGY_CORES, b, errors, "specializations.yml/nodes");
            for (UpgradeDef u : b.upgrades.values())
                if (u.tree().equals("specialization") && (u.branch() == null || !b.specPaths.containsKey(u.branch())))
                    errors.add("specializations.yml/nodes/" + u.id() + ": unknown path '" + u.branch() + "'");
        }

        // ---- production network
        if (net != null) {
            b.network = new NetworkSettings(Requirement.parse(net.getString("settings.unlock", "prestige_count >= 2")),
                    Math.max(0, Math.min(0.95, net.getDouble("settings.max-divert", 0.5))), Math.max(0.01, net.getDouble("settings.divert-step", 0.05)),
                    net.getDouble("settings.cell-bonus", 0.05), net.getDouble("settings.cell-exponent", 0.5), net.getLong("settings.auto-target", 200));
            ConfigurationSection es = net.getConfigurationSection("extractors");
            if (es != null) for (String id : es.getKeys(false)) {
                try {
                    ConfigurationSection s = es.getConfigurationSection(id);
                    b.extractors.add(new Extractor(id, Currency.parse(s.getString("resource", "ORE")), s.getStringList("generators"),
                            s.getDouble("per-generator", 0.05), s.getString("stat", "network." + id)));
                } catch (Exception e) { errors.add("network.yml/extractors/" + id + ": " + e.getMessage()); }
            }
            parseSystems(net.getConfigurationSection("systems"), "network", b, errors, "network.yml/systems");
            parseTree(net.getConfigurationSection("upgrades"), "network", Currency.ALLOY, b, errors, "network.yml/upgrades");
        }

        // ---- quantum laboratory
        if (labY != null) {
            List<String> rs = labY.getStringList("settings.resets");
            b.lab = new LabSettings(Requirement.parse(labY.getString("settings.unlock", "ascension_count >= 1")),
                    rs.isEmpty() ? LabSettings.NONE.resets() : List.copyOf(rs));
            ConfigurationSection xs = labY.getConfigurationSection("experiments");
            int xo = 0;
            if (xs != null) for (String id : xs.getKeys(false)) {
                try {
                    ConfigurationSection s = xs.getConfigurationSection(id);
                    List<Effect> effects = new ArrayList<>();
                    for (String e : s.getStringList("effects")) effects.add(Effect.parse(e));
                    double scale = s.getDouble("goal-scale", 10);
                    if (scale < 1) throw new IllegalArgumentException("goal-scale must be >= 1");
                    b.experiments.add(new ExperimentDef(id, s.getString("name", id), s.getInt("difficulty", 1), s.getStringList("description"),
                            s.getString("icon", "BREWING_STAND"), List.copyOf(effects), s.getStringList("rules-text"), s.getString("goal", "run_earnings"),
                            big(s, "goal-base"), scale, s.getDouble("reward", 1), s.getDouble("reward-scale", 1.5),
                            s.getStringList("only-generators"), s.getBoolean("no-cash-upgrades", false), s.getBoolean("no-network", false),
                            Requirement.parse(s.getString("unlock", "")), xo++));
                } catch (Exception e) { errors.add("laboratory.yml/experiments/" + id + ": " + e.getMessage()); }
            }
            parseTree(labY.getConfigurationSection("research"), "lab", Currency.QUANTUM_PARTICLES, b, errors, "laboratory.yml/research");
        }

        // ---- dimensional production
        if (dimY != null) {
            b.dimensions = new DimensionSettings(Requirement.parse(dimY.getString("settings.unlock", "singularity_count >= 1")));
            parseSystems(dimY.getConfigurationSection("systems"), "dimension", b, errors, "dimensions.yml/systems");
            for (Map<?, ?> m : dimY.getMapList("holding-bonuses")) {
                try {
                    b.holdings.add(new HoldingBonus(Currency.parse(String.valueOf(m.get("currency"))), String.valueOf(m.get("stat")),
                            Double.parseDouble(String.valueOf(m.get("bonus"))), Double.parseDouble(String.valueOf(m.get("exponent")))));
                } catch (Exception e) { errors.add("dimensions.yml/holding-bonuses: " + e.getMessage()); }
            }
            parseTree(dimY.getConfigurationSection("research"), "dimension", Currency.COSMIC_ENERGY, b, errors, "dimensions.yml/research");
        }
        for (NetworkSystem sys : b.systems) for (String partner : sys.synergy())
            if (b.systems.stream().noneMatch(o -> o.id().equals(partner))) errors.add("systems/" + sys.id() + ": unknown synergy partner '" + partner + "'");

        ConfigurationSection as = auto.getConfigurationSection("automation");
        if (as != null) for (String id : as.getKeys(false)) {
            ConfigurationSection s = as.getConfigurationSection(id);
            try {
                List<Requirement> any = new ArrayList<>();
                for (String r : s.getStringList("unlock-any")) any.add(Requirement.parse(r));
                Map<String, Object> opts = new LinkedHashMap<>();
                ConfigurationSection o = s.getConfigurationSection("options");
                if (o != null) for (String k : o.getKeys(false)) opts.put(k, o.get(k));
                b.automation.put(id, new AutomationDef(id, s.getString("name", id), s.getStringList("description"),
                        s.getString("icon", "REDSTONE"), any, Math.max(1, s.getInt("interval-ticks", 20)), opts));
            } catch (Exception e) { errors.add("automation.yml/" + id + ": " + e.getMessage()); }
        }

        int order = 0;
        for (String sec : List.of("achievements", "milestones")) {
            ConfigurationSection s0 = ach.getConfigurationSection(sec);
            if (s0 == null) continue;
            for (String id : s0.getKeys(false)) {
                try {
                    ConfigurationSection s = s0.getConfigurationSection(id);
                    List<Effect> eff = new ArrayList<>();
                    for (String e : s.getStringList("reward.effects")) eff.add(Effect.parse(e));
                    b.achievements.add(new AchievementDef(id, s.getString("name", id), s.getString("description", ""),
                            s.getString("icon", "GOLD_INGOT"), sec.equals("milestones"), s.getBoolean("hidden", false),
                            Requirement.parse(s.getString("requirement")), BigMath.parse(s.getString("reward.cash", "0")),
                            s.getDouble("reward.income-seconds", 0), BigMath.parse(s.getString("reward.energy-cores", "0")),
                            eff, s.getString("reward.title", ""), order++));
                } catch (Exception e) { errors.add("achievements.yml/" + sec + "/" + id + ": " + e.getMessage()); }
            }
        }

        // cross-reference validation
        for (UpgradeDef u : b.upgrades.values()) {
            for (String pre : u.prerequisites().keySet())
                if (!b.upgrades.containsKey(pre)) errors.add("upgrade " + u.id() + ": unknown prerequisite '" + pre + "'");
        }
        if (b.settings != null && b.generators.stream().noneMatch(g -> g.id().equals(b.settings.startingGenerator())))
            errors.add("config.yml: starting generator '" + b.settings.startingGenerator() + "' does not exist");
        if (b.layers.isEmpty()) errors.add("prestige.yml: at least one layer is required");

        if (!errors.isEmpty()) throw new ContentException(errors);
        GameContent c = new GameContent(b);
        if (log != null) log.info("Loaded " + c.generators.size() + " generators, " + c.cosmicGenerators.size()
                + " cosmic generators, " + c.upgradeById.size() + " upgrades/research nodes, " + c.layers.size()
                + " layers, " + c.achievements.size() + " achievements/milestones");
        return c;
    }

    private static String req(ConfigurationSection s, String key) {
        String v = s.getString(key);
        if (v == null || v.isBlank()) throw new IllegalArgumentException("missing '" + key + "'");
        return v;
    }

    private static BigDecimal big(ConfigurationSection s, String key) {
        Object o = s.get(key);
        if (o == null) throw new IllegalArgumentException("missing '" + key + "'");
        return BigMath.parse(String.valueOf(o));
    }

    private static Settings parseSettings(YamlConfiguration c, List<String> errors) {
        Map<String, Requirement> bulk = new LinkedHashMap<>();
        ConfigurationSection bs = c.getConfigurationSection("game.bulk-requirements");
        if (bs != null) for (String k : bs.getKeys(false)) {
            try { bulk.put(k.toLowerCase(Locale.ROOT), Requirement.parse(bs.getString(k, ""))); }
            catch (Exception e) { errors.add("config.yml/game.bulk-requirements/" + k + ": " + e.getMessage()); }
        }
        return new Settings(
                c.getLong("game.storage-seconds", 120), c.getDouble("game.core-bonus-percent", 2),
                c.getString("game.starting-generator", "basic"), c.getLong("game.starting-generator-amount", 1),
                c.getDouble("game.overclock.multiplier", 3), c.getLong("game.overclock.duration-seconds", 60),
                c.getLong("game.overclock.cooldown-seconds", 900), bulk, c.getLong("game.action-cooldown-ms", 75),
                Math.max(1, c.getInt("game.tick-interval-ticks", 20)), c.getBoolean("offline.enabled", true),
                c.getDouble("offline.cap-hours", 8), c.getDouble("offline.efficiency", 0.5),
                c.getLong("offline.minimum-seconds", 60), c.getLong("game.max-owned-per-generator", 1_000_000),
                c.getDouble("game.core-bonus-exponent", 1));
    }

    private static GeneratorDef parseGenerator(String id, ConfigurationSection s, int order, Settings st) {
        long max = s.getLong("max-owned", 0);
        return new GeneratorDef(id, s.getString("name", id), s.getStringList("description"), s.getString("icon", "FURNACE"),
                order, big(s, "base-cost"), big(s, "growth"), big(s, "production"), s.getInt("milestone-every", 25),
                BigMath.parse(s.getString("milestone-multiplier", "2")),
                max <= 0 ? (st == null ? 1_000_000 : st.maxOwnedPerGenerator()) : max,
                Requirement.parse(s.getString("unlock", "")));
    }

    private static void parseSystems(ConfigurationSection sec, String group, Builder b, List<String> errors, String where) {
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            try {
                ConfigurationSection s = sec.getConfigurationSection(id);
                Map<Currency, BigDecimal> in = amounts(s.getConfigurationSection("inputs")), out = amounts(s.getConfigurationSection("outputs"));
                if (in.isEmpty() || out.isEmpty()) throw new IllegalArgumentException("inputs and outputs are required");
                if (s.getDouble("speed", 0) <= 0) throw new IllegalArgumentException("speed must be > 0");
                if (b.systems.stream().anyMatch(o -> o.id().equals(id))) throw new IllegalArgumentException("duplicate system id");
                b.systems.add(new NetworkSystem(id, s.getString("name", id), s.getStringList("description"), s.getString("icon", "FURNACE"),
                        in, out, s.getDouble("speed"), Requirement.parse(s.getString("unlock", "")), b.systems.size(), group,
                        Math.max(0, s.getDouble("cap", 0)), s.getString("efficiency-flag", ""), Math.max(0, Math.min(1, s.getDouble("base-efficiency", 1))),
                        List.copyOf(s.getStringList("synergy")), s.getDouble("synergy-bonus", 0)));
            } catch (Exception e) { errors.add(where + "/" + id + ": " + e.getMessage()); }
        }
    }

    private static Map<Currency, BigDecimal> amounts(ConfigurationSection sec) {
        Map<Currency, BigDecimal> m = new LinkedHashMap<>();
        if (sec != null) for (String k : sec.getKeys(false)) {
            BigDecimal v = BigMath.parse(sec.getString(k));
            if (v.signum() <= 0) throw new IllegalArgumentException(k + " amount must be > 0");
            m.put(Currency.parse(k), v);
        }
        return java.util.Collections.unmodifiableMap(m);
    }

    private static void parseTree(ConfigurationSection sec, String tree, Currency defCurrency, Builder b,
                                  List<String> errors, String where) {
        if (sec == null) return;
        int order = 0;
        for (String id : sec.getKeys(false)) {
            try {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (b.upgrades.containsKey(id)) throw new IllegalArgumentException("duplicate upgrade id");
                List<Effect> effects = new ArrayList<>();
                for (String e : s.getStringList("effects")) effects.add(Effect.parse(e));
                Map<String, Integer> pre = new LinkedHashMap<>();
                for (String p : s.getStringList("requires")) {
                    String[] parts = p.split(":");
                    pre.put(parts[0].trim(), parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 1);
                }
                b.upgrades.put(id, new UpgradeDef(id, tree, s.getString("branch"), s.getString("name", id),
                        s.getStringList("description"), s.getString("icon", "PAPER"), s.getString("category", "production"),
                        s.contains("currency") ? Currency.parse(s.getString("currency")) : defCurrency,
                        big(s, "cost"), BigMath.parse(s.getString("cost-growth", "1.5")),
                        UpgradeDef.CostMode.valueOf(s.getString("cost-mode", "EXPONENTIAL").toUpperCase(Locale.ROOT)),
                        s.getInt("max-level", 1), effects, pre, Requirement.parse(s.getString("unlock", "")),
                        s.getInt("order", order)));
                order++;
            } catch (Exception e) { errors.add(where + "/" + id + ": " + e.getMessage()); }
        }
    }

    private static final class Builder {
        Settings settings;
        Messages messages;
        final List<GeneratorDef> generators = new ArrayList<>();
        final List<CosmicGeneratorDef> cosmic = new ArrayList<>();
        final Map<String, UpgradeDef> upgrades = new LinkedHashMap<>();
        final Map<String, ResearchBranch> branches = new LinkedHashMap<>();
        final List<LayerDef> layers = new ArrayList<>();
        final List<AchievementDef> achievements = new ArrayList<>();
        final Map<String, AutomationDef> automation = new LinkedHashMap<>();
        ResearchPoints researchPoints;
        double dimensionExponent;
        final Map<String, SpecPath> specPaths = new LinkedHashMap<>();
        SpecSettings specSettings = SpecSettings.NONE;
        NetworkSettings network = NetworkSettings.NONE;
        final List<Extractor> extractors = new ArrayList<>();
        final List<NetworkSystem> systems = new ArrayList<>();
        LabSettings lab = LabSettings.NONE;
        DimensionSettings dimensions = DimensionSettings.NONE;
        final List<HoldingBonus> holdings = new ArrayList<>();
        final List<ExperimentDef> experiments = new ArrayList<>();
    }

    public static final class ContentException extends RuntimeException {
        public final List<String> errors;

        public ContentException(List<String> errors) {
            super("Invalid game content:\n - " + String.join("\n - ", errors));
            this.errors = List.copyOf(errors);
        }
    }
}
