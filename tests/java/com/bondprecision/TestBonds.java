package com.bondprecision;

import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.Frequency;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Small factory for test instruments. */
public final class TestBonds {

    private TestBonds() {
    }

    public static Bond bond(String issue, String maturity, String coupon, Frequency f, String face,
                            DayCountConvention dc, BusinessDayConvention bdc, boolean eom) {
        return new Bond("T", LocalDate.parse(issue), LocalDate.parse(maturity), new BigDecimal(coupon), f,
                new BigDecimal(face), BigDecimal.valueOf(100), dc, bdc, eom);
    }

    public static Bond icma(String issue, String maturity, String coupon, Frequency f) {
        return bond(issue, maturity, coupon, f, "100", DayCountConvention.ACT_ACT_ICMA,
                BusinessDayConvention.UNADJUSTED, false);
    }

    public static void assertClose(BigDecimal expected, BigDecimal actual, String tolerance, String what) {
        BigDecimal diff = expected.subtract(actual).abs();
        if (diff.compareTo(new BigDecimal(tolerance)) > 0) {
            throw new AssertionError(what + ": expected " + expected + " but was " + actual
                    + " (|diff| = " + diff.toEngineeringString() + " > " + tolerance + ")");
        }
    }

    public static void assertClose(double expected, BigDecimal actual, double tolerance, String what) {
        double diff = Math.abs(expected - actual.doubleValue());
        if (!(diff <= tolerance)) {
            throw new AssertionError(what + ": expected " + expected + " but was " + actual
                    + " (|diff| = " + diff + " > " + tolerance + ")");
        }
    }
}
