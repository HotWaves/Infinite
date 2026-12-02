package com.infinite.model;

import java.util.Locale;

/**
 * A single stat modification granted per level of an upgrade, research node, achievement, etc.
 * ADD: stat additive += value * level.  MULT: stat multiplier *= value ^ level.  FLAG: unlocked when level > 0.
 */
public record Effect(String stat, Mode mode, double value) {
    public enum Mode { ADD, MULT, FLAG }

    public Effect {
        if (stat == null || stat.isBlank()) throw new IllegalArgumentException("effect stat missing");
        stat = stat.toLowerCase(Locale.ROOT);
        if (mode == Mode.MULT && value <= 0) throw new IllegalArgumentException("MULT effect must be > 0: " + stat);
    }

    /** "production.global MULT 2" style shorthand. */
    public static Effect parse(String s) {
        String[] p = s.trim().split("\\s+");
        if (p.length == 1) return new Effect(p[0], Mode.FLAG, 1);
        Mode m = Mode.valueOf(p[1].toUpperCase(Locale.ROOT));
        double v = p.length > 2 ? Double.parseDouble(p[2]) : 1;
        return new Effect(p[0], m, v);
    }
}
