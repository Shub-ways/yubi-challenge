package com.bondprecision.pricing;

import com.bondprecision.TestBonds;
import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;
import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.Frequency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import static com.bondprecision.TestBonds.assertClose;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Prices checked against values derived independently of the engine: closed forms, hand
 * calculations, and double-precision formulas written separately in the test.
 */
class PricingReferenceTest {

    private static final MathContext MC = new MathContext(40);
    private final BondPricer pricer = new BondPricer(HolidayCalendar.WEEKENDS_ONLY);

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    void parBondOnCouponDatePricesAtExactly100() {
        // Precondition: coupon rate == yield, settlement on a nominal coupon date, regular periods,
        // and a regular coupon of face*rate/f (ICMA and 30/360 alike).
        for (DayCountConvention dc : new DayCountConvention[]{DayCountConvention.ACT_ACT_ICMA,
                DayCountConvention.THIRTY_360_BOND_BASIS}) {
            Bond b = TestBonds.bond("2026-01-15", "2031-01-15", "0.06", Frequency.SEMI_ANNUAL, "100", dc,
                    BusinessDayConvention.UNADJUSTED, false);
            Valuation v = pricer.priceFromYield(b, d("2027-01-15"), new BigDecimal("0.06"));
            assertClose(new BigDecimal("100"), v.dirtyPer100(), "1e-30", dc + " par dirty");
            assertEquals(0, v.accruedAmount().signum(), "no accrued on coupon date");
            assertEquals(8, v.cashFlows().size(), "coupon paid on settlement date is excluded");
        }
    }

    @Test
    void zeroCouponOnGridMatchesClosedFormForDeclaredCompounding() {
        Bond annual = TestBonds.icma("2025-06-15", "2035-06-15", "0", Frequency.ANNUAL);
        BigDecimal expectedAnnual = new BigDecimal("100").divide(new BigDecimal("1.05").pow(8), MC);
        assertClose(expectedAnnual, pricer.priceFromYield(annual, d("2027-06-15"), new BigDecimal("0.05")).dirtyPer100(),
                "1e-30", "annual zero");

        // Same instrument, semi-annual yield convention: 16 half-year periods at 2.5%
        Bond semi = TestBonds.icma("2025-06-15", "2035-06-15", "0", Frequency.SEMI_ANNUAL);
        Valuation v = pricer.priceFromYield(semi, d("2027-06-15"), new BigDecimal("0.05"));
        BigDecimal expectedSemi = new BigDecimal("100").divide(new BigDecimal("1.025").pow(16), MC);
        assertClose(expectedSemi, v.dirtyPer100(), "1e-30", "semi zero");
        assertClose(new BigDecimal("8"), v.macaulayYears(), "1e-30", "zero-coupon Macaulay = time to maturity");
        assertEquals(1, v.cashFlows().size());
    }

    @Test
    void zeroCouponOffGridUsesIcmaFraction() {
        Bond semi = TestBonds.icma("2025-06-15", "2035-06-15", "0", Frequency.SEMI_ANNUAL);
        // prev nominal 2027-06-15, next 2027-12-15 (183 days); settlement 2027-08-01 leaves 136 days;
        // then 15 full half-years to 2035-06-15.
        double t = 136.0 / 183.0 + 15;
        double expected = 100 / Math.pow(1.025, t);
        assertClose(expected, pricer.priceFromYield(semi, d("2027-08-01"), new BigDecimal("0.05")).dirtyPer100(),
                1e-11, "off-grid zero");
    }

    @Test
    void handComputedAccruedInterest() {
        // 7.10% semi ICMA. Previous coupon 2026-09-15, next 2027-03-15 (181 days), 84 days accrued.
        Bond b = TestBonds.icma("2024-03-15", "2029-03-15", "0.0710", Frequency.SEMI_ANNUAL);
        Valuation v = pricer.priceFromYield(b, d("2026-12-08"), new BigDecimal("0.0725"));
        BigDecimal expected = new BigDecimal("3.55").multiply(new BigDecimal("84")).divide(new BigDecimal("181"), MC);
        assertClose(expected, v.accruedPer100(), "1e-35", "accrued");
        assertEquals(new BigDecimal("1.647513812"), v.publish().accruedInterest());
    }

