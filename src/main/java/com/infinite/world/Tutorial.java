package com.infinite.world;

import com.infinite.Infinite;
import com.infinite.engine.PlayerSession;
import com.infinite.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Guided first-session tutorial. Each step has a target in the hub (a machine, station or terminal) and an
 * objective. While a step is active the player sees: a boss bar with the objective and overall progress, a
 * floating marker over the target, a particle arrow in front of them pointing at it, a compass hint with the
 * distance in the action bar, and a detailed chat briefing when the step starts.
 *
 * Progress is stored in the player's settings under {@code tutorial} (step index, or "done").
 */
public final class Tutorial {

    /** target: "pad:N", "station:NAME" or "terminal:N" (resolved by the hub). */
    record Step(String title, String objective, String target, List<String> briefing, Predicate<PlayerSession> done) {}

    private static final String KEY = "tutorial";
    private static final String H = "<#FFD98A>", T = "<#C9D2E3>", D = "<#7A8499>", G = "<#7FE8B6>";

    private final Infinite plugin;
    private final Function<String, Location> resolve;
    private final List<Step> steps;
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, TextDisplay> markers = new HashMap<>();
    private final Map<UUID, ItemDisplay> arrows = new HashMap<>();
    private final Map<UUID, Integer> shownStep = new HashMap<>();
    private int tick;

    Tutorial(Infinite plugin, Function<String, Location> resolve) {
        this.plugin = plugin;
        this.resolve = resolve;
        this.steps = List.of(
                new Step("Welcome to INFINITE", "Walk to the Basic Generator", "pad:0", List.of(
                        "You run a power empire. <white>Generators</white> make cash every",
                        "second, and cash buys more generators. That's the whole loop.",
                        "Follow the " + H + "glowing arrow</#FFD98A> to your first machine."),
                        s -> false /* completed by proximity, see tick() */),
                new Step("Collect your cash", "Click the Collector to bank your income", "station:COLLECTOR", List.of(
                        "You already own one Basic Generator: it has been making cash",
                        "since you joined. Income piles up in the <white>Collector</white>, not your wallet.",
                        "Click it to move the stored cash into your balance."),
                        s -> s.data.counterLong(com.infinite.data.PlayerData.C_COLLECTS) >= 1),
                new Step("Buy a generator", "Buy a second Basic Generator ($10)", "pad:0", List.of(
                        "<white>Click</white> a machine to buy it. The hologram above it shows",
                        "the price, your income and its level. Not enough cash yet?",
                        "Wait a few seconds and collect again at the Collector."),
                        s -> s.data.owned("basic") >= 2),
                new Step("Grow the line", "Own 10 Basic Generators", "pad:0", List.of(
                        "Keep buying Basic Generators, collecting at the Collector",
                        "whenever you run out of cash. Every <white>25</white> of the same machine",
                        "<white>doubles</white> its output and upgrades the model you see."),
                        s -> s.data.owned("basic") >= 10),
                new Step("The Upgrade Forge", "Buy Power Grid at the Upgrade Forge", "terminal:0", List.of(
                        "The <white>Upgrade Forge</white> on the west wall sells permanent boosts.",
                        "<white>Left-click</white> a line to read what it does in the side panel,",
                        "<white>right-click</white> it to buy. Get " + G + "Power Grid</#7FE8B6>: +50% to everything."),
                        s -> s.data.level("power_grid") >= 1),
                new Step("A new machine", "Buy a Steam Generator", "pad:1", List.of(
                        "Earning <white>$100</white> in total unlocks the <white>Steam Generator</white>.",
                        "It costs more but produces 15x as much as a Basic one.",
                        "New machines are always worth buying as soon as you can."),
                        s -> s.data.owned("steam") >= 1),
                new Step("Buy in bulk", "Sneak + right-click a machine to switch to x10", "pad:1", List.of(
                        "<white>Sneak + right-click</white> any machine to change the buy amount:",
                        "x1 → x10 → x100 → MAX. x100 and MAX are unlocked in the",
                        "Upgrade Forge (Economy tab). <white>Sneak + left-click</white> always buys x1."),
                        s -> !"1".equals(s.buyMode)),
                new Step("First milestone", "Own 25 Basic Generators", "pad:0", List.of(
                        "Reach <white>25</white> Basic Generators to hit the first milestone:",
                        "its output doubles and the machine grows a new section.",
                        "The bar on the hologram shows how close the next one is."),
                        s -> s.data.owned("basic") >= 25),
                new Step("Machine upgrades", "Buy Copper Coils at the Upgrade Forge", "terminal:0", List.of(
                        "Each machine has its own upgrade that <white>triples</white> its output.",
                        "Buy " + G + "Copper Coils</#7FE8B6> for your Basic Generators.",
                        "Every upgrade has a fixed number of levels, shown as dots."),
                        s -> s.data.level("basic_coils") >= 1),
                new Step("Go nuclear", "Switch back to x1 and buy a Nuclear Generator", "pad:2", List.of(
                        "Earn <white>$5,000</white> in total to unlock the <white>Nuclear Generator</white>.",
                        "It's expensive: <white>sneak + right-click</white> it until the hologram says",
                        "<white>Buy x1</white> (or <white>sneak + left-click</white> to buy just one)."),
                        s -> s.data.owned("nuclear") >= 1),
                new Step("The road ahead", "Visit the Ascension Core", "terminal:2", List.of(
                        "Once you've earned <white>$10B</white>, you can <white>Prestige</white> at the Ascension Core:",
                        "reset your cash and machines for " + H + "Energy Cores</#FFD98A>, which boost",
                        "income forever. Each reset makes the next run much faster."),
                        s -> false /* proximity */));
    }

