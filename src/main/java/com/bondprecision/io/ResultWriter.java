package com.bondprecision.io;

import com.bondprecision.domain.CashFlow;
import com.bondprecision.engine.PricingEngine;
import com.bondprecision.engine.RowResult;
import com.bondprecision.math.Precision;
import com.bondprecision.pricing.Valuation;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Deterministic CSV rendering: fixed column order, fixed scales, plain (non-scientific) notation. */
public final class ResultWriter {

    public static final String RESULTS_HEADER = String.join(",",
            "line", "bond_id", "settlement_date", "status", "error_code", "error_message",
            "yield", "clean_price", "accrued_interest", "dirty_price",
            "clean_amount", "accrued_amount", "dirty_amount",
            "macaulay_duration_years", "modified_duration", "convexity", "dv01_per_100",
            "shock_bp", "clean_price_yield_up", "clean_price_yield_down",
            "demand_elasticity", "base_quantity", "quantity_yield_up", "quantity_yield_down",
            "quantity_change_pct_yield_up", "quantity_change_pct_yield_down", "cashflow_count");

    public static final String CASHFLOWS_HEADER = String.join(",",
            "line", "bond_id", "settlement_date", "accrual_start", "accrual_end", "reference_start", "reference_end",
            "payment_date", "coupon", "principal", "periods_from_settlement", "discount_factor", "present_value");

    private ResultWriter() {
    }

    public static String renderResults(List<RowResult> results) {
        return RESULTS_HEADER + '\n' + renderResultRows(results);
    }

    public static String renderCashflows(List<RowResult> results) {
        return CASHFLOWS_HEADER + '\n' + renderCashflowRows(results);
    }

    /** Rows without header. Rendering is per row, so chunked output equals whole-batch output. */
    public static String renderResultRows(List<RowResult> results) {
        StringBuilder sb = new StringBuilder();
        for (RowResult r : results) {
            sb.append(r.line()).append(',').append(clean(r.bondId())).append(',').append(clean(r.settlement())).append(',');
            if (!r.ok()) {
                sb.append("REJECTED,").append(r.errorCode()).append(',').append(clean(r.errorMessage()));
                sb.append(",".repeat(21)).append('\n');
                continue;
            }
            Valuation.Published p = r.valuation().publish();
            RowResult.Scenario s = r.scenario();
            sb.append("OK,,,");
            join(sb, p.yield(), p.cleanPrice(), p.accruedInterest(), p.dirtyPrice(),
                    p.cleanAmount(), p.accruedAmount(), p.dirtyAmount(),
                    p.macaulayYears(), p.modifiedDuration(), p.convexity(), p.dv01Per100(),
                    s.shockBp(), Precision.price(s.cleanYieldUp()), Precision.price(s.cleanYieldDown()));
            if (s.hasDemand()) {
                join(sb, s.elasticity(), s.quantityAtBase(),
                        Precision.analytic(s.quantityYieldUp()), Precision.analytic(s.quantityYieldDown()),
                        Precision.analytic(PricingEngine.pctChange(s.quantityAtBase(), s.quantityYieldUp()).movePointRight(2)),
                        Precision.analytic(PricingEngine.pctChange(s.quantityAtBase(), s.quantityYieldDown()).movePointRight(2)));
            } else {
                sb.append(",,,,,,");
            }
            sb.append(r.valuation().cashFlows().size()).append('\n');
        }
        return sb.toString();
    }

    public static String renderCashflowRows(List<RowResult> results) {
        StringBuilder sb = new StringBuilder();
        for (RowResult r : results) {
            if (!r.ok()) {
                continue;
            }
            for (CashFlow cf : r.valuation().cashFlows()) {
                sb.append(r.line()).append(',').append(clean(r.bondId())).append(',').append(clean(r.settlement()))
                        .append(',').append(cf.period().accrualStart()).append(',').append(cf.period().accrualEnd())
                        .append(',').append(cf.period().refStart()).append(',').append(cf.period().refEnd())
                        .append(',').append(cf.period().paymentDate()).append(',');
                join(sb, Precision.amount(cf.coupon()), Precision.amount(cf.principal()),
                        Precision.analytic(cf.periodsFromSettlement()), Precision.analytic(cf.discountFactor()));
                sb.append(Precision.amount(cf.presentValue()).toPlainString()).append('\n');
            }
        }
        return sb.toString();
    }

    public static void write(Path dir, List<RowResult> results) throws IOException {
        try (Sink sink = new Sink(dir)) {
            sink.append(results);
        }
    }

    /** Streaming writer: headers once, then ordered chunks. Memory is bounded by the chunk size. */
    public static final class Sink implements AutoCloseable {
        private final Writer results;
        private final Writer cashflows;

        public Sink(Path dir) throws IOException {
            Files.createDirectories(dir);
            results = Files.newBufferedWriter(dir.resolve("results.csv"), StandardCharsets.UTF_8);
            cashflows = Files.newBufferedWriter(dir.resolve("cashflows.csv"), StandardCharsets.UTF_8);
            results.write(RESULTS_HEADER + '\n');
            cashflows.write(CASHFLOWS_HEADER + '\n');
        }

        public void append(List<RowResult> chunk) throws IOException {
            results.write(renderResultRows(chunk));
            cashflows.write(renderCashflowRows(chunk));
        }

        @Override
        public void close() throws IOException {
            try (Writer r = results; Writer c = cashflows) {
                r.flush();
                c.flush();
            }
        }
    }

    private static void join(StringBuilder sb, BigDecimal... values) {
        for (BigDecimal v : values) {
            sb.append(v.toPlainString()).append(',');
        }
    }

    /** Keeps the output parseable: no commas or newlines inside fields. */
    private static String clean(String s) {
        return s == null ? "" : s.replace(',', ';').replace('\n', ' ').replace('\r', ' ');
    }
}
