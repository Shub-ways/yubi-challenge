package com.bondprecision.pricing;

import com.bondprecision.domain.CashFlow;
import com.bondprecision.math.Precision;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Full-precision valuation at one yield. Monetary amounts are in currency units for the bond's
 * face value. "Per 100" values are normalized prices and do not depend on face value.
 *
 * @param dirtyAmount        present value of all entitled cash flows (currency)
 * @param accruedAmount      accrued interest (currency)
 * @param faceValue          notional used for normalization
 * @param macaulayYears      Macaulay duration in years (periods / f)
 * @param modifiedDuration   -(1/P) dP/dy
 * @param convexity          (1/P) d2P/dy2
 */
public record Valuation(String bondId,
                        LocalDate settlementDate,
                        BigDecimal yield,
                        BigDecimal dirtyAmount,
                        BigDecimal accruedAmount,
                        BigDecimal faceValue,
                        BigDecimal macaulayYears,
                        BigDecimal modifiedDuration,
                        BigDecimal convexity,
                        List<CashFlow> cashFlows) {

    public BigDecimal dirtyPer100() {
        return dirtyAmount.multiply(Precision.HUNDRED, Precision.MC).divide(faceValue, Precision.MC);
    }

    public BigDecimal accruedPer100() {
        return accruedAmount.multiply(Precision.HUNDRED, Precision.MC).divide(faceValue, Precision.MC);
    }

    public BigDecimal cleanPer100() {
        return dirtyPer100().subtract(accruedPer100(), Precision.MC);
    }

    /** Price change per 100 face for a 1bp yield move (positive number). */
    public BigDecimal dv01Per100() {
        return dirtyPer100().multiply(modifiedDuration, Precision.MC).multiply(Precision.BASIS_POINT, Precision.MC);
    }

    /**
     * Rounds once, at the output boundary. Clean is defined as rounded dirty minus rounded
     * accrued, so dirty = clean + accrued holds EXACTLY in the published numbers.
     */
    public Published publish() {
        BigDecimal dirty = Precision.price(dirtyPer100());
        BigDecimal accrued = Precision.price(accruedPer100());
        BigDecimal dirtyAmt = Precision.amount(dirtyAmount);
        BigDecimal accruedAmt = Precision.amount(accruedAmount);
        return new Published(Precision.yield(yield), dirty, accrued, dirty.subtract(accrued),
                dirtyAmt, accruedAmt, dirtyAmt.subtract(accruedAmt),
                Precision.analytic(macaulayYears), Precision.analytic(modifiedDuration),
                Precision.analytic(convexity), Precision.analytic(dv01Per100()));
    }

    public record Published(BigDecimal yield,
                            BigDecimal dirtyPrice, BigDecimal accruedInterest, BigDecimal cleanPrice,
                            BigDecimal dirtyAmount, BigDecimal accruedAmount, BigDecimal cleanAmount,
                            BigDecimal macaulayYears, BigDecimal modifiedDuration, BigDecimal convexity,
                            BigDecimal dv01Per100) {
    }
}