    // ================================================================== state

    private int step(PlayerSession s) {
        String v = s.data.settingOr(KEY, "0");
        if (v.equals("done")) return -1;
        try { return Math.max(0, Math.min(steps.size(), Integer.parseInt(v))); } catch (NumberFormatException e) { return 0; }
    }

    /** The upgrade the current step asks for, or null. While the tutorial runs, boards show only this one. */
    public String focusUpgrade(PlayerSession s) {
        int i = step(s);
        if (i < 0 || i >= steps.size()) return null;
        String o = steps.get(i).objective();
        if (o.contains("Power Grid")) return "power_grid";
        if (o.contains("Copper Coils")) return "basic_coils";
        return "";
    }

    /** Current step index, or -1 when finished/skipped. */
    public int stepIndex(PlayerSession s) { int i = step(s); return i >= steps.size() ? -1 : i; }

    public int stepCount() { return steps.size(); }

    public boolean active(PlayerSession s) { int i = step(s); return i >= 0 && i < steps.size(); }

    public void skip(Player p) {
        PlayerSession s = plugin.players().get(p);
        if (s == null) return;
        s.data.setting(KEY, "done");
        clear(p);
        p.sendMessage(Text.mm(D + "Tutorial skipped. Restart it any time with <white>/infinite tutorial restart"));
    }

    public void restart(Player p) {
        PlayerSession s = plugin.players().get(p);
        if (s == null) return;
        s.data.setting(KEY, "0");
        shownStep.remove(p.getUniqueId());
    }

    /** Players who already prestiged never see the tutorial. */
    public void join(Player p) {
        PlayerSession s = plugin.players().get(p);
        if (s == null) return;
        if (s.data.settingOr(KEY, null) == null && s.data.counterLong("prestige_count") > 0) s.data.setting(KEY, "done");
        shownStep.remove(p.getUniqueId());
    }

    public void clear(Player p) {
        BossBar b = bars.remove(p.getUniqueId());
        if (b != null) p.hideBossBar(b);
        unguide(p);
        shownStep.remove(p.getUniqueId());
    }

    // ================================================================== tick (every 5 server ticks)

    public void tick(Player p) {
        PlayerSession s = plugin.players().get(p);
        if (s == null) return;
        int i = step(s);
        if (i < 0 || i >= steps.size()) { if (bars.containsKey(p.getUniqueId())) clear(p); return; }
        Step st = steps.get(i);
        Location target = resolve.apply(st.target());
        if (target == null || !target.getWorld().equals(p.getWorld())) return;

        Integer shown = shownStep.get(p.getUniqueId());
        if (shown == null || shown != i) { begin(p, i, st, target); shownStep.put(p.getUniqueId(), i); }

        double dist = horizontal(p.getLocation(), target);
        boolean proximityStep = i == 0 || i == steps.size() - 1;
        if ((proximityStep && dist < 4.5) || (!proximityStep && st.done().test(s))) { complete(p, s, i); return; }

        guide(p, target, st.target(), Text.strip(targetName(st.target())));
    }

