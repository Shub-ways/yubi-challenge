package com.bondprecision.pricing;

import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.Quote;
import com.bondprecision.schedule.ScheduleGenerator;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Stateless facade: (bond, quote) to full-precision valuation. Thread-safe. */
public final class BondPricer {

    private final HolidayCalendar calendar;

    public BondPricer(HolidayCalendar calendar) {
        this.calendar = calendar;
    }

    public PricingContext context(Bond bond, LocalDate settlement) {
        return PricingContext.prepare(bond, settlement, ScheduleGenerator.generate(bond, calendar));
    }

    public Valuation priceFromYield(Bond bond, LocalDate settlement, BigDecimal yield) {
        return context(bond, settlement).value(yield);
    }

    public Valuation price(Bond bond, Quote quote) {
        PricingContext ctx = context(bond, quote.settlementDate());
        BigDecimal y = switch (quote.type()) {
            case YIELD -> quote.value();
            case CLEAN_PRICE -> YieldSolver.solveFromCleanPer100(ctx, quote.value());
        };
        return ctx.value(y);
    }
}
