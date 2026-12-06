package com.bondprecision.convention;

import com.bondprecision.domain.Frequency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Random;

import static com.bondprecision.convention.DayCountConvention.*;
import static org.junit.jupiter.api.Assertions.*;

/** Hand-computed day counts (ISDA 2006 section 4.16) and convention-specific invariants. */
class DayCountConventionTest {

    private static final Frequency SEMI = Frequency.SEMI_ANNUAL;

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static BigDecimal frac(long num, long den) {
        return BigDecimal.valueOf(num).divide(BigDecimal.valueOf(den), new MathContext(40));
    }

    private static BigDecimal yf(DayCountConvention dc, String a, String b) {
        return dc.yearFraction(d(a), d(b), d(a), d(b), SEMI);
    }

    @Test
    void thirty360BondBasisHandComputed() {
        // D1=31 -> 30; D2=28: 30*(2-1) + (28-30) = 28
        assertEquals(0, frac(28, 360).compareTo(yf(THIRTY_360_BOND_BASIS, "2026-01-31", "2026-02-28")));
        // D1=30, D2=31 -> 30 because D1 >= 30: 30*2 + 0 = 60
        assertEquals(0, frac(60, 360).compareTo(yf(THIRTY_360_BOND_BASIS, "2026-01-30", "2026-03-31")));
        // D1=15, D2=31 stays 31: 30*2 + 16 = 76
        assertEquals(0, frac(76, 360).compareTo(yf(THIRTY_360_BOND_BASIS, "2026-01-15", "2026-03-31")));
    }

    @Test
    void thirtyE360HandComputed() {
        // D2=31 -> 30 unconditionally: 30*2 + 15 = 75
        assertEquals(0, frac(75, 360).compareTo(yf(THIRTY_E_360, "2026-01-15", "2026-03-31")));
        assertEquals(0, frac(360, 360).compareTo(yf(THIRTY_E_360, "2025-08-31", "2026-08-31")));
    }

    @Test
    void actualConventionsHandComputed() {
        // 2026-01-01 -> 2026-07-01: 31+28+31+30+31+30 = 181 days
        assertEquals(0, frac(181, 360).compareTo(yf(ACT_360, "2026-01-01", "2026-07-01")));
        // leap year 2024: 366 days
        assertEquals(0, frac(366, 365).compareTo(yf(ACT_365F, "2024-01-01", "2025-01-01")));
    }

    @Test
    void icmaRegularPeriodIsExactlyOneOverFrequencyIncludingLeapFebruary() {
        String[][] periods = {{"2027-08-31", "2028-02-29"}, {"2028-02-29", "2028-08-31"},
                {"2026-03-15", "2026-09-15"}, {"2025-09-15", "2026-03-15"}};
        for (String[] p : periods) {
            BigDecimal v = ACT_ACT_ICMA.yearFraction(d(p[0]), d(p[1]), d(p[0]), d(p[1]), SEMI);
            assertEquals(0, new BigDecimal("0.5").compareTo(v), p[0] + " -> " + p[1]);
        }
    }

    @Test
    void icmaStubUsesNominalReferencePeriod() {
        // issue 2026-01-15, first coupon 2026-03-15, reference 2025-09-15..2026-03-15 (181 days)
        BigDecimal v = ACT_ACT_ICMA.yearFraction(d("2026-01-15"), d("2026-03-15"),
                d("2025-09-15"), d("2026-03-15"), SEMI);
        assertEquals(0, frac(59, 362).compareTo(v));
    }

    @Test
    void icmaRejectsAccrualOutsideReferencePeriod() {
        assertThrows(IllegalArgumentException.class, () -> ACT_ACT_ICMA.yearFraction(
                d("2026-01-01"), d("2026-03-15"), d("2026-01-15"), d("2026-03-15"), SEMI));
    }

    @Test
    void thirty360RegularPeriodIsNotAlwaysOneOverFrequency() {
        // Documented: 30/360 Bond Basis Aug-31 -> Feb-28 = 30*(2-8)+360 + (28-30) = 178 days
        assertEquals(0, frac(178, 360).compareTo(yf(THIRTY_360_BOND_BASIS, "2025-08-31", "2026-02-28")));
    }

    @Test
    void zeroLengthIsZeroAndReversedRangeRejected() {
        // A real reference period is supplied; only ACT/ACT-ICMA reads it.
        LocalDate refStart = d("2026-01-05");
        LocalDate refEnd = d("2026-07-05");
        for (DayCountConvention dc : values()) {
            assertEquals(0, BigDecimal.ZERO.compareTo(
                    dc.yearFraction(d("2026-05-05"), d("2026-05-05"), refStart, refEnd, SEMI)), dc.name());
            assertThrows(IllegalArgumentException.class,
                    () -> dc.yearFraction(d("2026-05-06"), d("2026-05-05"), refStart, refEnd, SEMI));
        }
        assertThrows(IllegalArgumentException.class, () -> ACT_ACT_ICMA.yearFraction(
                d("2026-05-05"), d("2026-05-05"), d("2026-05-05"), d("2026-05-05"), SEMI));
    }

    @Test
    void actualConventionsAreAdditiveOnRandomDates() {
        Random rnd = new Random(7);
        for (int i = 0; i < 500; i++) {
            LocalDate a = d("2020-01-01").plusDays(rnd.nextInt(4000));
            LocalDate b = a.plusDays(rnd.nextInt(800));
            LocalDate c = b.plusDays(rnd.nextInt(800));
            for (DayCountConvention dc : new DayCountConvention[]{ACT_360, ACT_365F}) {
                BigDecimal sum = dc.yearFraction(a, b, a, b, SEMI).add(dc.yearFraction(b, c, b, c, SEMI));
                BigDecimal whole = dc.yearFraction(a, c, a, c, SEMI);
                assertTrue(sum.subtract(whole).abs().compareTo(new BigDecimal("1e-35")) < 0, dc + " " + a + b + c);
            }
        }
    }
}
