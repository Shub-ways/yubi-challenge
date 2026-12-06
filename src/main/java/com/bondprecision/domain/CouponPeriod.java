package com.bondprecision.domain;

import java.time.LocalDate;

/**
 * One coupon period. The date roles are kept separate on purpose:
 *
 * @param accrualStart  unadjusted start of interest accrual (issue date for a first stub)
 * @param accrualEnd    unadjusted end of accrual = the nominal coupon date; it decides cash-flow
 *                      entitlement and discount timing
 * @param refStart      nominal regular coupon date starting the reference period (before issue for a stub)
 * @param refEnd        nominal regular coupon date ending the reference period (= accrualEnd)
 * @param paymentDate   accrualEnd rolled by the business-day convention; the cash moves on this date
 */
public record CouponPeriod(LocalDate accrualStart, LocalDate accrualEnd,
                           LocalDate refStart, LocalDate refEnd,
                           LocalDate paymentDate) {

    /** A period is regular when accrual coincides with its nominal reference period. */
    public boolean isRegular() {
        return accrualStart.equals(refStart);
    }
}
