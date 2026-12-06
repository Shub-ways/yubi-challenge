package com.bondprecision.math;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Single source of truth for the numerical policy.
 *
 * <p>Internal arithmetic: 40 significant decimal digits, HALF_EVEN. That is IEEE DECIMAL128's
 * 34 digits plus 6 guard digits, which absorb the rounding error accumulated over
 * hundreds of discount-factor multiplications. Precision is not accuracy: the accuracy of a
 * price is bounded by the convention model and the input quote, not by these digits.
 *
 * <p>Published (serialized) values are rounded exactly once, at the output boundary,
 * with HALF_EVEN, to the scales below.
 */
public final class Precision {

    /** Working precision for every internal operation. */
    public static final MathContext MC = new MathContext(40, RoundingMode.HALF_EVEN);

    /** Rounding mode used when publishing results. */
    public static final RoundingMode OUTPUT_ROUNDING = RoundingMode.HALF_EVEN;

    /** Decimal places of prices quoted per 100 of face value. */
    public static final int PRICE_SCALE = 9;
    /** Decimal places of monetary amounts (currency units of the face value). */
    public static final int AMOUNT_SCALE = 6;
    /** Decimal places of yields, expressed as decimal fractions (0.0725 = 7.25%). */
    public static final int YIELD_SCALE = 12;
    /** Decimal places of risk and demand analytics. */
    public static final int ANALYTIC_SCALE = 9;

    public static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    public static final BigDecimal BASIS_POINT = new BigDecimal("0.0001");

    private Precision() {
    }

    public static BigDecimal price(BigDecimal v) {
        return v.setScale(PRICE_SCALE, OUTPUT_ROUNDING);
    }

    public static BigDecimal amount(BigDecimal v) {
        return v.setScale(AMOUNT_SCALE, OUTPUT_ROUNDING);
    }

    public static BigDecimal yield(BigDecimal v) {
        return v.setScale(YIELD_SCALE, OUTPUT_ROUNDING);
    }

    public static BigDecimal analytic(BigDecimal v) {
        return v.setScale(ANALYTIC_SCALE, OUTPUT_ROUNDING);
    }
}
