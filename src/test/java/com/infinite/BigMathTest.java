package com.infinite;

import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class BigMathTest {
    @Test void log10AtAllMagnitudes() {
        assertEquals(3.0, BigMath.log10(new BigDecimal("1000")), 1e-12);
        assertEquals(-2.0, BigMath.log10(new BigDecimal("0.01")), 1e-12);
        assertEquals(500.30103, BigMath.log10(new BigDecimal("2e500")), 1e-6);
        assertEquals(5000.0, BigMath.log10(BigDecimal.ONE.scaleByPowerOfTen(5000)), 1e-9);
        // huge unscaled value (bitLength > 1000)
        BigDecimal big = new BigDecimal(java.math.BigInteger.TEN.pow(400).multiply(java.math.BigInteger.valueOf(3)));
        assertEquals(400.4771212547, BigMath.log10(big), 1e-8);
    }

    @Test void pow10RoundTrip() {
        for (double x : new double[]{0, 0.5, 3.3, 123.456, 1234.5, -4.2}) {
            assertEquals(x, BigMath.log10(BigMath.pow10(x)), 1e-10);
        }
    }

    @Test void integerPowMatchesExact() {
        assertEquals(0, new BigDecimal("1024").compareTo(BigMath.pow(new BigDecimal("2"), 10)));
        BigDecimal p = BigMath.pow(new BigDecimal("1.07"), 1000);
        assertEquals(1000 * Math.log10(1.07), BigMath.log10(p), 1e-9);
    }

    @Test void normalizeCapsScaleAndNegatives() {
        assertEquals(new BigDecimal("1.23"), BigMath.normalize(new BigDecimal("1.23999")));
        assertEquals(BigDecimal.ZERO, BigMath.nonNegative(new BigDecimal("-5")));
        BigDecimal huge = new BigDecimal("1.2345678901234567890123456789012345678e300");
        assertEquals(34, BigMath.normalize(huge).precision());
    }

    @Test void parseSuffixesAndScientific() {
        assertEquals(0, new BigDecimal("1500000").compareTo(BigMath.parse("1.5M")));
        assertEquals(0, new BigDecimal("3e15").compareTo(BigMath.parse("3Qa")));
        assertEquals(0, new BigDecimal("1e12").compareTo(BigMath.parse("1e12")));
        assertEquals(0, new BigDecimal("1000").compareTo(BigMath.parse("1,000")));
        assertThrows(NumberFormatException.class, () -> BigMath.parse("12xyz"));
    }

    @Test void formatting() {
        assertEquals("0", NumberFormatter.format(BigDecimal.ZERO));
        assertEquals("12.5", NumberFormatter.format(new BigDecimal("12.5")));
        assertEquals("1,000", NumberFormatter.format(new BigDecimal("1000")));
        assertEquals("999,999", NumberFormatter.format(new BigDecimal("999999.9")));
        assertEquals("1.00M", NumberFormatter.format(new BigDecimal("1000000")));
        assertEquals("1.50B", NumberFormatter.format(new BigDecimal("1.5e9")));
        assertEquals("1.00T", NumberFormatter.format(new BigDecimal("1e12")));
        assertEquals("1.00Qa", NumberFormatter.format(new BigDecimal("1e15")));
        assertEquals("1.00Qi", NumberFormatter.format(new BigDecimal("1e18")));
        assertEquals("123.45Qi", NumberFormatter.format(new BigDecimal("1.2345e20")));
        assertEquals("1.23e100", NumberFormatter.format(new BigDecimal("1.234e100")));
        assertEquals("9.99e9999", NumberFormatter.format(new BigDecimal("9.999e9999")));
        assertEquals("-1.00M", NumberFormatter.format(new BigDecimal("-1e6")));
        assertEquals("1h 1m 1s", NumberFormatter.duration(3661));
    }
}
