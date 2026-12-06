package com.bondprecision.pricing;

import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.PricingException;
import com.bondprecision.math.Precision;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Solves clean price per 100 to yield, using Newton-Raphson safeguarded by bisection, entirely
 * in BigDecimal.
 *
 * <p>Precondition for uniqueness: every entitled cash flow is non-negative, at least one is
 * positive, and every discount exponent t is positive. Then price is strictly decreasing in y,
 * so a bracketed root is unique. Fixed-rate bullet bonds always satisfy this here: coupon >= 0,
 * redemption > 0, and t >= w > 0.
 */
public final class YieldSolver {

    /** Absolute yield tolerance; far below the published 1e-12 yield scale. */
    public static final BigDecimal TOLERANCE = new BigDecimal("1e-30");
    public static final int MAX_ITERATIONS = 200;

    private YieldSolver() {
    }

    public static BigDecimal solveFromCleanPer100(PricingContext ctx, BigDecimal cleanPer100) {
        MathContext mc = Precision.MC;
        BigDecimal face = ctx.bond().faceValue();
        BigDecimal target = cleanPer100.multiply(face, mc).divide(Precision.HUNDRED, mc)
                .add(ctx.accruedAmount(), mc);
        BigDecimal f = ctx.bond().frequency().perYearDecimal();

        BigDecimal lo = f.multiply(new BigDecimal("-0.9"), mc);   // 1 + y/f = 0.1
        BigDecimal hi = PricingContext.MAX_YIELD;
        PricingException.require(ctx.dirtyAndSlope(lo)[0].compareTo(target) >= 0, ErrorCode.PRICE_NOT_ATTAINABLE,
                "clean price " + cleanPer100 + " is above the price at the minimum supported yield " + lo);
        PricingException.require(ctx.dirtyAndSlope(hi)[0].compareTo(target) <= 0, ErrorCode.PRICE_NOT_ATTAINABLE,
                "clean price " + cleanPer100 + " is below the price at the maximum supported yield " + hi);

        BigDecimal y = ctx.bond().couponRate().max(new BigDecimal("0.01"));
        for (int iter = 0; iter < MAX_ITERATIONS; iter++) {
            BigDecimal[] ps = ctx.dirtyAndSlope(y);
            BigDecimal g = ps[0].subtract(target, mc);
            if (g.signum() == 0) {
                return y;
            }
            if (g.signum() > 0) {
                lo = y;   // price too high, so the yield must rise
            } else {
                hi = y;
            }
            BigDecimal next = ps[1].signum() == 0 ? null : y.subtract(g.divide(ps[1], mc), mc);
            if (next == null || next.compareTo(lo) <= 0 || next.compareTo(hi) >= 0) {
                next = lo.add(hi, mc).divide(BigDecimal.TWO, mc);   // bisection fallback
            }
            if (next.subtract(y, mc).abs().compareTo(TOLERANCE) < 0) {
                return next;
            }
            y = next;
        }
        throw new PricingException(ErrorCode.SOLVER_NOT_CONVERGED,
                "yield solver did not converge in " + MAX_ITERATIONS + " iterations");
    }
}
