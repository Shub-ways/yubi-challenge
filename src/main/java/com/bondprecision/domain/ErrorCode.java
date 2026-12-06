package com.bondprecision.domain;

/** Typed failure reasons. Every rejected input row carries exactly one. */
public enum ErrorCode {
    MALFORMED_ROW,
    INVALID_FIELD,
    INVALID_BOND,
    UNKNOWN_BOND,
    SETTLEMENT_OUT_OF_RANGE,
    AMBIGUOUS_SETTLEMENT,
    YIELD_OUT_OF_DOMAIN,
    PRICE_NOT_ATTAINABLE,
    SOLVER_NOT_CONVERGED,
    INVALID_DEMAND,
    /** Unexpected failure; the row is rejected rather than published with a partial result. */
    INTERNAL_ERROR
}
