package com.bondprecision.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * User-supplied parameters of a constant-elasticity demand curve Q(P) = Q0 * (P / P0)^(-epsilon).
 * The engine never invents or calibrates these. They are scenario assumptions owned by the user.
 *
 * @param elasticity     epsilon (>= 0): percent fall in quantity per percent rise in price
 * @param baseQuantity   Q0 (> 0): quantity demanded at the reference clean price P0
 */
public record DemandSpec(BigDecimal elasticity, BigDecimal baseQuantity) {

    public DemandSpec {
        Objects.requireNonNull(elasticity, "elasticity");
        Objects.requireNonNull(baseQuantity, "baseQuantity");
        PricingException.require(elasticity.signum() >= 0, ErrorCode.INVALID_DEMAND,
                "demand_elasticity must be >= 0 but was " + elasticity);
        PricingException.require(baseQuantity.signum() > 0, ErrorCode.INVALID_DEMAND,
                "base_quantity must be > 0 but was " + baseQuantity);
    }
}
