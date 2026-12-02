package com.infinite.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

/**
 * Formats huge numbers: 999 → "999", 12,345 → "12,345" (below the suffix threshold),
 * 1.5e6 → "1.50M", up to the configured suffix list, then scientific notation "1.23e45".
 */
public final class NumberFormatter {
    public static final List<String> DEFAULT_SUFFIXES = List.of(
            "", "K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No",
            "Dc", "UDc", "DDc", "TDc", "QaDc", "QiDc", "SxDc", "SpDc", "OcDc", "NoDc", "Vg");

    private static volatile List<String> suffixes = DEFAULT_SUFFIXES;
    private static volatile int decimals = 2;
    private static volatile double suffixThreshold = 1e6; // below this, use grouped digits
    private static volatile boolean scientificOnly = false;

    private NumberFormatter() {}

    public static void configure(List<String> sfx, int dec, double threshold, boolean sci) {
        if (sfx != null && !sfx.isEmpty()) {
            suffixes = sfx.getFirst().isEmpty() ? List.copyOf(sfx) : prepend(sfx);
        }
        decimals = Math.max(0, Math.min(6, dec));
        suffixThreshold = Math.max(1000, threshold);
        scientificOnly = sci;
    }

    private static List<String> prepend(List<String> sfx) {
        var l = new java.util.ArrayList<String>();
        l.add("");
        l.addAll(sfx);
        return List.copyOf(l);
    }

    static int exponentForSuffix(String suffix) {
        if (suffix.isEmpty()) return 0;
        List<String> s = suffixes;
        for (int i = 1; i < s.size(); i++) if (s.get(i).equalsIgnoreCase(suffix)) return i * 3;
        if (suffix.equalsIgnoreCase("k")) return 3;
        return -1;
    }

    public static String format(BigDecimal v) {
        if (v == null) return "0";
        if (v.signum() < 0) return "-" + format(v.negate());
        if (v.signum() == 0) return "0";
        int dec = decimals;
        if (!scientificOnly && v.compareTo(BigDecimal.valueOf(suffixThreshold)) < 0) {
            DecimalFormat df = new DecimalFormat(v.compareTo(BigDecimal.valueOf(100)) < 0 ? "#,##0.##" : "#,##0",
                    DecimalFormatSymbols.getInstance(Locale.US));
            df.setRoundingMode(RoundingMode.DOWN);
            return df.format(v);
        }
        double log = BigMath.log10(v);
        int exp = (int) Math.floor(log + 1e-12);
        List<String> s = suffixes;
        int group = exp / 3;
        if (!scientificOnly && group < s.size()) {
            BigDecimal scaled = v.movePointLeft(group * 3).setScale(dec, RoundingMode.DOWN);
            return scaled.toPlainString() + s.get(group);
        }
        BigDecimal mant = v.movePointLeft(exp).setScale(dec, RoundingMode.DOWN);
        if (mant.compareTo(BigDecimal.TEN) >= 0) { // guard against rounding edge
            mant = mant.movePointLeft(1).setScale(dec, RoundingMode.DOWN);
            exp++;
        }
        return mant.toPlainString() + "e" + exp;
    }

    public static String format(long v) { return format(BigDecimal.valueOf(v)); }

    public static String money(BigDecimal v) { return "$" + format(v); }

    public static String duration(long seconds) {
        if (seconds < 0) seconds = 0;
        long d = seconds / 86400, h = (seconds % 86400) / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append("d ");
        if (h > 0 || d > 0) sb.append(h).append("h ");
        if (m > 0 || h > 0 || d > 0) sb.append(m).append("m ");
        sb.append(s).append("s");
        return sb.toString();
    }

    public static String percent(double fraction) {
        return new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.US)).format(fraction * 100) + "%";
    }

    public static String multiplier(BigDecimal m) {
        if (m.compareTo(BigDecimal.valueOf(1000)) < 0)
            return "x" + m.setScale(2, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
        return "x" + format(m);
    }
}
