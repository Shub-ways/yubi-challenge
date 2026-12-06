package com.bondprecision.bench;

import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.DemandSpec;
import com.bondprecision.domain.Frequency;
import com.bondprecision.domain.Quote;
import com.bondprecision.engine.BondEntry;
import com.bondprecision.engine.PricingRequest;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * Reproducible synthetic workload. These are random instruments for stress and benchmark
 * purposes only. They do not represent any market, and the demand parameters are arbitrary.
 */
public final class SyntheticPortfolio {

    public final Map<String, BondEntry> bonds;
    public final List<PricingRequest> requests;

    private SyntheticPortfolio(Map<String, BondEntry> bonds, List<PricingRequest> requests) {
        this.bonds = bonds;
        this.requests = requests;
    }

    /**
     * @param cleanPriceShare fraction of quotes given as clean price (these exercise the yield solver)
     */
    public static SyntheticPortfolio generate(int count, long seed, double cleanPriceShare) {
        Random rnd = new Random(seed);
        Map<String, BondEntry> bonds = new LinkedHashMap<>();
        List<PricingRequest> requests = new ArrayList<>(count);
        DayCountConvention[] dcs = DayCountConvention.values();
        BusinessDayConvention[] bdcs = BusinessDayConvention.values();
        for (int i = 0; i < count; i++) {
            LocalDate issue = LocalDate.of(2010, 1, 1).plusDays(rnd.nextInt(6000));
            LocalDate maturity = issue.plusDays(90 + rnd.nextInt(365 * 30));
            BigDecimal coupon = rnd.nextInt(12) == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(25 + rnd.nextInt(1200), 4);
            Bond b = new Bond("SYN" + i, issue, maturity, coupon, Frequency.values()[rnd.nextInt(4)],
                    BigDecimal.valueOf(100L * (1 + rnd.nextInt(10_000))), BigDecimal.valueOf(100),
                    dcs[rnd.nextInt(dcs.length)], bdcs[rnd.nextInt(bdcs.length)], rnd.nextBoolean());
            bonds.put(b.id(), new BondEntry(i + 2, b, null));
            LocalDate settle = issue.plusDays(rnd.nextInt((int) ChronoUnit.DAYS.between(issue, maturity)));
            boolean byPrice = rnd.nextDouble() < cleanPriceShare;
            Quote.QuoteType type = byPrice ? Quote.QuoteType.CLEAN_PRICE : Quote.QuoteType.YIELD;
            BigDecimal value = byPrice
                    ? BigDecimal.valueOf(7000 + rnd.nextInt(6000), 2)       // 70.00 .. 129.99
                    : BigDecimal.valueOf(rnd.nextInt(1600), 4);             // 0% .. 15.99%
            Optional<DemandSpec> demand = rnd.nextBoolean()
                    ? Optional.of(new DemandSpec(BigDecimal.valueOf(rnd.nextInt(300), 2), BigDecimal.valueOf(1_000_000)))
                    : Optional.empty();
            requests.add(new PricingRequest(i + 2, b.id(), settle.toString(),
                    new Quote(b.id(), settle, type, value, demand), null));
        }
        return new SyntheticPortfolio(bonds, List.copyOf(requests));
    }

    /**
     * Writes bonds.csv and quotes.csv in the public input format. Data rows start at line 2,
     * matching the in-memory line numbers, so pricing the files reproduces the in-memory run byte for byte.
     */
    public void writeCsv(Path dir) throws IOException {
        Files.createDirectories(dir);
        try (Writer b = Files.newBufferedWriter(dir.resolve("bonds.csv"), StandardCharsets.UTF_8);
             Writer q = Files.newBufferedWriter(dir.resolve("quotes.csv"), StandardCharsets.UTF_8)) {
            b.write("bond_id,issue_date,maturity_date,coupon_rate,frequency,face_value,redemption_pct,day_count,"
                    + "business_day_convention,end_of_month\n");
            for (BondEntry e : bonds.values()) {
                Bond x = e.bond();
                b.write(String.join(",", x.id(), x.issueDate().toString(), x.maturityDate().toString(),
                        x.couponRate().toPlainString(), String.valueOf(x.frequency().perYear()),
                        x.faceValue().toPlainString(), x.redemptionPct().toPlainString(), x.dayCount().name(),
                        x.businessDayConvention().name(), String.valueOf(x.endOfMonth())) + "\n");
            }
            q.write("bond_id,settlement_date,quote_type,quote_value,demand_elasticity,base_quantity\n");
            for (PricingRequest r : requests) {
                Quote x = r.quote();
                String eps = x.demand().map(d -> d.elasticity().toPlainString()).orElse("");
                String q0 = x.demand().map(d -> d.baseQuantity().toPlainString()).orElse("");
                q.write(String.join(",", x.bondId(), x.settlementDate().toString(), x.type().name(),
                        x.value().toPlainString(), eps, q0) + "\n");
            }
        }
    }
}
