package com.bondprecision.io;

import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.DemandSpec;
import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.Frequency;
import com.bondprecision.domain.PricingException;
import com.bondprecision.domain.Quote;
import com.bondprecision.engine.BondEntry;
import com.bondprecision.engine.PricingRequest;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Parses term sheets, market quotes and holidays. Numbers go straight from text to BigDecimal. */
public final class InputReader {

    private InputReader() {
    }

    public static Map<String, BondEntry> readBonds(Path path) throws IOException {
        CsvTable t = CsvTable.read(path);
        t.requireColumns("bond_id", "issue_date", "maturity_date", "coupon_rate", "frequency", "face_value",
                "day_count", "business_day_convention");
        Map<String, BondEntry> bonds = new LinkedHashMap<>();
        for (CsvTable.Row row : t.rows()) {
            String id = row.error() == null ? t.get(row, "bond_id") : "";
            BondEntry entry;
            if (row.error() != null) {
                entry = new BondEntry(row.line(), null, new PricingException(ErrorCode.MALFORMED_ROW, row.error()));
            } else {
                try {
                    entry = new BondEntry(row.line(), parseBond(t, row), null);
                } catch (PricingException e) {
                    entry = new BondEntry(row.line(), null, e);
                }
            }
            if (id.isEmpty()) {
                continue;   // unaddressable row: no quote can reference it
            }
            if (bonds.containsKey(id)) {
                throw new CsvTable.InputFormatException(path + ": duplicate bond_id '" + id + "' at line " + row.line());
            }
            bonds.put(id, entry);
        }
        return bonds;
    }

    private static Bond parseBond(CsvTable t, CsvTable.Row row) {
        String redemption = t.get(row, "redemption_pct");
        String eom = t.get(row, "end_of_month");
        return new Bond(t.get(row, "bond_id"),
                date(t, row, "issue_date"),
                date(t, row, "maturity_date"),
                decimal(t, row, "coupon_rate"),
                Frequency.ofPerYear(integer(t, row, "frequency")),
                decimal(t, row, "face_value"),
                redemption.isEmpty() ? BigDecimal.valueOf(100) : decimal(t, row, "redemption_pct"),
                enumValue(DayCountConvention.class, t, row, "day_count"),
                enumValue(BusinessDayConvention.class, t, row, "business_day_convention"),
                !eom.isEmpty() && bool(eom, "end_of_month"));
    }

    public static List<PricingRequest> readQuotes(Path path) throws IOException {
        CsvTable t = CsvTable.read(path);
        t.requireColumns("bond_id", "settlement_date", "quote_type", "quote_value");
        List<PricingRequest> out = new ArrayList<>();
        for (CsvTable.Row row : t.rows()) {
            if (row.error() != null) {
                out.add(new PricingRequest(row.line(), "", "", null,
                        new PricingException(ErrorCode.MALFORMED_ROW, row.error())));
                continue;
            }
            String id = t.get(row, "bond_id");
            String settle = t.get(row, "settlement_date");
            try {
                out.add(new PricingRequest(row.line(), id, settle, parseQuote(t, row), null));
            } catch (PricingException e) {
                out.add(new PricingRequest(row.line(), id, settle, null, e));
            }
        }
        return out;
    }

    private static Quote parseQuote(CsvTable t, CsvTable.Row row) {
        String eps = t.get(row, "demand_elasticity");
        String q0 = t.get(row, "base_quantity");
        Optional<DemandSpec> demand = Optional.empty();
        if (!eps.isEmpty() || !q0.isEmpty()) {
            PricingException.require(!eps.isEmpty() && !q0.isEmpty(), ErrorCode.INVALID_DEMAND,
                    "demand_elasticity and base_quantity must be supplied together");
            demand = Optional.of(new DemandSpec(decimal(t, row, "demand_elasticity"), decimal(t, row, "base_quantity")));
        }
        String id = t.get(row, "bond_id");
        PricingException.require(!id.isEmpty(), ErrorCode.INVALID_FIELD, "bond_id must not be blank");
        return new Quote(id, date(t, row, "settlement_date"),
                enumValue(Quote.QuoteType.class, t, row, "quote_type"), decimal(t, row, "quote_value"), demand);
    }

    public static List<LocalDate> readHolidays(Path path) throws IOException {
        CsvTable t = CsvTable.read(path);
        t.requireColumns("date");
        List<LocalDate> out = new ArrayList<>();
        for (CsvTable.Row row : t.rows()) {
            if (row.error() != null) {
                throw new CsvTable.InputFormatException(path + " line " + row.line() + ": " + row.error());
            }
            try {
                out.add(LocalDate.parse(t.get(row, "date")));
            } catch (DateTimeParseException e) {
                throw new CsvTable.InputFormatException(path + " line " + row.line() + ": invalid date");
            }
        }
        return out;
    }

    private static LocalDate date(CsvTable t, CsvTable.Row row, String col) {
        String v = t.get(row, col);
        try {
            return LocalDate.parse(v);
        } catch (DateTimeParseException e) {
            throw new PricingException(ErrorCode.INVALID_FIELD, col + ": '" + v + "' is not an ISO date (yyyy-MM-dd)");
        }
    }

    private static BigDecimal decimal(CsvTable t, CsvTable.Row row, String col) {
        String v = t.get(row, col);
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            throw new PricingException(ErrorCode.INVALID_FIELD, col + ": '" + v + "' is not a decimal number");
        }
    }

    private static int integer(CsvTable t, CsvTable.Row row, String col) {
        String v = t.get(row, col);
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new PricingException(ErrorCode.INVALID_FIELD, col + ": '" + v + "' is not an integer");
        }
    }

    private static boolean bool(String v, String col) {
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new PricingException(ErrorCode.INVALID_FIELD, col + ": '" + v + "' must be true or false");
        };
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, CsvTable t, CsvTable.Row row, String col) {
        String v = t.get(row, col);
        try {
            return Enum.valueOf(type, v.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new PricingException(ErrorCode.INVALID_FIELD, col + ": '" + v + "' is not one of "
                    + Arrays.toString(type.getEnumConstants()));
        }
    }
}
