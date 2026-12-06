package com.bondprecision.domain;

/** Domain failure with a machine-readable code. Never carries a partially computed result. */
public final class PricingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ErrorCode code;

    public PricingException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }

    public static void require(boolean condition, ErrorCode code, String message) {
        if (!condition) {
            throw new PricingException(code, message);
        }
    }
}
