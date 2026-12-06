package com.bondprecision.convention;

import com.bondprecision.domain.Frequency;
import com.bondprecision.math.Precision;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Day-count conventions (ISDA 2006 Definitions, section 4.16). All operate on UNADJUSTED dates.
 *
 * <p>{@code refStart}/{@code refEnd} are the nominal (regular) coupon dates bracketing the
 * accrual. Only ACT/ACT-ICMA uses them. They are passed to every convention so callers do not
 * branch on the convention.
 */
public enum DayCountConvention {

    /** ACT/ACT (ICMA), 4.16(c): days / (frequency x days in the nominal reference period). */
    ACT_ACT_ICMA {
        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd,
                                       Frequency frequency) {
            checkOrder(start, end);
            if (!refStart.isBefore(refEnd)) {
                throw new IllegalArgumentException("ACT/ACT-ICMA reference period [" + refStart + ", " + refEnd
                        + "] must have positive length");
            }
            if (start.isBefore(refStart) || end.isAfter(refEnd)) {
                throw new IllegalArgumentException("ACT/ACT-ICMA accrual [" + start + ", " + end
                        + "] must lie inside its reference period [" + refStart + ", " + refEnd + "]");
            }
            BigDecimal num = BigDecimal.valueOf(days(start, end));
            BigDecimal den = BigDecimal.valueOf(days(refStart, refEnd) * (long) frequency.perYear());
            return num.divide(den, Precision.MC);
        }
    },

    /** 30/360 Bond Basis, 4.16(f). The SIA February end-of-month rule is NOT applied. */
    THIRTY_360_BOND_BASIS {
        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd,
                                       Frequency frequency) {
            checkOrder(start, end);
            int d1 = start.getDayOfMonth();
            int d2 = end.getDayOfMonth();
            if (d1 == 31) {
                d1 = 30;
            }
            if (d2 == 31 && d1 >= 30) {
                d2 = 30;
            }
            return thirty360(start, end, d1, d2);
        }
    },

    /** 30E/360 (Eurobond basis), 4.16(g). */
    THIRTY_E_360 {
        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd,
                                       Frequency frequency) {
            checkOrder(start, end);
            int d1 = Math.min(start.getDayOfMonth(), 30);
            int d2 = Math.min(end.getDayOfMonth(), 30);
            return thirty360(start, end, d1, d2);
        }
    },

    /** ACT/360, 4.16(e). */
    ACT_360 {
        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd,
                                       Frequency frequency) {
            checkOrder(start, end);
            return BigDecimal.valueOf(days(start, end)).divide(BigDecimal.valueOf(360), Precision.MC);
        }
    },

    /** ACT/365 (Fixed), 4.16(d). */
    ACT_365F {
        @Override
        public BigDecimal yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd,
                                       Frequency frequency) {
            checkOrder(start, end);
            return BigDecimal.valueOf(days(start, end)).divide(BigDecimal.valueOf(365), Precision.MC);
        }
    };

    public abstract BigDecimal yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd,
                                            Frequency frequency);

    static long days(LocalDate a, LocalDate b) {
        return ChronoUnit.DAYS.between(a, b);
    }

    private static void checkOrder(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("day-count end " + end + " precedes start " + start);
        }
    }

    private static BigDecimal thirty360(LocalDate start, LocalDate end, int d1, int d2) {
        long numerator = 360L * (end.getYear() - start.getYear())
                + 30L * (end.getMonthValue() - start.getMonthValue())
                + (d2 - d1);
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(360), Precision.MC);
    }
}
