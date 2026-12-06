package com.bondprecision.domain;

import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

import static com.bondprecision.domain.PricingException.require;

/**
 * Immutable fixed-rate (or zero-coupon) bullet bond term sheet.
 *
 * @param couponRate     annual coupon rate as a decimal fraction (0.071 = 7.10%); 0 for zero-coupon
 * @param frequency      coupon frequency, and also the yield compounding frequency (zero-coupon
 *                       bonds still declare one: it fixes the compounding convention of the yield)
 * @param faceValue      notional in currency units (any positive amount, not necessarily 100)
 * @param redemptionPct  redemption amount as % of face (100 = par)
 * @param endOfMonth     if true AND maturity is the last day of its month, every nominal coupon
 *                       date is the last day of its month
 */
public record Bond(String id,
                   LocalDate issueDate,
                   LocalDate maturityDate,
                   BigDecimal couponRate,
                   Frequency frequency,
                   BigDecimal faceValue,
                   BigDecimal redemptionPct,
                   DayCountConvention dayCount,
                   BusinessDayConvention businessDayConvention,
                   boolean endOfMonth) {

    /** Longest supported tenor; bounds schedule generation. */
    public static final int MAX_TENOR_YEARS = 100;
    private static final BigDecimal MAX_COUPON = BigDecimal.ONE;

    public Bond {
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        Objects.requireNonNull(couponRate, "couponRate");
        Objects.requireNonNull(frequency, "frequency");
        Objects.requireNonNull(faceValue, "faceValue");
        Objects.requireNonNull(redemptionPct, "redemptionPct");
        Objects.requireNonNull(dayCount, "dayCount");
        Objects.requireNonNull(businessDayConvention, "businessDayConvention");
        require(id != null && !id.isBlank(), ErrorCode.INVALID_BOND, "bond_id must not be blank");
        require(issueDate.isBefore(maturityDate), ErrorCode.INVALID_BOND,
                "issue_date " + issueDate + " must precede maturity_date " + maturityDate);
        require(!maturityDate.isAfter(issueDate.plusYears(MAX_TENOR_YEARS)), ErrorCode.INVALID_BOND,
                "tenor exceeds " + MAX_TENOR_YEARS + " years");
        require(couponRate.signum() >= 0 && couponRate.compareTo(MAX_COUPON) < 0, ErrorCode.INVALID_BOND,
                "coupon_rate must be in [0, 1) as a decimal fraction but was " + couponRate);
        require(faceValue.signum() > 0, ErrorCode.INVALID_BOND, "face_value must be positive");
        require(redemptionPct.signum() > 0, ErrorCode.INVALID_BOND, "redemption_pct must be positive");
    }

    public boolean isZeroCoupon() {
        return couponRate.signum() == 0;
    }

    public BigDecimal redemptionAmount() {
        return faceValue.multiply(redemptionPct).movePointLeft(2);
    }
}
