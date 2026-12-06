package com.bondprecision.engine;

import com.bondprecision.domain.ErrorCode;
import com.bondprecision.pricing.Valuation;

import java.math.BigDecimal;

/**
 * Outcome of one request. Exactly one of {@code valuation} or {@code errorCode} is non-null.
 */
public record RowResult(int line, String bondId, String settlement,
                        Valuation valuation, Scenario scenario,
                        ErrorCode errorCode, String errorMessage) {

    public boolean ok() {
        return errorCode == null;
    }

    static RowResult failed(PricingRequest r, ErrorCode code, String message) {
        return new RowResult(r.line(), r.bondId(), r.settlement(), null, null, code, message);
    }

    /**
     * Yield-shock scenario, fully revalued (no duration approximation), with optional demand
     * response. Prices are clean, per 100 face, full precision.
     *
     * @param quantityAtBase  Q0 (null when no demand parameters were supplied)
     */
    public record Scenario(BigDecimal shockBp,
                           BigDecimal cleanBase, BigDecimal cleanYieldUp, BigDecimal cleanYieldDown,
                           BigDecimal elasticity, BigDecimal quantityAtBase,
                           BigDecimal quantityYieldUp, BigDecimal quantityYieldDown) {

        public boolean hasDemand() {
            return elasticity != null;
        }
    }
}
