package com.bondprecision.domain;

import java.math.BigDecimal;

/** Coupon frequency. Also the compounding frequency of the quoted yield (ICMA convention). */
public enum Frequency {
    ANNUAL(1), SEMI_ANNUAL(2), QUARTERLY(4), MONTHLY(12);

    private final int perYear;

    Frequency(int perYear) {
        this.perYear = perYear;
    }

    public int perYear() {
        return perYear;
    }

    public BigDecimal perYearDecimal() {
        return BigDecimal.valueOf(perYear);
    }

    public int monthsPerPeriod() {
        return 12 / perYear;
    }

    public static Frequency ofPerYear(int n) {
        for (Frequency f : values()) {
            if (f.perYear == n) {
                return f;
            }
        }
        throw new PricingException(ErrorCode.INVALID_FIELD,
                "frequency must be one of 1, 2, 4, 12 but was " + n);
    }
}
