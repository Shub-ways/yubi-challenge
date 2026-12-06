package com.bondprecision.cli;

import com.bondprecision.bench.Benchmark;
import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.engine.BondEntry;
import com.bondprecision.engine.PricingEngine;
import com.bondprecision.engine.PricingRequest;
import com.bondprecision.engine.RowResult;
import com.bondprecision.io.CsvTable;
import com.bondprecision.io.InputReader;
import com.bondprecision.io.ResultWriter;
import com.bondprecision.math.Precision;
import com.bondprecision.pricing.BondPricer;
import com.bondprecision.pricing.Valuation;

import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import com.bondprecision.bench.SyntheticPortfolio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CLI entry point.
 * <pre>
 *   price [--bonds F] [--quotes F] [--holidays F] [--out DIR] [--threads N] [--shock-bp BP]
 *   bench [--instruments N] [--seed S] [--threads N] [--rounds R]
 *   generate [--instruments N] [--seed S] [--out DIR]   (synthetic CSVs for stress / out-of-sample runs)
 * </pre>
 * Exit codes: 0 = all rows priced, 3 = some rows rejected (see results.csv), 2 = usage or input-file error,
 * 4 = benchmark determinism check failed.
 */
public final class Main {

    public static final int EXIT_OK = 0;
    public static final int EXIT_USAGE = 2;
    public static final int EXIT_ROWS_REJECTED = 3;
    public static final int EXIT_NONDETERMINISTIC = 4;
    static final int DEFAULT_CHUNK = 5_000;
    private static final int CONSOLE_ROWS = 25;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        String command = args.length == 0 ? "price" : args[0];
        Map<String, String> opts;
        try {
            opts = options(args);
        } catch (IllegalArgumentException e) {
            err.println("error: " + e.getMessage());
            usage(err);
            return EXIT_USAGE;
        }
        int cpus = Runtime.getRuntime().availableProcessors();
        try {
            return switch (command) {
                case "price" -> price(opts, cpus, out);
                case "generate" -> generate(opts, out);
                case "bench" -> Benchmark.run(intOpt(opts, "instruments", 20_000), Long.parseLong(opts.getOrDefault("seed", "42")),
                        intOpt(opts, "threads", cpus), intOpt(opts, "rounds", 3), out) ? EXIT_OK : EXIT_NONDETERMINISTIC;
                default -> {
                    err.println("error: unknown command '" + command + "'");
                    usage(err);
                    yield EXIT_USAGE;
                }
            };
        } catch (IOException | CsvTable.InputFormatException | IllegalArgumentException e) {
            err.println("error: " + e.getMessage());
            return EXIT_USAGE;
        }
    }

    private static int price(Map<String, String> opts, int cpus, PrintStream out) throws IOException {
        Path bondsFile = Path.of(opts.getOrDefault("bonds", "data/bonds.csv"));
        Path quotesFile = Path.of(opts.getOrDefault("quotes", "data/quotes.csv"));
        Path outDir = Path.of(opts.getOrDefault("out", "out"));
        HolidayCalendar calendar = HolidayCalendar.WEEKENDS_ONLY;
        String holidays = opts.getOrDefault("holidays", "data/holidays.csv");
        if (Files.exists(Path.of(holidays))) {
            calendar = new HolidayCalendar(InputReader.readHolidays(Path.of(holidays)));
        } else if (opts.containsKey("holidays")) {
            throw new IOException("holiday file not found: " + holidays);
        }
        Map<String, BondEntry> bonds = InputReader.readBonds(bondsFile);
        List<PricingRequest> requests = InputReader.readQuotes(quotesFile);
        PricingEngine engine = new PricingEngine(new BondPricer(calendar), intOpt(opts, "threads", cpus),
                new BigDecimal(opts.getOrDefault("shock-bp", "25")));

        int chunk = intOpt(opts, "chunk", DEFAULT_CHUNK);
        long t0 = System.nanoTime();
        long ok = 0;
        List<RowResult> preview = new ArrayList<>();
        // Ordered chunks bound memory (cash-flow records dominate); output is identical for any chunk size.
        try (ResultWriter.Sink sink = new ResultWriter.Sink(outDir)) {
            for (int from = 0; from < requests.size(); from += chunk) {
                List<RowResult> part = engine.run(bonds, requests.subList(from, Math.min(requests.size(), from + chunk)));
                sink.append(part);
                for (RowResult r : part) {
                    ok += r.ok() ? 1 : 0;
                    if (preview.size() < CONSOLE_ROWS) {
                        preview.add(r);
                    }
                }
            }
        }
        long elapsed = System.nanoTime() - t0;

        out.printf("BondPrecision | term sheets=%d quotes=%d holidays=%d | priced=%d rejected=%d | %.1f ms (incl. writing)%n",
                bonds.size(), requests.size(), calendar.holidayCount(), ok, requests.size() - ok, elapsed / 1e6);
        out.printf("%-12s %-10s %-9s %14s %14s %14s %12s %10s %14s %14s%n", "bond", "settle", "status", "yield",
                "clean/100", "accrued/100", "dirty/100", "mod.dur", "dQ% y+shock", "dQ% y-shock");
        if (requests.size() > CONSOLE_ROWS) {
            out.printf("(showing first %d of %d rows)%n", CONSOLE_ROWS, requests.size());
        }
        for (RowResult r : preview) {
            if (!r.ok()) {
                out.printf("%-12s %-10s %-9s %s: %s%n", r.bondId(), r.settlement(), "REJECTED", r.errorCode(), r.errorMessage());
                continue;
            }
            Valuation.Published p = r.valuation().publish();
            RowResult.Scenario s = r.scenario();
            String up = s.hasDemand() ? pct(s.quantityAtBase(), s.quantityYieldUp()) : "-";
            String dn = s.hasDemand() ? pct(s.quantityAtBase(), s.quantityYieldDown()) : "-";
            out.printf("%-12s %-10s %-9s %14s %14s %14s %12s %10s %14s %14s%n", r.bondId(), r.settlement(), "OK",
                    p.yield().setScale(8, Precision.OUTPUT_ROUNDING).toPlainString(),
                    p.cleanPrice().setScale(6, Precision.OUTPUT_ROUNDING).toPlainString(),
                    p.accruedInterest().setScale(6, Precision.OUTPUT_ROUNDING).toPlainString(),
                    p.dirtyPrice().setScale(6, Precision.OUTPUT_ROUNDING).toPlainString(),
                    p.modifiedDuration().setScale(4, Precision.OUTPUT_ROUNDING).toPlainString(), up, dn);
        }
        out.printf("(console values are display-rounded; full published precision in %s)%n",
                outDir.resolve("results.csv"));
        return ok == requests.size() ? EXIT_OK : EXIT_ROWS_REJECTED;
    }

    private static int generate(Map<String, String> opts, PrintStream out) throws IOException {
        int n = intOpt(opts, "instruments", 10_000);
        long seed = Long.parseLong(opts.getOrDefault("seed", "42"));
        Path dir = Path.of(opts.getOrDefault("out", "out/generated"));
        SyntheticPortfolio.generate(n, seed, 0.2).writeCsv(dir);
        out.printf("wrote %d synthetic term sheets and quotes (seed %d) to %s%n", n, seed, dir);
        return EXIT_OK;
    }

    private static String pct(BigDecimal base, BigDecimal v) {
        return PricingEngine.pctChange(base, v).movePointRight(2).setScale(4, Precision.OUTPUT_ROUNDING).toPlainString();
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> m = new HashMap<>();
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--") || i + 1 >= args.length) {
                throw new IllegalArgumentException("expected --option value pairs, got '" + a + "'");
            }
            m.put(a.substring(2), args[++i]);
        }
        return m;
    }

    private static int intOpt(Map<String, String> opts, String name, int def) {
        String v = opts.get(name);
        if (v == null) {
            return def;
        }
        try {
            int n = Integer.parseInt(v);
            if (n < 1) {
                throw new IllegalArgumentException("--" + name + " must be >= 1");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--" + name + " must be an integer");
        }
    }

    private static void usage(PrintStream err) {
        err.println("usage: price    [--bonds F] [--quotes F] [--holidays F] [--out DIR] [--threads N] [--shock-bp BP] [--chunk N]");
        err.println("       bench    [--instruments N] [--seed S] [--threads N] [--rounds R]");
        err.println("       generate [--instruments N] [--seed S] [--out DIR]");
    }
}
