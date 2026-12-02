package com.infinite.world;

import com.infinite.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Factory for the display entities the hub is built from. All entities are non-persistent. */
public final class Holo {
    private Holo() {}

    /**
     * A scaled block centred horizontally on {@code loc} (x/z), with its bottom at loc.y + y.
     * Rotation (yaw) is applied around the centre, so spinning parts turn in place.
     */
    public static BlockDisplay block(World w, Location loc, Material m, float sx, float sy, float sz, float y,
                                     boolean visibleByDefault, boolean glow) {
        return block(w, loc, m, sx, sy, sz, 0, y, 0, 0, visibleByDefault, glow);
    }

    /** Block offset by (ox, oz) from the centre in the entity's frame, optionally tilted (degrees about X+Z). */
    public static BlockDisplay block(World w, Location loc, Material m, float sx, float sy, float sz,
                                     float ox, float y, float oz, float tiltDeg, boolean visibleByDefault, boolean glow) {
        Location at = loc.clone();
        at.setPitch(0);
        return w.spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            Quaternionf tilt = tiltDeg == 0 ? new Quaternionf() : new Quaternionf().rotateXYZ((float) Math.toRadians(tiltDeg), 0, (float) Math.toRadians(tiltDeg));
            // centre the (rotated) block on (ox, y + sy/2, oz)
            Vector3f half = new Vector3f(sx / 2f, sy / 2f, sz / 2f);
            Vector3f rotatedHalf = tilt.transform(new Vector3f(half));
            Vector3f translation = new Vector3f(ox, y + sy / 2f, oz).sub(rotatedHalf);
            d.setTransformation(new Transformation(translation, tilt, new Vector3f(sx, sy, sz), new Quaternionf()));
            d.setPersistent(false);
            d.setVisibleByDefault(visibleByDefault);
            d.setViewRange(1.2f);
            d.setShadowRadius(0);
            if (glow) d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(40);
        });
    }

    public static TextDisplay text(World w, Location loc, boolean fixed, boolean visibleByDefault, float scale) {
        return w.spawn(loc, TextDisplay.class, t -> {
            t.setBillboard(fixed ? Display.Billboard.FIXED : Display.Billboard.CENTER);
            t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            t.setDefaultBackground(false);
            t.setShadowed(true);
            t.setLineWidth(400);
            t.setViewRange(0.8f);
            t.setBrightness(new Display.Brightness(15, 15));
            t.setPersistent(false);
            t.setVisibleByDefault(visibleByDefault);
            if (scale != 1f) t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));
        });
    }

    public static Interaction hitbox(World w, Location loc, float width, float height) {
        return w.spawn(loc, Interaction.class, e -> {
            e.setInteractionWidth(width);
            e.setInteractionHeight(height);
            e.setResponsive(true);
            e.setPersistent(false);
        });
    }

    /** Only sends a new component when the text actually changed. */
    public static void set(TextDisplay t, String mm) {
        if (t == null || !t.isValid()) return;
        Component c = Text.mm(mm);
        if (!c.equals(t.text())) t.text(c);
    }

    /**
     * Sets text and shrinks the display so its widest line fits {@code maxWidth} blocks
     * (Minecraft's font is ~6px per glyph, 40px per block at scale 1).
     */
    public static void fit(TextDisplay t, String mm, float baseScale, double maxWidth) {
        if (t == null || !t.isValid()) return;
        set(t, mm);
        int widest = 1;
        for (String line : Text.strip(mm).split("\n")) widest = Math.max(widest, line.length());
        boolean bold = mm.contains("<bold>");
        double px = widest * (bold ? 7.0 : 6.0) + 2;
        float sc = (float) Math.min(baseScale, maxWidth / (px / 40.0));
        Transformation cur = t.getTransformation();
        if (Math.abs(cur.getScale().x - sc) < 0.005f) return;
        t.setTransformation(new Transformation(cur.getTranslation(), cur.getLeftRotation(), new Vector3f(sc, sc, sc), cur.getRightRotation()));
    }

    /** Advance a spinning display by {@code degrees}; the client interpolates over its teleport duration. */
    public static void spin(Display d, float degrees) {
        if (!d.isValid()) return;
        Location l = d.getLocation();
        l.setYaw(l.getYaw() + degrees);
        d.teleport(l);
    }

    public static String bar(double f, int w) {
        f = Math.max(0, Math.min(1, Double.isFinite(f) ? f : 0));
        int n = (int) Math.round(f * w);
        return "<#5CFF9D>" + "▌".repeat(n) + "<#2A2F3C>" + "▌".repeat(w - n);
    }
}
