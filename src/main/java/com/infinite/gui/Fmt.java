package com.infinite.gui;

import com.infinite.model.Currency;
import com.infinite.util.NumberFormatter;

import java.math.BigDecimal;

/** Shared GUI formatting so every menu uses the same palette. */
public final class Fmt {
    public static final String LABEL = "<#8C93A8>";
    public static final String VALUE = "<white>";
    public static final String GOOD = "<#5CFF9D>";
    public static final String BAD = "<#FF5C5C>";
    public static final String ACCENT = "<#4FD8FF>";
    public static final String DIM = "<#5A6072>";
    public static final String LINE = DIM + "▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬";

    private Fmt() {}

    public static String money(BigDecimal v) { return GOOD + "$" + NumberFormatter.format(v); }

    public static String amount(Currency c, BigDecimal v) {
        if (c == Currency.CASH) return money(v);
        return c.color + c.symbol + " " + NumberFormatter.format(v) + " " + c.display;
    }

    public static String kv(String label, String value) { return LABEL + label + " " + DIM + "» " + VALUE + value; }

    public static String bar(double fraction) {
        fraction = Math.max(0, Math.min(1, Double.isFinite(fraction) ? fraction : 0));
        int filled = (int) Math.round(fraction * 20);
        return GOOD + "▌".repeat(filled) + DIM + "▌".repeat(20 - filled) + " " + VALUE + NumberFormatter.percent(fraction);
    }
}
