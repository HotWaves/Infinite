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

    private static Part tier(int lv) { return Part.values()[Part.TIER1.ordinal() + lv - 1]; }

    /** One full model of generator {@code index} at tier {@code lv} (1..4). Sits on the base (y 0.54+). */
    private void signature(int index, int lv, Material core, Material accent) {
        Part t = tier(lv);
        float g = 1 + (lv - 1) * 0.18f;            // grows ~18% per tier
        b(t, Material.POLISHED_BLACKSTONE, 1.3f, 0.12f, 1.3f, 0, 0.54f, 0, false, 0);
        switch (index) {
            case 0 -> { // Basic: copper dynamo. More flywheels, then side coils, then a lightning mast.
                b(t, Material.COPPER_BLOCK, 0.8f * g, 0.6f * g, 0.8f * g, 0, 0.66f, 0, false, 0);
                for (int k = 0; k < lv; k++) ring(t, k % 2 == 0 ? Material.EXPOSED_COPPER : Material.CUT_COPPER, 0.55f * g, 0.8f + k * 0.22f, k % 2 == 0 ? 1 : -1);
                float top = 0.66f + 0.6f * g;
                b(t, Material.REDSTONE_LAMP, 0.3f * g, 0.3f * g, 0.3f * g, 0, top, 0, true, 0);
                if (lv >= 2) for (int sx = -1; sx <= 1; sx += 2) {
                    b(t, Material.CUT_COPPER, 0.3f, 0.5f + 0.15f * lv, 0.3f, sx * 0.85f, 0.66f, 0, false, 0);
                    b(t, Material.REDSTONE_BLOCK, 0.14f, 0.14f, 0.14f, sx * 0.85f, 1.16f + 0.15f * lv, 0, true, 0);
                }
                if (lv >= 3) b(t, Material.WEATHERED_COPPER, 0.5f, 0.5f, 0.5f, 0, top + 0.3f * g, 0, 45, false, 1);
                if (lv >= 4) {
                    b(t, Material.LIGHTNING_ROD, 0.4f, 1.2f, 0.4f, 0, top + 0.85f, 0, false, 0);
                    b(t, Material.REDSTONE_LAMP, 0.25f, 0.25f, 0.25f, 0, top + 2.05f, 0, true, 0);
                }
            }
            case 1 -> { // Steam: boiler. Chimneys multiply and rise; a pressure dome, then a smokestack crown.
                b(t, Material.IRON_BLOCK, 0.9f * g, 0.7f * g, 0.9f * g, 0, 0.66f, 0, false, 0);
                b(t, Material.BARREL, 0.7f * g, 0.35f, 0.7f * g, 0, 0.66f + 0.7f * g, 0, false, 0);
                int chimneys = Math.min(4, lv + 1);
                for (int k = 0; k < chimneys; k++) {
                    double a = Math.toRadians(45 + k * 360.0 / chimneys);
                    float x = (float) Math.cos(a) * 0.75f, z = (float) Math.sin(a) * 0.75f, h = 1.1f + 0.35f * lv;
                    b(t, Material.BRICKS, 0.28f, h, 0.28f, x, 0.66f, z, false, 0);
                    b(t, Material.CAMPFIRE, 0.32f, 0.28f, 0.32f, x, 0.66f + h, z, true, 0);
                }
                if (lv >= 3) b(t, Material.COPPER_BLOCK, 0.5f, 0.5f, 0.5f, 0, 1.0f + 0.7f * g, 0, 45, false, 0);
                if (lv >= 4) { b(t, Material.IRON_BARS, 0.9f, 0.6f, 0.9f, 0, 1.7f + 0.7f * g, 0, false, 0); b(t, Material.CAMPFIRE, 0.45f, 0.4f, 0.45f, 0, 2.3f + 0.7f * g, 0, true, 0); }
            }
            case 2 -> { // Nuclear: cooling tower gets taller, gains a second tower, then a containment dome.
                int seg = 3 + lv;
                for (int k = 0; k < seg; k++) {
                    float f = Math.abs(k - seg * 0.6f) / seg;
                    float w = (0.8f + f * 0.7f) * g * 0.85f;
                    b(t, Material.WHITE_CONCRETE, w, 0.3f, w, 0, 0.66f + k * 0.3f, 0, false, 0);
                }
                float top = 0.66f + seg * 0.3f;
                b(t, Material.YELLOW_CONCRETE, 1.0f * g * 0.85f, 0.06f, 1.0f * g * 0.85f, 0, 0.96f, 0, false, 0);
                b(t, Material.LIME_STAINED_GLASS, 0.75f * g, 0.04f, 0.75f * g, 0, top, 0, true, 0);
                b(t, Material.GLOWSTONE, 0.35f + 0.05f * lv, 0.35f + 0.05f * lv, 0.35f + 0.05f * lv, 0, top - 0.4f, 0, true, 1);
                if (lv >= 2) for (int k = 0; k < 2 + lv; k++) b(t, Material.LIGHT_GRAY_CONCRETE, 0.45f, 0.3f, 0.45f, 0.95f, 0.66f + k * 0.3f, -0.6f, false, 0);
                if (lv >= 4) b(t, Material.LIME_STAINED_GLASS, 0.9f, 0.9f, 0.9f, 0, top + 0.05f, 0, 45, true, -1);
            }
            case 3 -> { // Plasma: more and wider containment rings; a second core; then a pillar of plasma.
                b(t, Material.POLISHED_BASALT, 0.5f, 0.5f, 0.5f, 0, 0.66f, 0, false, 0);
                b(t, Material.MAGMA_BLOCK, 0.5f * g, 0.5f * g, 0.5f * g, 0, 1.3f, 0, 45, true, 1);
                for (int k = 0; k < lv + 1; k++)
                    ring(t, k % 2 == 0 ? Material.PINK_STAINED_GLASS : Material.MAGENTA_STAINED_GLASS, (0.55f + 0.12f * k) * g * 0.85f, 1.15f + k * 0.28f, k % 2 == 0 ? 1 : -1);
                if (lv >= 3) b(t, Material.MAGMA_BLOCK, 0.35f, 0.35f, 0.35f, 0, 2.1f + 0.1f * lv, 0, 45, true, -1);
                if (lv >= 4) b(t, Material.PINK_STAINED_GLASS, 0.25f, 1.4f, 0.25f, 0, 2.5f, 0, true, 0);
            }
            case 4 -> { // Antimatter: the cage gets taller and fills with more crystals.
                float h = 1.2f + 0.3f * lv;
                b(t, Material.OBSIDIAN, 1.0f * g * 0.9f, 0.2f, 1.0f * g * 0.9f, 0, 0.66f, 0, false, 0);
                for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2)
                    b(t, Material.END_ROD, 0.12f, h, 0.12f, sx * 0.45f * g, 0.86f, sz * 0.45f * g, true, 0);
                for (int k = 0; k < lv + 1; k++)
                    b(t, k % 2 == 0 ? Material.PURPLE_STAINED_GLASS : Material.WHITE_STAINED_GLASS, 0.4f, 0.4f, 0.4f, 0, 1.05f + k * (h - 0.4f) / (lv + 1), 0, 45, true, k % 2 == 0 ? 1 : -1);
                b(t, Material.OBSIDIAN, 1.0f * g * 0.9f, 0.2f, 1.0f * g * 0.9f, 0, 0.86f + h, 0, false, 0);
                if (lv >= 4) b(t, Material.END_ROD, 0.15f, 1.0f, 0.15f, 0, 1.06f + h, 0, true, 0);
            }
            case 5 -> { // Gravity Well: the mass grows, more shards orbit, then an event-horizon disc.
                b(t, Material.SCULK_CATALYST, 0.7f, 0.4f, 0.7f, 0, 0.66f, 0, false, 0);
                b(t, Material.BLACK_CONCRETE, 0.65f * g, 0.65f * g, 0.65f * g, 0, 1.2f, 0, 45, false, 1);
                b(t, Material.BLACK_STAINED_GLASS, 0.85f * g, 0.85f * g, 0.85f * g, 0, 1.1f, 0, false, 0);
                int shards = 2 + lv * 2;
                for (int k = 0; k < shards; k++) {
                    double a = Math.toRadians(k * 360.0 / shards);
                    float r = 0.75f + 0.08f * lv;
                    b(t, Material.CRYING_OBSIDIAN, 0.18f, 0.18f, 0.18f, (float) Math.cos(a) * r, 1.35f + (k % 2) * 0.35f, (float) Math.sin(a) * r, true, -1);
                }
                if (lv >= 3) ring(t, Material.PURPLE_STAINED_GLASS, 1.0f, 1.55f, 1);
                if (lv >= 4) b(t, Material.BLACK_STAINED_GLASS, 2.1f, 0.03f, 2.1f, 0, 1.55f, 0, 45, false, -1);
            }
            case 6 -> { // Stellar Forge: the sun grows and gains more Dyson rings, then solar flares.
                b(t, Material.GOLD_BLOCK, 0.6f, 0.3f, 0.6f, 0, 0.66f, 0, false, 0);
                b(t, Material.SHROOMLIGHT, 0.7f * g, 0.7f * g, 0.7f * g, 0, 1.25f, 0, 45, true, 1);
                for (int k = 0; k < lv; k++)
                    ring(t, k % 2 == 0 ? Material.GOLD_BLOCK : Material.YELLOW_STAINED_GLASS, (0.7f + 0.13f * k) * g * 0.85f, 1.3f + k * 0.18f, k % 2 == 0 ? -1 : 1);
                if (lv >= 4) for (int k = 0; k < 4; k++) {
                    double a = Math.toRadians(k * 90 + 45);
                    b(t, Material.ORANGE_STAINED_GLASS, 0.15f, 0.5f, 0.15f, (float) Math.cos(a) * 0.75f, 2.1f, (float) Math.sin(a) * 0.75f, true, 1);
                }
            }
            case 7 -> { // Void Engine: the monolith rises and splits; shards multiply into a halo.
                float h = 1.4f + 0.3f * lv;
                b(t, Material.CRYING_OBSIDIAN, 0.5f, h, 0.3f, 0, 0.66f, 0, true, 0);
                if (lv >= 2) for (int sx = -1; sx <= 1; sx += 2) b(t, Material.OBSIDIAN, 0.3f, h * 0.6f, 0.25f, sx * 0.55f, 0.66f, 0, false, 0);
                int shards = 2 + lv;
                for (int k = 0; k < shards; k++) {
                    double a = Math.toRadians(k * 360.0 / shards);
                    b(t, Material.AMETHYST_BLOCK, 0.16f, 0.3f, 0.16f, (float) Math.cos(a) * 0.8f, 1.1f + k * 0.18f, (float) Math.sin(a) * 0.8f, true, 1);
                }
                b(t, Material.BLACK_STAINED_GLASS, 0.8f * g, 0.04f, 0.8f * g, 0, 0.7f + h, 0, 45, false, 1);
            }
            case 8 -> { // Chrono Dynamo: the clock tower grows a storey per tier, then a spinning gear crown.
                float h = 1.2f + 0.35f * lv;
                b(t, Material.DARK_OAK_PLANKS, 0.8f, h, 0.6f, 0, 0.66f, 0, false, 0);
                float face = 0.66f + h - 0.5f;
                b(t, Material.YELLOW_STAINED_GLASS, 0.6f, 0.6f, 0.04f, 0, face - 0.3f, 0.31f, true, 0);
                b(t, Material.GOLD_BLOCK, 0.04f, 0.26f, 0.05f, 0, face, 0.33f, true, 0);
                b(t, Material.GOLD_BLOCK, 0.2f, 0.04f, 0.05f, 0.08f, face - 0.02f, 0.33f, true, 0);
                b(t, Material.IRON_CHAIN, 0.2f, 0.6f, 0.2f, 0, 0.9f, 0.4f, false, 0);
                b(t, Material.GOLD_BLOCK, 0.2f, 0.2f, 0.06f, 0, 0.8f, 0.42f, true, 0);
                b(t, Material.DARK_OAK_SLAB, 1.0f, 0.3f, 0.8f, 0, 0.66f + h, 0, false, 0);
                if (lv >= 2) for (int sx = -1; sx <= 1; sx += 2) b(t, Material.STRIPPED_DARK_OAK_LOG, 0.25f, h * 0.7f, 0.25f, sx * 0.6f, 0.66f, -0.2f, false, 0);
                if (lv >= 3) ring(t, Material.GOLD_BLOCK, 0.5f, 0.96f + h, 1);
                if (lv >= 4) b(t, Material.GOLD_BLOCK, 0.3f, 0.3f, 0.3f, 0, 1.2f + h, 0, 45, true, -1);
            }
            default -> { // Infinity Engine: more rainbow rings, a larger star, then an orbiting crown.
                b(t, Material.PRISMARINE_BRICKS, 0.6f, 0.3f, 0.6f, 0, 0.66f, 0, false, 0);
                b(t, Material.SEA_LANTERN, 0.5f * g, 0.5f * g, 0.5f * g, 0, 1.3f, 0, 45, true, 1);
                Material[] rainbow = {Material.LIGHT_BLUE_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS, Material.LIME_STAINED_GLASS, Material.YELLOW_STAINED_GLASS, Material.PINK_STAINED_GLASS};
                for (int k = 0; k < lv + 1; k++) ring(t, rainbow[k % rainbow.length], (0.85f - 0.1f * k) * g * 0.9f, 1.2f + k * 0.28f, k % 2 == 0 ? 1 : -1);
                b(t, core, 0.25f, 0.25f, 0.25f, 0, 1.6f + lv * 0.3f, 0, 45, true, -1);
                if (lv >= 4) for (int k = 0; k < 6; k++) {
                    double a = Math.toRadians(k * 60);
                    b(t, rainbow[k % rainbow.length], 0.16f, 0.16f, 0.16f, (float) Math.cos(a) * 1.05f, 2.4f, (float) Math.sin(a) * 1.05f, true, 1);
                }
            }
        }
    }

    private void ring(Part part, Material m, float r, float y, int spin) {
        float t = 0.09f;
        b(part, m, r * 2, t, t, 0, y, r, true, spin);
        b(part, m, r * 2, t, t, 0, y, -r, true, spin);
        b(part, m, t, t, r * 2, r, y, 0, true, spin);
        b(part, m, t, t, r * 2, -r, y, 0, true, spin);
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
    }
}
