package com.bondprecision.bench;

import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.domain.Quote;
import com.bondprecision.engine.PricingEngine;
import com.bondprecision.engine.PricingRequest;
import com.bondprecision.engine.RowResult;
import com.bondprecision.io.ResultWriter;
import com.bondprecision.pricing.BondPricer;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Plain wall-clock harness (not JMH): one warm-up pass, then
 * (1) single-threaded per-request latency percentiles, split by quote type, and
 * (2) batch throughput at 1 and N threads, median of R rounds, plus a SHA-256 of the rendered
 * output for each thread count, which shows that parallel results are byte-identical.
 */
public final class Benchmark {

    private Benchmark() {
    }

    public static boolean run(int instruments, long seed, int threads, int rounds, PrintStream out) {
        SyntheticPortfolio p = SyntheticPortfolio.generate(instruments, seed, 0.2);
        BondPricer pricer = new BondPricer(HolidayCalendar.WEEKENDS_ONLY);
        BigDecimal shock = BigDecimal.valueOf(25);
        PricingEngine single = new PricingEngine(pricer, 1, shock);
        PricingEngine multi = new PricingEngine(pricer, threads, shock);

        Runtime rt = Runtime.getRuntime();
        out.printf("== BondPrecision benchmark ==%n");
        out.printf("java=%s vm=%s os=%s/%s cpus=%d maxHeapMiB=%d%n", System.getProperty("java.version"),
                System.getProperty("java.vm.name"), System.getProperty("os.name"), System.getProperty("os.arch"),
                rt.availableProcessors(), rt.maxMemory() / (1024 * 1024));
        out.printf("instruments=%d seed=%d threads=%d rounds=%d shock=25bp clean_price_quote_share=0.20%n",
                instruments, seed, threads, rounds);

        List<RowResult> warm = single.run(p.bonds, p.requests);
        multi.run(p.bonds, p.requests);
        long ok = warm.stream().filter(RowResult::ok).count();
        Map<String, Long> byCode = new TreeMap<>();
        warm.stream().filter(r -> !r.ok()).forEach(r -> byCode.merge(r.errorCode().name(), 1L, Long::sum));
        out.printf("rows ok=%d rejected=%d by code=%s (random data legitimately produces some)%n",
                ok, warm.size() - ok, byCode);

        List<Long> yieldNs = new ArrayList<>();
        List<Long> priceNs = new ArrayList<>();
        for (PricingRequest r : p.requests) {
            long t0 = System.nanoTime();
            RowResult res = single.priceOne(p.bonds, r);
            long dt = System.nanoTime() - t0;
            if (res.ok()) {
                (r.quote().type() == Quote.QuoteType.YIELD ? yieldNs : priceNs).add(dt);
            }
        }
        report(out, "latency YIELD quote (full valuation + 2 shock revaluations)", yieldNs);
        report(out, "latency CLEAN_PRICE quote (+ BigDecimal yield solve)", priceNs);

        String h1 = null;
        String hN = null;
        long[] wall1 = new long[rounds];
        long[] wallN = new long[rounds];
        for (int k = 0; k < rounds; k++) {
            long t0 = System.nanoTime();
            List<RowResult> r1 = single.run(p.bonds, p.requests);
            wall1[k] = System.nanoTime() - t0;
            t0 = System.nanoTime();
            List<RowResult> rN = multi.run(p.bonds, p.requests);
            wallN[k] = System.nanoTime() - t0;
            h1 = sha256(ResultWriter.renderResults(r1) + ResultWriter.renderCashflows(r1));
            hN = sha256(ResultWriter.renderResults(rN) + ResultWriter.renderCashflows(rN));
        }
        long m1 = median(wall1);
        long mN = median(wallN);
        out.printf("throughput threads=1 : median %.1f ms  -> %.0f req/s%n", m1 / 1e6, instruments / (m1 / 1e9));
        out.printf("throughput threads=%d : median %.1f ms  -> %.0f req/s  (speedup %.2fx)%n", threads, mN / 1e6,
                instruments / (mN / 1e9), (double) m1 / mN);
        out.printf("output sha256 threads=1 : %s%n", h1);
        out.printf("output sha256 threads=%d : %s%n", threads, hN);
        boolean identical = h1 != null && h1.equals(hN);
        out.printf("deterministic across thread counts: %s%n", identical ? "YES" : "NO");
        return identical;
    }

    private static void report(PrintStream out, String label, List<Long> ns) {
        if (ns.isEmpty()) {
            out.printf("%s: no samples%n", label);
            return;
        }
        long[] a = ns.stream().mapToLong(Long::longValue).sorted().toArray();
        out.printf("%s: n=%d p50=%.1fus p90=%.1fus p99=%.1fus max=%.1fus%n", label, a.length,
                pct(a, 50) / 1e3, pct(a, 90) / 1e3, pct(a, 99) / 1e3, a[a.length - 1] / 1e3);
    }

    /** Nearest-rank percentile. */
    static long pct(long[] sorted, int p) {
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(0, rank - 1)];
    }

    private static long median(long[] v) {
        long[] c = v.clone();
        Arrays.sort(c);
        return c[c.length / 2];
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
