package com.bondprecision.demand;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.bondprecision.domain.DemandSpec;
import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.PricingException;
import com.bondprecision.math.Precision;

import java.math.BigDecimal;

/**
 * Constant-elasticity demand: Q(P) = Q0 * (P / P0)^(-epsilon).
 *
 * <p>This is PRICE ELASTICITY OF DEMAND, a behavioural assumption about investors. epsilon and Q0
 * are supplied by the user and are never estimated or invented by the engine. It is different
 * from PRICE-YIELD SENSITIVITY (modified duration), which is a mathematical property of the
 * cash flows. The engine connects the two: a yield shock reprices the bond EXACTLY (full
 * revaluation, no duration approximation), and the demand curve maps that price change to a
 * quantity change.
 */
public final class DemandModel {

    private DemandModel() {
    }

    /** Quantity demanded at price p1, given the curve anchored at (p0, Q0). */
    public static BigDecimal quantityAt(DemandSpec spec, BigDecimal p0, BigDecimal p1) {
        PricingException.require(p0.signum() > 0 && p1.signum() > 0, ErrorCode.INVALID_DEMAND,
                "demand curve requires positive prices");
        if (spec.elasticity().signum() == 0) {
            return spec.baseQuantity();
        }
        BigDecimal ratio = p1.divide(p0, Precision.MC);
        return spec.baseQuantity().multiply(
                BigDecimalMath.pow(ratio, spec.elasticity().negate(), Precision.MC), Precision.MC);
    }
}
