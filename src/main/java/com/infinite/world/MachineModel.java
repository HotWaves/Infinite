package com.infinite.world;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A generator machine built from block displays. All parts are SHARED entities hidden by default; each
 * player is shown only the part groups matching their own progress on that generator, so the entity
 * count is constant no matter how many players are online.
 *
 * Layout (centre at pad floor): a stepped foundation, a reactor chamber (glass vessel + core), side tanks
 * and vents, then towers, a spinning gyroscope and finally a crystal crown with an energy beam.
 */
public final class MachineModel {
    public enum Part { LOCKED, BLUEPRINT, BASE, TIER1, TIER2, TIER3, TIER4 }

    private final Map<Part, List<BlockDisplay>> parts = new EnumMap<>(Part.class);
    private final List<BlockDisplay> spinCw = new ArrayList<>();
    private final List<BlockDisplay> spinCcw = new ArrayList<>();
    /** Specialization trims: path id → parts (shown per player for their focus). */
    private final Map<String, List<BlockDisplay>> focusParts = new java.util.HashMap<>();
    private final World w;
    private final Location c;

    public MachineModel(World w, Location c, Material core, Material accent, int index) {
        this.w = w;
        this.c = c;
        for (Part p : Part.values()) parts.put(p, new ArrayList<>());

        // ---------------------------------------------------------------- LOCKED: sealed crate with hazard bands
        b(Part.LOCKED, Material.POLISHED_DEEPSLATE, 1.5f, 1.2f, 1.5f, 0, 0, 0, false, 0);
        b(Part.LOCKED, Material.GRAY_CONCRETE, 1.56f, 0.12f, 1.56f, 0, 0.25f, 0, false, 0);
        b(Part.LOCKED, Material.GRAY_CONCRETE, 1.56f, 0.12f, 1.56f, 0, 0.85f, 0, false, 0);
        b(Part.LOCKED, Material.IRON_CHAIN, 0.12f, 1.25f, 1.6f, 0, 0, 0, false, 0);
        b(Part.LOCKED, Material.RED_STAINED_GLASS, 0.25f, 0.25f, 0.25f, 0, 1.25f, 0, true, 0);

        // ---------------------------------------------------------------- BLUEPRINT: holographic wireframe
        Material holo = Material.LIGHT_BLUE_STAINED_GLASS;
        b(Part.BLUEPRINT, holo, 2.8f, 0.03f, 2.8f, 0, 0.02f, 0, true, 0);
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            b(Part.BLUEPRINT, holo, 0.04f, 2.2f, 0.04f, sx * 1.0f, 0, sz * 1.0f, true, 0);
        }
        b(Part.BLUEPRINT, holo, 2.04f, 0.04f, 0.04f, 0, 2.2f, 1.0f, true, 0);
        b(Part.BLUEPRINT, holo, 2.04f, 0.04f, 0.04f, 0, 2.2f, -1.0f, true, 0);
        b(Part.BLUEPRINT, holo, 0.04f, 0.04f, 2.04f, 1.0f, 2.2f, 0, true, 0);
        b(Part.BLUEPRINT, holo, 0.04f, 0.04f, 2.04f, -1.0f, 2.2f, 0, true, 0);
        b(Part.BLUEPRINT, holo, 0.7f, 0.7f, 0.7f, 0, 0.8f, 0, 45, true, 1);

