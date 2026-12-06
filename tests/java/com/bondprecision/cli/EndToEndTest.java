package com.bondprecision.cli;

import com.bondprecision.domain.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the real CLI on the shipped sample and adversarial files. */
class EndToEndTest {

    private static int run(String... args) {
        PrintStream sink = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        return Main.run(args, sink, sink);
    }

    private static List<String[]> rows(Path csv) throws IOException {
        return Files.readAllLines(csv).stream().skip(1).map(l -> l.split(",", -1)).toList();
    }

    @Test
    void sampleDataPricesEveryRowWithPublishedIdentities(@TempDir Path out) throws IOException {
        assertEquals(Main.EXIT_OK, run("price", "--out", out.toString(), "--threads", "4"));
        List<String> header = Arrays.asList(Files.readAllLines(out.resolve("results.csv")).get(0).split(","));
        List<String[]> rows = rows(out.resolve("results.csv"));
        assertEquals(10, rows.size());
        int clean = header.indexOf("clean_price");
        int accrued = header.indexOf("accrued_interest");
        int dirty = header.indexOf("dirty_price");
        int qUp = header.indexOf("quantity_yield_up");
        int demandRows = 0;
        for (String[] r : rows) {
            assertEquals(header.size(), r.length);
            assertEquals("OK", r[3]);
            assertEquals(0, new BigDecimal(r[dirty]).compareTo(new BigDecimal(r[clean]).add(new BigDecimal(r[accrued]))));
            if (!r[qUp].isEmpty()) {
                demandRows++;
            }
        }
        assertTrue(demandRows >= 8, "sample data must exercise the demand model");
        assertTrue(rows(out.resolve("cashflows.csv")).size() > 50);
    }

    @Test
    void cleanPriceQuoteRoundTripsToConsistentYieldInSample(@TempDir Path out) throws IOException {
        run("price", "--out", out.toString());
        List<String[]> rows = rows(out.resolve("results.csv"));
        // row 2 quotes CORP-710-29 at clean 99.65: the published clean price must reproduce it
        assertEquals(0, new BigDecimal("99.65").compareTo(new BigDecimal(rows.get(1)[7])));
    }

    @Test
    void adversarialInputsAreAllRejectedWithTypedCodes(@TempDir Path out) throws IOException {
        int code = run("price", "--quotes", "data/adversarial/quotes.csv", "--out", out.toString());
        assertEquals(Main.EXIT_ROWS_REJECTED, code);
        List<String[]> rows = rows(out.resolve("results.csv"));
        assertEquals(13, rows.size());
        List<String> codes = rows.stream().map(r -> r[4]).toList();
        for (String[] r : rows) {
            assertEquals("REJECTED", r[3], String.join(",", r));
            ErrorCode.valueOf(r[4]);   // must be a known typed code
        }
        assertEquals(List.of("UNKNOWN_BOND", "SETTLEMENT_OUT_OF_RANGE", "SETTLEMENT_OUT_OF_RANGE", "INVALID_FIELD",
                "INVALID_FIELD", "INVALID_FIELD", "YIELD_OUT_OF_DOMAIN", "PRICE_NOT_ATTAINABLE", "INVALID_DEMAND",
                "INVALID_DEMAND", "INVALID_FIELD", "AMBIGUOUS_SETTLEMENT", "MALFORMED_ROW"), codes);
    }

    @Test
    void columnOrderIsIrrelevantAndMissingColumnsAreFatal(@TempDir Path dir) throws IOException {
        Path bonds = dir.resolve("b.csv");
        Files.writeString(bonds, String.join("\n",
                "day_count,maturity_date,bond_id,coupon_rate,face_value,frequency,issue_date,business_day_convention",
                "ACT_ACT_ICMA,2029-03-15,X,0.0710,100,2,2024-03-15,UNADJUSTED"));
        Path quotes = dir.resolve("q.csv");
        Files.writeString(quotes, "quote_value,quote_type,settlement_date,bond_id\n0.0725,YIELD,2026-12-08,X\n");
        assertEquals(Main.EXIT_OK, run("price", "--bonds", bonds.toString(), "--quotes", quotes.toString(),
                "--out", dir.resolve("o").toString()));
        String[] r = rows(dir.resolve("o").resolve("results.csv")).get(0);
        assertEquals("1.647513812", r[8], "hand-computed accrued for this term sheet");

        Path bad = dir.resolve("bad.csv");
        Files.writeString(bad, "bond_id,settlement_date,quote_type\nX,2026-12-08,YIELD\n");
        assertEquals(Main.EXIT_USAGE, run("price", "--bonds", bonds.toString(), "--quotes", bad.toString(),
                "--out", dir.resolve("o2").toString()));
    }

    /** Generated CSV, priced through files in small chunks on 3 threads, equals the in-memory single-thread run. */
    @Test
    void generatedCsvChunkedRunIsByteIdenticalToInMemoryRun(@TempDir Path dir) throws IOException {
        com.bondprecision.bench.SyntheticPortfolio p = com.bondprecision.bench.SyntheticPortfolio.generate(300, 2026, 0.2);
        assertEquals(Main.EXIT_OK, run("generate", "--instruments", "300", "--seed", "2026", "--out", dir.toString()));
        Path holidays = dir.resolve("none.csv");
        Files.writeString(holidays, "date\n");
        int code = run("price", "--bonds", dir.resolve("bonds.csv").toString(), "--quotes", dir.resolve("quotes.csv").toString(),
                "--holidays", holidays.toString(), "--out", dir.resolve("o").toString(), "--threads", "3", "--chunk", "7");
        assertTrue(code == Main.EXIT_OK || code == Main.EXIT_ROWS_REJECTED);

        var inMemory = new com.bondprecision.engine.PricingEngine(
                new com.bondprecision.pricing.BondPricer(com.bondprecision.convention.HolidayCalendar.WEEKENDS_ONLY),
                1, BigDecimal.valueOf(25)).run(p.bonds, p.requests);
        assertEquals(com.bondprecision.io.ResultWriter.renderResults(inMemory),
                Files.readString(dir.resolve("o").resolve("results.csv")));
        assertEquals(com.bondprecision.io.ResultWriter.renderCashflows(inMemory),
                Files.readString(dir.resolve("o").resolve("cashflows.csv")));
    }

    @Test
    void duplicateBondIdIsFatalAndUnknownCommandIsUsageError(@TempDir Path dir) throws IOException {
        Path bonds = dir.resolve("b.csv");
        Files.writeString(bonds, String.join("\n",
                "bond_id,issue_date,maturity_date,coupon_rate,frequency,face_value,day_count,business_day_convention",
                "X,2024-03-15,2029-03-15,0.07,2,100,ACT_ACT_ICMA,UNADJUSTED",
                "X,2024-03-15,2029-03-15,0.07,2,100,ACT_ACT_ICMA,UNADJUSTED"));
        assertEquals(Main.EXIT_USAGE, run("price", "--bonds", bonds.toString(), "--out", dir.toString()));
        assertEquals(Main.EXIT_USAGE, run("frobnicate"));
        assertEquals(Main.EXIT_USAGE, run("price", "--threads"));
    }
}
