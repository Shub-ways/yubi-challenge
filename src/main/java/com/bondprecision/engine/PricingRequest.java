package com.bondprecision.engine;

import com.bondprecision.domain.PricingException;

import java.util.Objects;

/**
 * One parsed input row: either a valid quote or the parse failure for that row.
 *
 * @param line       1-based line number in the source file (for traceability)
 * @param bondId     raw bond id as written (kept even when the row failed to parse)
 * @param settlement raw settlement field as written
 */
public record PricingRequest(int line, String bondId, String settlement,
                             com.bondprecision.domain.Quote quote, PricingException parseError) {

    public PricingRequest {
        if ((quote == null) == (parseError == null)) {
            throw new IllegalArgumentException("exactly one of quote / parseError must be set");
        }
        bondId = Objects.requireNonNullElse(bondId, "");
        settlement = Objects.requireNonNullElse(settlement, "");
    }
}
