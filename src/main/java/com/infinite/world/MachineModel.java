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

    public MachineModel(World w, Location c, Material core, Material accent) {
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

        // ---------------------------------------------------------------- TIER1: reactor vessel
        b(Part.TIER1, Material.POLISHED_BLACKSTONE, 1.3f, 0.12f, 1.3f, 0, 0.54f, 0, false, 0);
        b(Part.TIER1, accent, 1.15f, 1.3f, 1.15f, 0, 0.66f, 0, true, -1);
        b(Part.TIER1, core, 0.62f, 0.62f, 0.62f, 0, 1.0f, 0, 45, true, 1);
        b(Part.TIER1, Material.POLISHED_BLACKSTONE, 1.3f, 0.12f, 1.3f, 0, 1.96f, 0, false, 0);
        b(Part.TIER1, Material.LIGHTNING_ROD, 0.3f, 0.45f, 0.3f, 0, 2.08f, 0, false, 0);
        // side tanks with coloured "fluid"
        for (int sx = -1; sx <= 1; sx += 2) {
            b(Part.TIER1, Material.GLASS, 0.42f, 0.9f, 0.42f, sx * 0.95f, 0.54f, -0.35f, false, 0);
            b(Part.TIER1, accent, 0.34f, 0.6f, 0.34f, sx * 0.95f, 0.58f, -0.35f, true, 0);
            b(Part.TIER1, Material.COPPER_BLOCK, 0.48f, 0.08f, 0.48f, sx * 0.95f, 1.44f, -0.35f, false, 0);
            b(Part.TIER1, Material.LIGHTNING_ROD, 0.2f, 0.5f, 0.2f, sx * 0.62f, 1.25f, -0.35f, 90, false, 0); // pipe into vessel
        }

        // ---------------------------------------------------------------- TIER2: towers + vents + cables
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            b(Part.TIER2, Material.POLISHED_BLACKSTONE_BRICKS, 0.24f, 2.2f, 0.24f, sx * 1.2f, 0.3f, sz * 1.2f, false, 0);
            b(Part.TIER2, accent, 0.28f, 0.06f, 0.28f, sx * 1.2f, 1.2f, sz * 1.2f, true, 0);
            b(Part.TIER2, Material.SEA_LANTERN, 0.32f, 0.32f, 0.32f, sx * 1.2f, 2.5f, sz * 1.2f, true, 0);
        }
        for (int sz = -1; sz <= 1; sz += 2)   // top braces
            b(Part.TIER2, Material.POLISHED_BLACKSTONE, 2.4f, 0.1f, 0.1f, 0, 2.45f, sz * 1.2f, false, 0);
        b(Part.TIER2, Material.IRON_TRAPDOOR, 0.9f, 0.4f, 0.05f, 0, 0.75f, -0.62f, false, 0);  // rear vent
        b(Part.TIER2, Material.REDSTONE_LAMP, 0.18f, 0.18f, 0.18f, 0.3f, 0.97f, 1.08f, true, 0); // console lamps
        b(Part.TIER2, Material.EMERALD_BLOCK, 0.18f, 0.18f, 0.18f, -0.3f, 0.97f, 1.08f, true, 0);

        // ---------------------------------------------------------------- TIER3: gyroscope rings
        ring(Part.TIER3, accent, 1.0f, 2.85f, -1);
        ring(Part.TIER3, core, 0.7f, 3.05f, 1);
        b(Part.TIER3, core, 0.32f, 0.32f, 0.32f, 0, 2.6f, 0, 45, true, 1);

        // ---------------------------------------------------------------- TIER4: crystal crown + beam
        b(Part.TIER4, core, 0.55f, 0.55f, 0.55f, 0, 3.55f, 0, 45, true, 1);
        b(Part.TIER4, Material.END_ROD, 0.1f, 1.6f, 0.1f, 0, 4.2f, 0, true, 0);
        b(Part.TIER4, Material.WHITE_STAINED_GLASS, 0.3f, 2.6f, 0.3f, 0, 3.4f, 0, true, 0);
        for (int k = 0; k < 4; k++) {
            double a = Math.toRadians(45 + k * 90);
            b(Part.TIER4, Material.AMETHYST_CLUSTER, 0.4f, 0.5f, 0.4f, (float) Math.cos(a) * 0.55f, 3.25f, (float) Math.sin(a) * 0.55f, true, -1);
        }
        b(Part.TIER4, accent, 1.6f, 0.04f, 1.6f, 0, 3.3f, 0, 45, true, 1);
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
        Set<Part> s = EnumSet.of(Part.BASE, Part.TIER1);
        if (height >= 2) s.add(Part.TIER2);
        if (height >= 3) s.add(Part.TIER3);
        if (height >= 4) s.add(Part.TIER4);
        return s;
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

    public void animate() {
        for (Display d : spinCw) Holo.spin(d, 60);
        for (Display d : spinCcw) Holo.spin(d, -45);
    }

    public void remove() {
        for (List<BlockDisplay> l : parts.values()) l.forEach(Entity::remove);
    }
}
