package com.bondprecision.engine;

import com.bondprecision.domain.Bond;
import com.bondprecision.domain.PricingException;

/** A term-sheet row: either a valid bond or the reason it was rejected. */
public record BondEntry(int line, Bond bond, PricingException error) {

    public BondEntry {
        if ((bond == null) == (error == null)) {
            throw new IllegalArgumentException("exactly one of bond / error must be set");
        }
    }
}