    // ================================================================== guidance (also used by the goal tips)

    private final Map<UUID, String> markerKey = new HashMap<>();

    /**
     * Points the player at {@code target}: bouncing ▼ marker with {@code label} over it, a glowing arrow riding
     * the player while they are more than a few blocks away, and a compass + distance in the action bar.
     */
    public void guide(Player p, Location target, String targetKey, String label) {
        if (target == null || !target.getWorld().equals(p.getWorld())) return;
        String key = targetKey + "|" + label;
        TextDisplay m = markers.get(p.getUniqueId());
        if (m == null || !m.isValid() || !key.equals(markerKey.get(p.getUniqueId()))) {
            if (m != null) m.remove();
            m = Holo.text(target.getWorld(), target.clone().add(0, markerHeight(targetKey), 0), false, false, 1.0f);
            m.text(Text.mm(H + "<bold>▼</bold>\n" + T + Text.escape(label)));
            m.setBackgroundColor(Color.fromARGB(110, 8, 10, 18));
            m.setTeleportDuration(4);
            m.setBillboard(Display.Billboard.CENTER);
            m.setAlignment(TextDisplay.TextAlignment.CENTER);
            p.showEntity(plugin, m);
            markers.put(p.getUniqueId(), m);
            markerKey.put(p.getUniqueId(), key);
        }
        tick++;
        m.teleport(target.clone().add(0, markerHeight(targetKey) + ((tick / 4) % 2 == 0 ? 0.25 : 0), 0));
        double dist = horizontal(p.getLocation(), target);
        if (dist <= 3.5) hideArrow(p);
        else {
            arrow(p, target);
            if (tick % 2 == 0) p.sendActionBar(Text.mm(H + compass(p, target) + " " + T + Text.escape(label) + D + " · " + (int) Math.round(dist) + "m"));
        }
    }

    /** Removes the marker and arrow (used when there is nothing to point at). */
    public void unguide(Player p) {
        TextDisplay m = markers.remove(p.getUniqueId());
        if (m != null) m.remove();
        markerKey.remove(p.getUniqueId());
        hideArrow(p);
    }

    private static double markerHeight(String target) {
        return target.startsWith("terminal:") ? 5.6 : target.startsWith("station:") ? 4.0 : 5.4;
    }

