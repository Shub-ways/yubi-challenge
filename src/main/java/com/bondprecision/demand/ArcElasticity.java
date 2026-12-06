package com.bondprecision.demand;

import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.PricingException;
import com.bondprecision.math.Precision;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Midpoint (arc) price elasticity of demand from two user-observed (price, quantity) points:
 * E = [(Q2 - Q1) / ((Q1 + Q2)/2)] / [(P2 - P1) / ((P1 + P2)/2)].
 * Signed: negative for normally sloped demand. Swapping the two points gives the same E.
 */
public final class ArcElasticity {

    private ArcElasticity() {
    }

    public static BigDecimal estimate(BigDecimal p1, BigDecimal q1, BigDecimal p2, BigDecimal q2) {
        PricingException.require(p1.signum() > 0 && p2.signum() > 0 && q1.signum() > 0 && q2.signum() > 0,
                ErrorCode.INVALID_DEMAND, "prices and quantities must be positive");
        PricingException.require(p1.compareTo(p2) != 0, ErrorCode.INVALID_DEMAND,
                "arc elasticity is undefined for identical prices");
        MathContext mc = Precision.MC;
        BigDecimal two = BigDecimal.TWO;
        BigDecimal dq = q2.subtract(q1, mc).divide(q1.add(q2, mc).divide(two, mc), mc);
        BigDecimal dp = p2.subtract(p1, mc).divide(p1.add(p2, mc).divide(two, mc), mc);
        return dq.divide(dp, mc);
    }
}
