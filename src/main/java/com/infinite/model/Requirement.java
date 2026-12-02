package com.infinite.model;

import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Conjunction of simple conditions like {@code "prestige_count >= 1 & gen:steam >= 10"}.
 * Keys are resolved at runtime by a metric lookup function so the model stays independent from game state.
 */
public final class Requirement {
    public static final Requirement NONE = new Requirement(List.of());

    public record Condition(String key, String op, BigDecimal value) {
        public boolean test(BigDecimal actual) {
            int c = actual.compareTo(value);
            return switch (op) {
                case ">=" -> c >= 0;
                case ">" -> c > 0;
                case "<=" -> c <= 0;
                case "<" -> c < 0;
                case "=", "==" -> c == 0;
                default -> false;
            };
        }

        public String describe() {
            return prettyKey(key) + " " + op.replace(">=", "≥").replace("<=", "≤") + " " + NumberFormatter.format(value);
        }
    }

    private final List<Condition> conditions;

    private Requirement(List<Condition> c) { this.conditions = List.copyOf(c); }

    public List<Condition> conditions() { return conditions; }

    public boolean isEmpty() { return conditions.isEmpty(); }

    public static Requirement parse(String s) {
        if (s == null || s.isBlank()) return NONE;
        List<Condition> list = new ArrayList<>();
        for (String part : s.split("&|\\band\\b")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            String op = null;
            for (String candidate : new String[]{">=", "<=", "==", ">", "<", "="}) {
                if (p.contains(candidate)) { op = candidate; break; }
            }
            if (op == null) throw new IllegalArgumentException("Requirement has no operator: " + p);
            int i = p.indexOf(op);
            String key = p.substring(0, i).trim().toLowerCase(Locale.ROOT);
            BigDecimal val = BigMath.parse(p.substring(i + op.length()).trim());
            list.add(new Condition(key, op, val));
        }
        return list.isEmpty() ? NONE : new Requirement(list);
    }

    public boolean test(Function<String, BigDecimal> metrics) {
        for (Condition c : conditions) if (!c.test(metrics.apply(c.key()))) return false;
        return true;
    }

    public List<String> describe() {
        List<String> out = new ArrayList<>();
        for (Condition c : conditions) out.add(c.describe());
        return out;
    }

    public static String prettyKey(String key) {
        if (key.startsWith("gen:")) return "Owned " + cap(key.substring(4));
        if (key.startsWith("upgrade:")) return "Level of " + cap(key.substring(8));
        if (key.startsWith("counter:")) return cap(key.substring(8));
        return cap(key);
    }

    private static String cap(String s) {
        String[] w = s.replace('_', ' ').replace('.', ' ').split(" ");
        StringBuilder sb = new StringBuilder();
        for (String x : w) {
            if (x.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(x.charAt(0))).append(x.substring(1));
        }
        return sb.toString();
    }

    @Override public String toString() { return String.join(" & ", describe()); }
}
