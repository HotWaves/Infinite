package com.infinite.world;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Short-lived, per-player animations played on a machine when it is clicked. Every entity here is visible
 * only to the clicking player and removes itself; displays animate with client-side interpolation.
 */
final class MachineFx {
    private MachineFx() {}

    /** Successful purchase: shockwave ring, power surge in the vessel, floating "+N" and sparks. */
    static void purchase(Plugin plugin, Player p, Location pad, Material accent, String label) {
        shockwave(plugin, p, pad.clone().add(0, 0.25, 0), accent, 0.6f, 3.6f, 12);
        surge(plugin, p, pad, accent);
        floatText(plugin, p, pad.clone().add(0, 2.6, 0), label);
        p.spawnParticle(Particle.ELECTRIC_SPARK, pad.clone().add(0, 1.3, 0), 20, 0.4, 0.5, 0.4, 0.2);
        p.spawnParticle(Particle.WAX_ON, pad.clone().add(0, 1.0, 0), 8, 0.6, 0.6, 0.6, 0);
        p.playSound(pad, Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.6f);
        p.playSound(pad, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
    }

    /** New machine tier / level milestone: light column, double shockwave, burst and fanfare. */
    static void tierUp(Plugin plugin, Player p, Location pad, Material accent, String label) {
        shockwave(plugin, p, pad.clone().add(0, 0.25, 0), accent, 0.5f, 6f, 18);
        Bukkit.getScheduler().runTaskLater(plugin, () -> shockwave(plugin, p, pad.clone().add(0, 0.25, 0), Material.WHITE_STAINED_GLASS, 0.5f, 4.5f, 14), 5);
        BlockDisplay beam = temp(plugin, p, pad, Material.WHITE_STAINED_GLASS, new Vector3f(0.6f, 0.1f, 0.6f), 0);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(beam, new Vector3f(0.25f, 14f, 0.25f), 0, 8), 2);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(beam, new Vector3f(0.0f, 14f, 0.0f), 0, 10), 14);
        Bukkit.getScheduler().runTaskLater(plugin, beam::remove, 26);
        floatText(plugin, p, pad.clone().add(0, 4.6, 0), label);
        p.spawnParticle(Particle.FIREWORK, pad.clone().add(0, 2.5, 0), 60, 0.8, 1.2, 0.8, 0.15);
        p.spawnParticle(Particle.END_ROD, pad.clone().add(0, 1.5, 0), 40, 1, 1.5, 1, 0.05);
        p.spawnParticle(Particle.TOTEM_OF_UNDYING, pad.clone().add(0, 2, 0), 30, 0.6, 1, 0.6, 0.4);
        p.playSound(pad, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.4f);
        p.playSound(pad, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.2f);
    }

    /** Failed purchase: red flash and a low buzz. */
    static void denied(Plugin plugin, Player p, Location pad) {
        BlockDisplay flash = temp(plugin, p, pad, Material.RED_STAINED_GLASS, new Vector3f(3.0f, 0.05f, 3.0f), 0.24f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(flash, new Vector3f(3.2f, 3.0f, 3.2f), 0.24f, 4), 1);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(flash, new Vector3f(3.4f, 0.0f, 3.4f), 0.24f, 4), 6);
        Bukkit.getScheduler().runTaskLater(plugin, flash::remove, 11);
        p.spawnParticle(Particle.SMOKE, pad.clone().add(0, 1.2, 0), 12, 0.4, 0.4, 0.4, 0.01);
        p.playSound(pad, Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.6f);
    }

    // ---------------------------------------------------------------- building blocks

    private static void shockwave(Plugin plugin, Player p, Location at, Material m, float from, float to, int ticks) {
        BlockDisplay d = temp(plugin, p, at, m, new Vector3f(from, 0.05f, from), 0);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(d, new Vector3f(to, 0.0f, to), 0, ticks), 1);
        Bukkit.getScheduler().runTaskLater(plugin, d::remove, ticks + 2);
    }

    private static void surge(Plugin plugin, Player p, Location pad, Material accent) {
        BlockDisplay d = temp(plugin, p, pad, accent, new Vector3f(1.2f, 0.05f, 1.2f), 0.66f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(d, new Vector3f(1.25f, 1.3f, 1.25f), 0.66f, 5), 1);
        Bukkit.getScheduler().runTaskLater(plugin, () -> morph(d, new Vector3f(0.0f, 1.3f, 0.0f), 0.66f, 6), 7);
        Bukkit.getScheduler().runTaskLater(plugin, d::remove, 14);
    }

    private static void floatText(Plugin plugin, Player p, Location at, String mm) {
        TextDisplay t = at.getWorld().spawn(at, TextDisplay.class, e -> {
            e.text(com.infinite.util.Text.mm(mm));
            e.setBillboard(Display.Billboard.CENTER);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.setShadowed(true);
            e.setPersistent(false);
            e.setVisibleByDefault(false);
            e.setBrightness(new Display.Brightness(15, 15));
        });
        p.showEntity(plugin, t);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!t.isValid()) return;
            t.setInterpolationDelay(0);
            t.setInterpolationDuration(20);
            t.setTransformation(new Transformation(new Vector3f(0, 1.2f, 0), new Quaternionf(), new Vector3f(1.3f, 1.3f, 1.3f), new Quaternionf()));
            t.setTextOpacity((byte) 30);
        }, 2);
        Bukkit.getScheduler().runTaskLater(plugin, t::remove, 24);
    }

    /** A display centred horizontally on {@code at}, bottom at {@code y}, visible only to {@code p}. */
    private static BlockDisplay temp(Plugin plugin, Player p, Location at, Material m, Vector3f size, float y) {
        Location l = at.clone();
        l.setYaw(0);
        l.setPitch(0);
        BlockDisplay d = at.getWorld().spawn(l, BlockDisplay.class, e -> {
            e.setBlock(m.createBlockData());
            e.setTransformation(tf(size, y));
            e.setPersistent(false);
            e.setVisibleByDefault(false);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setShadowRadius(0);
        });
        p.showEntity(plugin, d);
        return d;
    }

    private static void morph(BlockDisplay d, Vector3f size, float y, int ticks) {
        if (!d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(tf(size, y));
    }

    private static Transformation tf(Vector3f size, float y) {
        return new Transformation(new Vector3f(-size.x / 2, y, -size.z / 2), new Quaternionf(), size, new Quaternionf());
    }

    private static final class Bukkit {
        static org.bukkit.scheduler.BukkitScheduler getScheduler() { return org.bukkit.Bukkit.getScheduler(); }
    }
}