        // ---------------------------------------------------------------- BASE: stepped foundation
        b(Part.BASE, Material.POLISHED_BLACKSTONE, 2.9f, 0.18f, 2.9f, 0, 0, 0, false, 0);
        b(Part.BASE, accent, 3.0f, 0.04f, 3.0f, 0, 0.18f, 0, true, 0);
        b(Part.BASE, Material.POLISHED_DEEPSLATE, 2.3f, 0.2f, 2.3f, 0, 0.22f, 0, false, 0);
        b(Part.BASE, Material.SMOOTH_STONE, 1.7f, 0.12f, 1.7f, 0, 0.42f, 0, false, 0);
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            b(Part.BASE, Material.ANVIL, 0.4f, 0.3f, 0.4f, sx * 1.22f, 0.0f, sz * 1.22f, false, 0);   // feet
            b(Part.BASE, Material.SEA_LANTERN, 0.14f, 0.14f, 0.14f, sx * 1.22f, 0.3f, sz * 1.22f, true, 0);
        }
        // front control console (facing the player, +z side)
        b(Part.BASE, Material.POLISHED_BLACKSTONE_BRICKS, 0.8f, 0.55f, 0.25f, 0, 0.42f, 1.0f, false, 0);
        b(Part.BASE, Material.LIME_STAINED_GLASS, 0.6f, 0.25f, 0.02f, 0, 0.6f, 1.13f, true, 0);

        // ---------------------------------------------------------------- TIER1..4: the generator itself.
        // Each tier is a complete, bigger and more detailed version of this generator's own design; only the
        // current tier is shown, so levelling up visibly transforms the machine instead of adding a cage.
        for (int lv = 1; lv <= 4; lv++) signature(index, lv, core, accent);
    }

    /** Builds a trim (edge ring + spinning emblem over the console) for one specialization path. */
    public void addFocusTrim(String path, Material glass, Material emblem) {
        List<BlockDisplay> list = focusParts.computeIfAbsent(path, k -> new ArrayList<>());
        float r = 1.47f, t = 0.07f;
        list.addAll(Holo.blocks(w, c, glass, r * 2, t, t, 0, 0.19f, r, 0, false, true));
        list.addAll(Holo.blocks(w, c, glass, r * 2, t, t, 0, 0.19f, -r, 0, false, true));
        list.addAll(Holo.blocks(w, c, glass, t, t, r * 2, r, 0.19f, 0, 0, false, true));
        list.addAll(Holo.blocks(w, c, glass, t, t, r * 2, -r, 0.19f, 0, 0, false, true));
        BlockDisplay e = Holo.block(w, c, emblem, 0.22f, 0.22f, 0.22f, 0, 1.12f, 1.0f, 45, false, true);
        list.add(e);
        spinCw.add(e);
    }

    /** Shows the trim of {@code now} and hides the one of {@code before} (null = none). */
    public void applyFocus(Plugin plugin, Player p, String before, String now) {
        if (java.util.Objects.equals(before, now)) return;
        if (before != null) for (BlockDisplay d : focusParts.getOrDefault(before, List.of())) p.hideEntity(plugin, d);
        if (now != null) for (BlockDisplay d : focusParts.getOrDefault(now, List.of())) p.showEntity(plugin, d);
    }

    private static Part tier(int lv) { return Part.values()[Part.TIER1.ordinal() + lv - 1]; }

    // tier proportions: inner height, frame radius
    private static final float[] H = {1.0f, 1.35f, 1.7f, 2.05f};
    private static final float[] R = {0.5f, 0.6f, 0.7f, 0.8f};
    private static final float Y0 = 0.54f;   // top of the shared base

    /**
     * One full model of generator {@code index} at tier {@code lv} (1..4). Every generator shares one clean
     * chassis that is upgraded each tier (plinth → framed housing → side tanks + gyro ring → crown + beam),
     * with the generator's own centrepiece inside, scaled to the tier.
     */
    private void signature(int index, int lv, Material core, Material accent) {
        Part t = tier(lv);
        float h = H[lv - 1], r = R[lv - 1];
        float floor = Y0 + 0.12f, top = floor + h;
        Material dark = Material.POLISHED_BLACKSTONE, metal = Material.POLISHED_DEEPSLATE;

        // plinth with a glowing seam
        oct(t, dark, r + 0.2f, 0.12f, Y0, false, 0);
        oct(t, accent, r + 0.23f, 0.025f, Y0 + 0.1f, true, 0);

        // frame: 4 slim posts with light bands (tier 2+), top cap
        if (lv >= 2) {
            float p = r + 0.06f;
            for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
                b(t, metal, 0.12f, h, 0.12f, sx * p, floor, sz * p, false, 0);
                b(t, accent, 0.15f, 0.04f, 0.15f, sx * p, floor + h * 0.33f, sz * p, true, 0);
                b(t, accent, 0.15f, 0.04f, 0.15f, sx * p, floor + h * 0.66f, sz * p, true, 0);
            }
            oct(t, dark, r + 0.2f, 0.1f, top, false, 0);
            oct(t, accent, r + 0.23f, 0.025f, top - 0.02f, true, 0);
        }
        // side tanks + gyroscope ring (tier 3+)
        if (lv >= 3) {
            for (int sx = -1; sx <= 1; sx += 2) {
                float x = sx * (r + 0.42f);
                b(t, dark, 0.34f, 0.08f, 0.34f, x, floor - 0.12f, 0, false, 0);
                b(t, Material.GLASS, 0.28f, h * 0.55f, 0.28f, x, floor - 0.04f, 0, false, 0);
                b(t, accent, 0.2f, h * 0.45f, 0.2f, x, floor - 0.02f, 0, true, 0);
                b(t, dark, 0.34f, 0.08f, 0.34f, x, floor - 0.04f + h * 0.55f, 0, false, 0);
                b(t, metal, 0.24f, 0.08f, 0.08f, sx * (r + 0.2f), floor + h * 0.4f, 0, false, 0); // feed pipe
            }
            ring(t, accent, r + 0.18f, floor + h * 0.5f, -1);
        }
        // crown: tapered stack, floating gem, beam and halo (tier 4)
        if (lv >= 4) {
            oct(t, metal, r * 0.7f, 0.12f, top + 0.1f, false, 0);
            oct(t, dark, r * 0.45f, 0.12f, top + 0.22f, false, 0);
            b(t, core, 0.36f, 0.36f, 0.36f, 0, top + 0.6f, 0, 45, true, 1);
            b(t, Material.END_ROD, 0.08f, 0.9f, 0.08f, 0, top + 1.05f, 0, true, 0);
            ring(t, accent, r * 0.6f, top + 0.75f, 1);
        }

        // centrepiece (fits inside radius ~0.75r, from floor to top)
        float cr = r * 0.75f;
        switch (index) {
            case 0 -> { // Copper dynamo: octagonal drum + flywheels
                oct(t, Material.CUT_COPPER, cr, h * 0.7f, floor, false, 0);
                for (int k = 0; k < lv; k++) ring(t, Material.EXPOSED_COPPER, cr + 0.08f, floor + 0.15f + k * (h * 0.55f / lv), k % 2 == 0 ? 1 : -1);
                b(t, Material.REDSTONE_LAMP, cr * 0.8f, cr * 0.8f, cr * 0.8f, 0, floor + h * 0.72f, 0, true, 0);
            }
            case 1 -> { // Steam boiler: iron drum, rivet bands, chimneys through the cap
                oct(t, Material.IRON_BLOCK, cr, h * 0.8f, floor, false, 0);
                for (int k = 1; k <= 2; k++) oct(t, Material.POLISHED_DEEPSLATE, cr + 0.03f, 0.05f, floor + h * 0.8f * k / 3f, false, 0);
                b(t, Material.LIGHT_BLUE_STAINED_GLASS, 0.18f, 0.18f, 0.03f, 0, floor + h * 0.45f, cr + 0.02f, true, 0); // gauge
                int ch = Math.min(4, lv);
                for (int k = 0; k < ch; k++) {
                    double a = Math.toRadians(45 + k * 360.0 / Math.max(1, ch));
                    float x = ch == 1 ? 0 : (float) Math.cos(a) * cr * 0.55f, z = ch == 1 ? 0 : (float) Math.sin(a) * cr * 0.55f;
                    b(t, Material.BRICKS, 0.16f, h * 0.35f + 0.25f, 0.16f, x, floor + h * 0.8f, z, false, 0);
                    b(t, Material.CAMPFIRE, 0.2f, 0.16f, 0.2f, x, floor + h * 1.15f + 0.25f, z, true, 0);
                }
            }
            case 2 -> { // Nuclear: hyperboloid cooling tower, glowing core in the mouth
                int seg = 4 + lv;
                for (int k = 0; k < seg; k++) {
                    float f = (k - seg * 0.65f) / seg;
                    float w = cr * (0.75f + 1.2f * f * f);
                    oct(t, Material.WHITE_CONCRETE, w, h / seg, floor + k * h / seg, false, 0);
                }
                oct(t, Material.YELLOW_CONCRETE, cr * 1.05f, 0.04f, floor + h * 0.12f, false, 0);
                oct(t, Material.LIME_STAINED_GLASS, cr * 0.7f, 0.03f, top - 0.04f, true, 0);
                b(t, Material.GLOWSTONE, cr * 0.5f, cr * 0.5f, cr * 0.5f, 0, top - cr * 0.6f, 0, 45, true, 1);
            }
            case 3 -> { // Plasma: pedestal, magma core, nested glass rings
                oct(t, Material.POLISHED_BASALT, cr * 0.5f, h * 0.3f, floor, false, 0);
                b(t, Material.MAGMA_BLOCK, cr * 0.8f, cr * 0.8f, cr * 0.8f, 0, floor + h * 0.45f, 0, 45, true, 1);
                for (int k = 0; k < lv; k++) ring(t, k % 2 == 0 ? Material.PINK_STAINED_GLASS : Material.MAGENTA_STAINED_GLASS,
                        cr * (0.85f + 0.12f * k), floor + h * 0.55f + (k - lv / 2f) * 0.12f, k % 2 == 0 ? 1 : -1);
            }
            case 4 -> { // Antimatter: suspended crystal stack between emitter plates
                oct(t, Material.OBSIDIAN, cr, 0.1f, floor, false, 0);
                oct(t, Material.OBSIDIAN, cr, 0.1f, top - 0.12f, false, 0);
                for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2)
                    b(t, Material.END_ROD, 0.06f, h - 0.2f, 0.06f, sx * cr * 0.6f, floor + 0.1f, sz * cr * 0.6f, true, 0);
                int n = lv + 1;
                for (int k = 0; k < n; k++) b(t, k % 2 == 0 ? Material.PURPLE_STAINED_GLASS : Material.WHITE_STAINED_GLASS, cr * 0.55f, cr * 0.55f, cr * 0.55f,
                        0, floor + 0.15f + k * (h - 0.5f) / n, 0, 45, true, k % 2 == 0 ? 1 : -1);
            }
            case 5 -> { // Gravity well: dark sphere in a glass shell, orbiting shards
                oct(t, Material.SCULK_CATALYST, cr * 0.6f, 0.25f, floor, false, 0);
                b(t, Material.BLACK_CONCRETE, cr * 0.9f, cr * 0.9f, cr * 0.9f, 0, floor + h * 0.4f, 0, 45, false, 1);
                oct(t, Material.BLACK_STAINED_GLASS, cr * 0.95f, cr * 1.4f, floor + h * 0.4f - cr * 0.2f, false, 0);
                int n = 2 + lv * 2;
                for (int k = 0; k < n; k++) {
                    double a = Math.toRadians(k * 360.0 / n);
                    b(t, Material.CRYING_OBSIDIAN, 0.12f, 0.12f, 0.12f, (float) Math.cos(a) * (cr + 0.2f), floor + h * 0.55f + (k % 2) * 0.15f, (float) Math.sin(a) * (cr + 0.2f), true, -1);
                }
            }
            case 6 -> { // Stellar forge: a sun in golden Dyson rings
                oct(t, Material.GOLD_BLOCK, cr * 0.5f, 0.2f, floor, false, 0);
                b(t, Material.SHROOMLIGHT, cr, cr, cr, 0, floor + h * 0.35f, 0, 45, true, 1);
                for (int k = 0; k < lv; k++) ring(t, k % 2 == 0 ? Material.GOLD_BLOCK : Material.YELLOW_STAINED_GLASS, cr * (1.0f + 0.1f * k), floor + h * 0.55f + (k - lv / 2f) * 0.1f, k % 2 == 0 ? -1 : 1);
            }
            case 7 -> { // Void engine: monolith with flanking slabs and a shard halo
                b(t, Material.CRYING_OBSIDIAN, cr * 0.55f, h * 0.9f, cr * 0.35f, 0, floor, 0, true, 0);
                for (int sx = -1; sx <= 1; sx += 2) b(t, Material.OBSIDIAN, cr * 0.3f, h * 0.6f, cr * 0.3f, sx * cr * 0.65f, floor, 0, false, 0);
                int n = 3 + lv;
                for (int k = 0; k < n; k++) {
                    double a = Math.toRadians(k * 360.0 / n);
                    b(t, Material.AMETHYST_BLOCK, 0.1f, 0.2f, 0.1f, (float) Math.cos(a) * (cr + 0.1f), floor + h * 0.75f, (float) Math.sin(a) * (cr + 0.1f), true, 1);
                }
            }
            case 8 -> { // Chrono dynamo: clock column with a lit face and counter-rotating gears
                oct(t, Material.DARK_OAK_PLANKS, cr * 0.7f, h * 0.85f, floor, false, 0);
                b(t, Material.YELLOW_STAINED_GLASS, cr * 0.9f, cr * 0.9f, 0.03f, 0, floor + h * 0.45f, cr * 0.72f, true, 0);
                b(t, Material.GOLD_BLOCK, 0.03f, cr * 0.4f, 0.04f, 0, floor + h * 0.45f + cr * 0.45f, cr * 0.74f, true, 0);
                for (int k = 0; k < lv; k++) ring(t, Material.GOLD_BLOCK, cr * (0.85f + 0.1f * k), floor + h * (0.2f + 0.2f * k), k % 2 == 0 ? 1 : -1);
            }
            default -> { // Infinity engine: star core inside rainbow rings
                Material[] rainbow = {Material.LIGHT_BLUE_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS, Material.LIME_STAINED_GLASS, Material.YELLOW_STAINED_GLASS};
                oct(t, Material.PRISMARINE_BRICKS, cr * 0.5f, 0.2f, floor, false, 0);
                b(t, Material.SEA_LANTERN, cr * 0.75f, cr * 0.75f, cr * 0.75f, 0, floor + h * 0.4f, 0, 45, true, 1);
                for (int k = 0; k < lv; k++) ring(t, rainbow[k], cr * (1.0f - 0.08f * k), floor + h * (0.3f + 0.15f * k), k % 2 == 0 ? 1 : -1);
            }
        }
    }

    /** Octagonal prism (two boxes, one turned 45°) of radius {@code r}, height {@code h}, bottom at {@code y}. */
    private void oct(Part p, Material m, float r, float h, float y, boolean glow, int spin) {
        float side = r * 1.414f * 0.92f;
        // split tall prisms into near-cube segments so textures are not stretched
        int segs = Math.max(1, Math.round(h / Math.max(0.05f, side)));
        float sh = h / segs;
        for (int k = 0; k < segs; k++) {
            float yy = y + k * sh;
            b(p, m, side, sh, side, 0, yy, 0, glow, spin);
            // the turned box is a hair shorter so its top/bottom faces don't share a plane with the first (z-fighting)
            add(p, yawBox(m, side, sh - 0.006f, side, yy + 0.003f, glow), spin);
        }
    }

    private BlockDisplay yawBox(Material m, float sx, float sy, float sz, float y, boolean glow) {
        Location at = c.clone();
        at.setPitch(0);
        at.setYaw(0);
        return w.spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            org.joml.Quaternionf q = new org.joml.Quaternionf().rotateY((float) Math.PI / 4);
            org.joml.Vector3f half = q.transform(new org.joml.Vector3f(sx / 2f, 0, sz / 2f));
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(-half.x, y, -half.z), q, new org.joml.Vector3f(sx, sy, sz), new org.joml.Quaternionf()));
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setViewRange(1.2f);
            d.setShadowRadius(0);
            if (glow) d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(40);
        });
    }

    private void add(Part p, BlockDisplay d, int spin) {
        parts.get(p).add(d);
        if (spin > 0) spinCw.add(d);
        else if (spin < 0) spinCcw.add(d);
    }

    private void ring(Part part, Material m, float r, float y, int spin) {
        float t = 0.09f;
        b(part, m, r * 2, t, t, 0, y, r, true, spin);
        b(part, m, r * 2, t, t, 0, y, -r, true, spin);
        // cross bars slightly thinner and inset so the overlapping corners don't z-fight
        b(part, m, t * 0.92f, t * 0.92f, r * 2 - 0.01f, r, y + t * 0.04f, 0, true, spin);
        b(part, m, t * 0.92f, t * 0.92f, r * 2 - 0.01f, -r, y + t * 0.04f, 0, true, spin);
    }

    private void b(Part p, Material m, float sx, float sy, float sz, float ox, float y, float oz, boolean glow, int spin) {
        b(p, m, sx, sy, sz, ox, y, oz, 0, glow, spin);
    }

    private void b(Part p, Material m, float sx, float sy, float sz, float ox, float y, float oz, float tilt, boolean glow, int spin) {
        for (BlockDisplay d : Holo.blocks(w, c, m, sx, sy, sz, ox, y, oz, tilt, false, glow)) {
            parts.get(p).add(d);
            if (spin > 0) spinCw.add(d);
            else if (spin < 0) spinCcw.add(d);
        }
    }

    /** Which part groups a player sees: locked, blueprint, or base + up to {@code height} tiers. */
    public static Set<Part> visible(boolean unlocked, long owned, int height) {
        if (!unlocked) return EnumSet.of(Part.LOCKED);
        if (owned <= 0) return EnumSet.of(Part.BLUEPRINT);
        // only the CURRENT tier's model is shown: each tier is a full replacement, not an add-on
        return EnumSet.of(Part.BASE, tier(Math.max(1, Math.min(4, height))));
    }

    /** Applies only the difference between what the player saw before and should see now. */
    public void apply(Plugin plugin, Player p, Set<Part> before, Set<Part> now) {
        for (Part part : Part.values()) {
            boolean was = before != null && before.contains(part);
            boolean is = now.contains(part);
            if (was == is) continue;
            for (BlockDisplay d : parts.get(part)) {
                if (is) p.showEntity(plugin, d); else p.hideEntity(plugin, d);
            }
        }
    }

    public List<BlockDisplay> parts(Part p) { return parts.get(p); }

    public void animate() {
        for (Display d : spinCw) Holo.spin(d, 60);
        for (Display d : spinCcw) Holo.spin(d, -45);
    }

    public void remove() {
        for (List<BlockDisplay> l : parts.values()) l.forEach(Entity::remove);
        for (List<BlockDisplay> l : focusParts.values()) l.forEach(Entity::remove);
    }
}
