package com.bondprecision.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * One market observation to price.
 *
 * @param type   YIELD: value is the yield to maturity (decimal fraction, ICMA compounding at the
 *               bond's frequency). CLEAN_PRICE: value is the clean price per 100 of face.
 * @param demand optional, user-supplied demand parameters; absent means no demand scenario
 */
public record Quote(String bondId, LocalDate settlementDate, QuoteType type, BigDecimal value,
                    Optional<DemandSpec> demand) {

    public Quote {
        Objects.requireNonNull(bondId, "bondId");
        Objects.requireNonNull(settlementDate, "settlementDate");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(demand, "demand");
        if (type == QuoteType.CLEAN_PRICE) {
            PricingException.require(value.signum() > 0, ErrorCode.INVALID_FIELD,
                    "clean price must be positive but was " + value);
        }
    }

    public enum QuoteType { YIELD, CLEAN_PRICE }
}
