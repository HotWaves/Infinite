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
 */
public final class MachineModel {
    public enum Part { LOCKED, BLUEPRINT, BASE, TIER1, TIER2, TIER3, TIER4 }

    private final Map<Part, List<BlockDisplay>> parts = new EnumMap<>(Part.class);
    private final List<BlockDisplay> spinCw = new ArrayList<>();
    private final List<BlockDisplay> spinCcw = new ArrayList<>();

    public MachineModel(World w, Location c, Material core, Material accent) {
        for (Part p : Part.values()) parts.put(p, new ArrayList<>());
        // LOCKED: dim sealed casing
        add(Part.LOCKED, Holo.block(w, c, Material.GRAY_STAINED_GLASS, 1.3f, 1.3f, 1.3f, 0.3f, false, false), 0);
        add(Part.LOCKED, Holo.block(w, c, Material.POLISHED_DEEPSLATE, 0.6f, 0.6f, 0.6f, 0.65f, false, false), 0);
        // BLUEPRINT: holographic outline of the machine-to-be
        add(Part.BLUEPRINT, Holo.block(w, c, Material.LIGHT_BLUE_STAINED_GLASS, 1.0f, 1.0f, 1.0f, 0.45f, false, true), 1);
        add(Part.BLUEPRINT, Holo.block(w, c, Material.LIGHT_BLUE_STAINED_GLASS, 2.8f, 0.04f, 2.8f, 0.0f, false, true), 0);
        // BASE: heavy plate + glowing trim + feet
        add(Part.BASE, Holo.block(w, c, Material.POLISHED_BLACKSTONE, 2.7f, 0.22f, 2.7f, 0.0f, false, false), 0);
        add(Part.BASE, Holo.block(w, c, accent, 2.9f, 0.06f, 2.9f, 0.22f, false, true), 0);
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2)
            add(Part.BASE, Holo.block(w, c, Material.POLISHED_DEEPSLATE, 0.45f, 0.35f, 0.45f, sx * 1.15f, 0.0f, sz * 1.15f, 0, false, false), 0);
        // TIER1: glass shell with the generator's core block inside
        add(Part.TIER1, Holo.block(w, c, core, 0.75f, 0.75f, 0.75f, 0.55f, false, true), 1);
        add(Part.TIER1, Holo.block(w, c, accent, 1.05f, 1.05f, 1.05f, 0.4f, false, true), -1);
        // TIER2: corner pylons with lamps
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            add(Part.TIER2, Holo.block(w, c, Material.POLISHED_BLACKSTONE_BRICKS, 0.18f, 2.1f, 0.18f, sx * 1.15f, 0.35f, sz * 1.15f, 0, false, false), 0);
            add(Part.TIER2, Holo.block(w, c, Material.SEA_LANTERN, 0.28f, 0.28f, 0.28f, sx * 1.15f, 2.45f, sz * 1.15f, 0, false, true), 0);
        }
        // TIER3: floating ring (four bars) spinning around the core
        add(Part.TIER3, Holo.block(w, c, accent, 2.0f, 0.1f, 0.1f, 0, 1.9f, 1.0f, 0, false, true), -1);
        add(Part.TIER3, Holo.block(w, c, accent, 2.0f, 0.1f, 0.1f, 0, 1.9f, -1.0f, 0, false, true), -1);
        add(Part.TIER3, Holo.block(w, c, accent, 0.1f, 0.1f, 2.0f, 1.0f, 1.9f, 0, 0, false, true), -1);
        add(Part.TIER3, Holo.block(w, c, accent, 0.1f, 0.1f, 2.0f, -1.0f, 1.9f, 0, 0, false, true), -1);
        add(Part.TIER3, Holo.block(w, c, core, 0.35f, 0.35f, 0.35f, 0, 1.3f, 0, 45, false, true), 1);
        // TIER4: tilted crystal crown with a beam
        add(Part.TIER4, Holo.block(w, c, core, 0.6f, 0.6f, 0.6f, 0, 2.5f, 0, 45, false, true), 1);
        add(Part.TIER4, Holo.block(w, c, Material.END_ROD, 0.12f, 1.2f, 0.12f, 0, 3.2f, 0, 0, false, true), 0);
        add(Part.TIER4, Holo.block(w, c, accent, 1.3f, 0.05f, 1.3f, 0, 2.35f, 0, 0, false, true), -1);
    }

    private void add(Part p, BlockDisplay d, int spin) {
        parts.get(p).add(d);
        if (spin > 0) spinCw.add(d);
        else if (spin < 0) spinCcw.add(d);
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