    /**
     * Regression for AI defect #1 (Phase 1 proposal): w = DCF(settle,next)/DCF(prev,next) with
     * prev = issue gives w = 1 at issuance of a short stub. The correct ICMA exponent measures
     * against the nominal reference period: w = 59/181.
     */
    @Test
    void shortFirstStubSettledAtIssueUsesNominalReferenceTiming() {
        Bond b = TestBonds.icma("2026-01-15", "2028-03-15", "0.08", Frequency.SEMI_ANNUAL);
        PricingContext ctx = pricer.context(b, d("2026-01-15"));
        BigDecimal expectedW = new BigDecimal(59).divide(new BigDecimal(181), MC);
        assertClose(expectedW, ctx.firstPeriodFraction(), "1e-38", "w");
        assertEquals(0, ctx.accruedAmount().signum());

        // Independent derivation, per 100 face: v = 1.035
        // flows: stub 4*59/181 at w; 4 at w+1, w+2, w+3; 104 at w+4
        double w = 59.0 / 181.0;
        double v = 1.035;
        double stub = 4.0 * 59.0 / 181.0;
        double expected = stub * Math.pow(v, -w) + 4 * Math.pow(v, -(w + 1)) + 4 * Math.pow(v, -(w + 2))
                + 4 * Math.pow(v, -(w + 3)) + 104 * Math.pow(v, -(w + 4));
        Valuation val = ctx.value(new BigDecimal("0.07"));
        assertClose(expected, val.dirtyPer100(), 1e-11, "stub dirty price");

        double faultyW1 = stub * Math.pow(v, -1) + 4 * Math.pow(v, -2) + 4 * Math.pow(v, -3)
                + 4 * Math.pow(v, -4) + 104 * Math.pow(v, -5);
        assertTrue(Math.abs(faultyW1 - val.dirtyPer100().doubleValue()) > 1.0,
                "engine must not reproduce the faulty full-period discount");
    }

    @Test
    void shortStubMidPeriodAccruesFromIssue() {
        Bond b = TestBonds.icma("2026-01-15", "2028-03-15", "0.08", Frequency.SEMI_ANNUAL);
        // settle 2026-02-15: 31 days accrued of reference period 181 days; 28 days to 2026-03-15
        PricingContext ctx = pricer.context(b, d("2026-02-15"));
        assertClose(new BigDecimal(4 * 31).divide(new BigDecimal(181), MC), ctx.accruedAmount(), "1e-36", "stub accrued");
        assertClose(new BigDecimal(28).divide(new BigDecimal(181), MC), ctx.firstPeriodFraction(), "1e-38", "w");
    }

    @Test
    void faceValueScalesMoneyButNotNormalizedPrice() {
        BigDecimal y = new BigDecimal("0.0683");
        LocalDate s = d("2026-12-08");
        Valuation base = null;
        for (String face : new String[]{"100", "1000000", "12345.67"}) {
            Bond b = TestBonds.bond("2024-03-15", "2029-03-15", "0.0710", Frequency.SEMI_ANNUAL, face,
                    DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED, false);
            Valuation v = pricer.priceFromYield(b, s, y);
            if (base == null) {
                base = v;
                continue;
            }
            assertClose(base.dirtyPer100(), v.dirtyPer100(), "1e-30", "per-100 dirty invariant to face " + face);
            assertClose(base.accruedPer100(), v.accruedPer100(), "1e-30", "per-100 accrued invariant to face " + face);
            BigDecimal scale = new BigDecimal(face).divide(new BigDecimal("100"), MC);
            assertClose(base.dirtyAmount().multiply(scale, MC), v.dirtyAmount(), "1e-25", "money PV scales with face");
            assertEquals(v.publish().dirtyPrice(), base.publish().dirtyPrice());
        }
    }

    @Test
    void thirty360AccruedHandComputed() {
        // 6% semi 30/360, prev coupon 2026-01-31 (EOM bond), settle 2026-03-15:
        // D1 = 31 -> 30; days = 30*(3-1) + (15-30) = 45; accrued per 100 = 6 * 45/360 = 0.75
        Bond b = TestBonds.bond("2025-07-31", "2030-07-31", "0.06", Frequency.SEMI_ANNUAL, "100",
                DayCountConvention.THIRTY_360_BOND_BASIS, BusinessDayConvention.UNADJUSTED, true);
        Valuation v = pricer.priceFromYield(b, d("2026-03-15"), new BigDecimal("0.06"));
        assertClose(new BigDecimal("0.75"), v.accruedPer100(), "1e-36", "30/360 accrued");
        assertEquals(ChronoUnit.MONTHS.between(d("2026-01-31"), d("2030-07-31")) / 6, v.cashFlows().size());
    }
}
