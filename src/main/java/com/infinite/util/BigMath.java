package com.infinite.util;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Arbitrary-magnitude math helpers built on BigDecimal. All currency values in INFINITE pass through
 * {@link #normalize(BigDecimal)} so they keep a bounded precision (34 significant digits) and at most
 * two decimal places, regardless of magnitude.
 */
public final class BigMath {
    public static final MathContext MC = new MathContext(34, RoundingMode.HALF_EVEN);
    public static final BigDecimal ZERO = BigDecimal.ZERO;
    public static final BigDecimal ONE = BigDecimal.ONE;
    private static final double LOG10_2 = Math.log10(2);

    private BigMath() {}

    /** Round to the working precision and cap the fractional part at two places (cents). */
    public static BigDecimal normalize(BigDecimal v) {
        if (v == null) return ZERO;
        BigDecimal r = v.round(MC);
        if (r.scale() > 2) r = r.setScale(2, RoundingMode.DOWN);
        if (r.signum() == 0) return ZERO;
        return r;
    }

    /** Normalize and clamp at zero. Currency can never be negative. */
    public static BigDecimal nonNegative(BigDecimal v) {
        BigDecimal n = normalize(v);
        return n.signum() < 0 ? ZERO : n;
    }

    public static BigDecimal floor(BigDecimal v) {
        return v.setScale(0, RoundingMode.FLOOR);
    }

    public static BigDecimal mul(BigDecimal a, BigDecimal b) { return a.multiply(b, MC); }
    public static BigDecimal add(BigDecimal a, BigDecimal b) { return a.add(b, MC); }
    public static BigDecimal div(BigDecimal a, BigDecimal b) { return a.divide(b, MC); }

    public static BigDecimal of(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) throw new ArithmeticException("non-finite: " + d);
        return new BigDecimal(d, MC);
    }

    /** Integer power with working precision. Uses exponentiation by squaring internally (BigDecimal#pow). */
    public static BigDecimal pow(BigDecimal base, long n) {
        if (n < 0) return div(ONE, pow(base, -n));
        if (n == 0) return ONE;
        if (n <= 999_999_999L) return base.pow((int) n, MC);
        BigDecimal half = pow(base, n / 2);
        BigDecimal r = mul(half, half);
        return (n & 1) == 1 ? mul(r, base) : r;
    }

    /** log10 of a positive BigDecimal, accurate to double precision at any magnitude. */
    public static double log10(BigDecimal v) {
        if (v.signum() <= 0) return Double.NEGATIVE_INFINITY;
        BigInteger unscaled = v.unscaledValue();
        int bits = unscaled.bitLength();
        double result;
        if (bits < 1000) {
            result = Math.log10(unscaled.doubleValue());
        } else {
            int shift = bits - 60;
            result = Math.log10(unscaled.shiftRight(shift).doubleValue()) + shift * LOG10_2;
        }
        return result - v.scale();
    }

    /** 10^x as a BigDecimal (16 significant digits), valid for any finite x. */
    public static BigDecimal pow10(double x) {
        if (Double.isNaN(x) || Double.isInfinite(x)) throw new ArithmeticException("non-finite exponent");
        double ip = Math.floor(x);
        double frac = x - ip;
        BigDecimal mantissa = new BigDecimal(Math.pow(10, frac), new MathContext(16, RoundingMode.HALF_EVEN));
        if (ip > Integer.MAX_VALUE / 2.0 || ip < Integer.MIN_VALUE / 2.0) throw new ArithmeticException("exponent too large");
        return mantissa.scaleByPowerOfTen((int) ip);
    }

    /** a^e for a positive base and real exponent, computed in log space. */
    public static BigDecimal powReal(BigDecimal a, double e) {
        if (a.signum() <= 0) return ZERO;
        return pow10(log10(a) * e);
    }

    public static BigDecimal max(BigDecimal a, BigDecimal b) { return a.compareTo(b) >= 0 ? a : b; }
    public static BigDecimal min(BigDecimal a, BigDecimal b) { return a.compareTo(b) <= 0 ? a : b; }

    public static boolean gte(BigDecimal a, BigDecimal b) { return a.compareTo(b) >= 0; }

    /** Parse user/config input. Accepts plain numbers, scientific notation (1e12) and suffixes (1.5M, 3Qa). */
    public static BigDecimal parse(String s) {
        if (s == null) throw new NumberFormatException("null");
        String t = s.trim().replace(",", "").replace("_", "").replace("$", "");
        if (t.isEmpty()) throw new NumberFormatException("empty");
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException ignored) {
            // fall through to suffix parsing
        }
        int i = t.length();
        while (i > 0 && Character.isLetter(t.charAt(i - 1))) i--;
        String num = t.substring(0, i);
        String suffix = t.substring(i);
        int exp = NumberFormatter.exponentForSuffix(suffix);
        if (num.isEmpty() || exp < 0) throw new NumberFormatException("Invalid number: " + s);
        return new BigDecimal(num).scaleByPowerOfTen(exp);
    }
}
