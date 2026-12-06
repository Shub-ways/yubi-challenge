package com.bondprecision.engine;

import com.bondprecision.demand.DemandModel;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.DemandSpec;
import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.PricingException;
import com.bondprecision.domain.Quote;
import com.bondprecision.math.Precision;
import com.bondprecision.pricing.BondPricer;
import com.bondprecision.pricing.PricingContext;
import com.bondprecision.pricing.Valuation;
import com.bondprecision.pricing.YieldSolver;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Deterministic, bounded batch pricing.
 *
 * <p>Each row is a pure function of immutable inputs (bond, quote, calendar, shock). Workers
 * share no mutable state. Results go into a slot fixed by input index, so the output is
 * identical for any thread count. Failures are isolated per row: one bad row never aborts the
 * batch and never yields a partial result.
 */
public final class PricingEngine {

    private final BondPricer pricer;
    private final int threads;
    private final BigDecimal shockBp;
    private final BigDecimal shock;

    public PricingEngine(BondPricer pricer, int threads, BigDecimal shockBp) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be >= 1");
        }
        if (shockBp.signum() <= 0) {
            throw new IllegalArgumentException("shock must be > 0 bp");
        }
        this.pricer = pricer;
        this.threads = threads;
        this.shockBp = shockBp;
        this.shock = shockBp.multiply(Precision.BASIS_POINT);
    }

    public List<RowResult> run(Map<String, BondEntry> bonds, List<PricingRequest> requests) {
        RowResult[] out = new RowResult[requests.size()];
        if (threads == 1 || requests.size() < 2) {
            for (int i = 0; i < out.length; i++) {
                out[i] = priceOne(bonds, requests.get(i));
            }
            return List.of(out);
        }
        int chunk = Math.max(1, (requests.size() + threads * 4 - 1) / (threads * 4));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int start = 0; start < out.length; start += chunk) {
                int from = start;
                int to = Math.min(out.length, start + chunk);
                futures.add(pool.submit(() -> {
                    for (int i = from; i < to; i++) {
                        out[i] = priceOne(bonds, requests.get(i));   // disjoint slots per task
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();   // happens-before: all writes visible after get()
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("pricing interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("worker failed", e.getCause());
        } finally {
            pool.shutdownNow();
        }
        return Arrays.asList(out);
    }

    public RowResult priceOne(Map<String, BondEntry> bonds, PricingRequest r) {
        if (r.parseError() != null) {
            return RowResult.failed(r, r.parseError().code(), r.parseError().getMessage());
        }
        BondEntry entry = bonds.get(r.bondId());
        if (entry == null) {
            return RowResult.failed(r, ErrorCode.UNKNOWN_BOND, "no term sheet for bond_id '" + r.bondId() + "'");
        }
        if (entry.error() != null) {
            return RowResult.failed(r, ErrorCode.INVALID_BOND,
                    "term sheet (line " + entry.line() + ") rejected: " + entry.error().getMessage());
        }
        try {
            return value(r, entry.bond(), r.quote());
        } catch (PricingException e) {
            return RowResult.failed(r, e.code(), e.getMessage());
        } catch (RuntimeException e) {
            return RowResult.failed(r, ErrorCode.INTERNAL_ERROR, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private RowResult value(PricingRequest r, Bond bond, Quote quote) {
        PricingContext ctx = pricer.context(bond, quote.settlementDate());
        BigDecimal y = quote.type() == Quote.QuoteType.YIELD
                ? quote.value()
                : YieldSolver.solveFromCleanPer100(ctx, quote.value());
        Valuation v = ctx.value(y);

        BigDecimal cleanBase = v.cleanPer100();
        BigDecimal cleanUp = ctx.cleanPer100(y.add(shock));
        BigDecimal cleanDown = ctx.cleanPer100(y.subtract(shock));
        BigDecimal eps = null;
        BigDecimal q0 = null;
        BigDecimal qUp = null;
        BigDecimal qDown = null;
        if (quote.demand().isPresent()) {
            DemandSpec d = quote.demand().get();
            eps = d.elasticity();
            q0 = d.baseQuantity();
            qUp = DemandModel.quantityAt(d, cleanBase, cleanUp);
            qDown = DemandModel.quantityAt(d, cleanBase, cleanDown);
        }
        RowResult.Scenario s = new RowResult.Scenario(shockBp, cleanBase, cleanUp, cleanDown, eps, q0, qUp, qDown);
        return new RowResult(r.line(), r.bondId(), r.settlement(), v, s, null, null);
    }

    /** Percentage change helper used for reporting: (b - a) / a. */
    public static BigDecimal pctChange(BigDecimal a, BigDecimal b) {
        MathContext mc = Precision.MC;
        return b.subtract(a, mc).divide(a, mc);
    }
}
