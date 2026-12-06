package com.bondprecision.engine;

import com.bondprecision.bench.SyntheticPortfolio;
import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.io.ResultWriter;
import com.bondprecision.pricing.BondPricer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PricingEngineTest {

    private static PricingEngine engine(int threads) {
        return new PricingEngine(new BondPricer(HolidayCalendar.WEEKENDS_ONLY), threads, BigDecimal.valueOf(25));
    }

    @Test
    void outputIsByteIdenticalAcrossThreadCountsAndRepeatedRuns() {
        SyntheticPortfolio p = SyntheticPortfolio.generate(1500, 99, 0.2);
        String reference = render(engine(1).run(p.bonds, p.requests));
        for (int threads : new int[]{2, 3, 8}) {
            assertEquals(reference, render(engine(threads).run(p.bonds, p.requests)), "threads=" + threads);
        }
        assertEquals(reference, render(engine(8).run(p.bonds, p.requests)), "repeat run");
    }

    @Test
    void resultsKeepInputOrderAndEveryRowIsAccountedFor() {
        SyntheticPortfolio p = SyntheticPortfolio.generate(500, 5, 0.3);
        List<RowResult> r = engine(4).run(p.bonds, p.requests);
        assertEquals(p.requests.size(), r.size());
        for (int i = 0; i < r.size(); i++) {
            assertEquals(p.requests.get(i).line(), r.get(i).line());
            RowResult row = r.get(i);
            assertTrue(row.ok() ^ (row.errorCode() != null), "exactly one of valuation / error");
            if (row.ok()) {
                assertNotNull(row.valuation());
                assertNotNull(row.scenario());
            }
        }
        // generated data must mostly be priceable; anything rejected must carry a typed code
        assertTrue(r.stream().filter(RowResult::ok).count() > r.size() * 0.9);
    }

    @Test
    void demandScenarioMovesOppositeToPriceAndPriceOppositeToYield() {
        SyntheticPortfolio p = SyntheticPortfolio.generate(400, 6, 0.0);
        for (RowResult r : engine(1).run(p.bonds, p.requests)) {
            if (!r.ok()) {
                continue;
            }
            RowResult.Scenario s = r.scenario();
            assertTrue(s.cleanYieldUp().compareTo(s.cleanBase()) < 0, "yield up -> price down");
            assertTrue(s.cleanYieldDown().compareTo(s.cleanBase()) > 0, "yield down -> price up");
            if (s.hasDemand() && s.elasticity().signum() > 0) {
                assertTrue(s.quantityYieldUp().compareTo(s.quantityAtBase()) > 0, "cheaper -> more demanded");
                assertTrue(s.quantityYieldDown().compareTo(s.quantityAtBase()) < 0, "dearer -> less demanded");
            }
        }
    }

    @Test
    void invalidConfigurationRejected() {
        BondPricer pricer = new BondPricer(HolidayCalendar.WEEKENDS_ONLY);
        assertThrows(IllegalArgumentException.class, () -> new PricingEngine(pricer, 0, BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class, () -> new PricingEngine(pricer, 1, BigDecimal.ZERO));
    }

    private static String render(List<RowResult> r) {
        return ResultWriter.renderResults(r) + ResultWriter.renderCashflows(r);
    }
}