    private void begin(Player p, int i, Step st, Location target) {
        // boss bar
        BossBar bar = bars.computeIfAbsent(p.getUniqueId(), k -> {
            BossBar b = BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 0, BossBar.Color.YELLOW, BossBar.Overlay.NOTCHED_10);
            p.showBossBar(b);
            return b;
        });
        bar.name(Text.mm(H + "<bold>TUTORIAL " + (i + 1) + "/" + steps.size() + "</bold> " + D + "· " + T + st.objective()));
        bar.progress(Math.min(1f, i / (float) steps.size()));
        // briefing
        p.sendMessage(Text.mm(""));
        p.sendMessage(Text.mm(D + "━━━━━━━━ " + H + "<bold>TUTORIAL</bold> " + D + "· Step " + (i + 1) + " of " + steps.size() + " ━━━━━━━━"));
        p.sendMessage(Text.mm(" " + H + "<bold>" + st.title()));
        for (String l : st.briefing()) p.sendMessage(Text.mm(" " + T + l));
        p.sendMessage(Text.mm(" " + G + "➜ Objective: <white>" + st.objective()));
        p.sendMessage(Text.mm(D + " Follow the glowing arrow · /infinite tutorial skip"));
        p.showTitle(Title.title(Text.mm(H + st.title()), Text.mm(T + st.objective()),
                Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(2200), Duration.ofMillis(500))));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.4f);
    }

    private void complete(Player p, PlayerSession s, int i) {
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f);
        p.spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 15, 0.5, 0.6, 0.5, 0);
        if (i + 1 >= steps.size()) {
            s.data.setting(KEY, "done");
            clear(p);
            p.showTitle(Title.title(Text.mm(G + "<bold>Tutorial complete!"), Text.mm(T + "The empire is yours. Follow the Next Goal bar."),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(3000), Duration.ofMillis(700))));
            p.sendMessage(Text.mm(G + "✔ Tutorial complete! " + T + "The boss bar now shows your next goal."));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
            p.spawnParticle(Particle.FIREWORK, p.getLocation().add(0, 2, 0), 60, 0.6, 0.8, 0.6, 0.12);
        } else {
            s.data.setting(KEY, Integer.toString(i + 1));
            p.sendMessage(Text.mm(G + "✔ " + T + steps.get(i).objective()));
        }
    }

    // ================================================================== guidance

    private String targetName(String target) {
        String[] t = target.split(":", 2);
        return switch (t[0]) {
            case "pad" -> {
                var gens = plugin.engine().content().generators;
                int n = Integer.parseInt(t[1]);
                yield n < gens.size() ? gens.get(n).name() : "Machine";
            }
            case "station" -> switch (t[1]) {
                case "COLLECTOR" -> "Collector";
                case "ALTAR" -> "Prestige Altar";
                default -> "Reactor";
            };
            default -> switch (t[1]) {
                case "0" -> "Upgrade Forge";
                case "1" -> "Research Lab";
                case "2" -> "Ascension Core";
                default -> "Control Room";
            };
        };
    }

    private static double horizontal(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * A spectral-arrow item floating in front of the player at chest height, lying flat and turned to point at
     * the target. The item sprite points up-right, so it is turned -45° to point along +x, laid flat, then yawed.
     */
    private void arrow(Player p, Location target) {
        Vector dir = target.toVector().subtract(p.getLocation().toVector()).setY(0);
        if (dir.lengthSquared() < 0.01) return;
        dir.normalize();
        ItemDisplay a = arrows.get(p.getUniqueId());
        if (a == null || !a.isValid() || !p.getPassengers().contains(a)) {
            if (a != null) a.remove();
            // the arrow RIDES the player: the client moves it with them, so it never lags or snaps back
            a = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, d -> {
                d.setItemStack(new ItemStack(Material.SPECTRAL_ARROW));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                d.setPersistent(false);
                d.setVisibleByDefault(false);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setGlowing(true);
                d.setGlowColorOverride(Color.fromRGB(255, 217, 138));
            });
            p.showEntity(plugin, a);
            p.addPassenger(a);
            arrows.put(p.getUniqueId(), a);
        }
        // FIXED item transform turns items 180° (like an item frame), which mirrors the sprite: add π back.
        // tutorial.arrow-yaw-offset (degrees) in config.yml allows fine-tuning in game without a rebuild.
        float theta = (float) (Math.atan2(-dir.getZ(), dir.getX()) + Math.PI
                + Math.toRadians(plugin.getConfig().getDouble("tutorial.arrow-yaw-offset", 0)));
        Quaternionf rot = new Quaternionf().rotateY(theta).rotateX((float) -Math.PI / 2).rotateZ((float) -Math.PI / 4);
        // offset from the mount point (top of the head) to chest height, 1.8 blocks toward the target
        Vector3f off = new Vector3f((float) dir.getX() * 1.8f, -0.85f, (float) dir.getZ() * 1.8f);
        // A passenger display is drawn in its vehicle's frame (it turns with the player's body), so convert
        // the world-space offset and rotation into that frame, or the arrow ends up pointing backwards.
        // tutorial.arrow-follow-body: set to false if the arrow drifts when you turn (client not rotating passengers)
        boolean follow = plugin.getConfig().getBoolean("tutorial.arrow-follow-body", true);
        Quaternionf toLocal = new Quaternionf().rotateY(follow ? (float) Math.toRadians(p.getBodyYaw()) : 0f);
        toLocal.transform(off);
        Quaternionf localRot = new Quaternionf(toLocal).mul(rot);
        a.setInterpolationDelay(0);
        a.setInterpolationDuration(3);
        a.setTransformation(new Transformation(off, localRot, new Vector3f(0.9f, 0.9f, 0.9f), new Quaternionf()));
    }

    private void hideArrow(Player p) {
        ItemDisplay a = arrows.remove(p.getUniqueId());
        if (a != null) a.remove();
    }

    /** Eight-way arrow relative to where the player is looking. */
    private static String compass(Player p, Location target) {
        Location l = p.getLocation();
        double ang = Math.toDegrees(Math.atan2(-(target.getX() - l.getX()), target.getZ() - l.getZ()));
        double rel = ((ang - l.getYaw()) % 360 + 540) % 360 - 180;   // -180..180, 0 = straight ahead
        String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
        int idx = (int) Math.round(rel / 45.0);
        return arrows[((idx % 8) + 8) % 8];
    }
}
