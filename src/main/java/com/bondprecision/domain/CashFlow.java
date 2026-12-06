package com.bondprecision.domain;

import java.math.BigDecimal;

/**
 * A future cash flow the buyer is entitled to, at full internal precision.
 *
 * @param periodsFromSettlement discount exponent t, in nominal coupon periods
 * @param discountFactor        (1 + y/f)^(-t)
 * @param presentValue          (coupon + principal) * discountFactor, in currency units
 */
public record CashFlow(CouponPeriod period,
                       BigDecimal coupon,
                       BigDecimal principal,
                       BigDecimal periodsFromSettlement,
                       BigDecimal discountFactor,
                       BigDecimal presentValue) {

    public BigDecimal amount() {
        return coupon.add(principal);
    }
}
