package com.bondprecision.pricing;

import com.bondprecision.TestBonds;
import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;
import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.Frequency;
import com.bondprecision.domain.PricingException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Randomized (seeded, reproducible) invariants on unseen generated instruments. */
class PricingInvariantTest {

    private static final MathContext MC = new MathContext(40);
    private static final int CASES = 300;
    private final BondPricer pricer = new BondPricer(HolidayCalendar.WEEKENDS_ONLY);

    private record Case(Bond bond, LocalDate settle, BigDecimal yield) {
    }

    private static Case randomCase(Random rnd, int i, DayCountConvention forcedDc) {
        Frequency f = Frequency.values()[rnd.nextInt(4)];
        DayCountConvention dc = forcedDc != null ? forcedDc
                : DayCountConvention.values()[rnd.nextInt(DayCountConvention.values().length)];
        LocalDate issue = LocalDate.of(2015, 1, 1).plusDays(rnd.nextInt(4000));
        LocalDate maturity = issue.plusDays(60 + rnd.nextInt(365 * 30));
        BigDecimal coupon = rnd.nextInt(10) == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(rnd.nextInt(1500), 4);                    // 0% .. 14.99%
        Bond b = new Bond("R" + i, issue, maturity, coupon, f, BigDecimal.valueOf(100 + rnd.nextInt(1_000_000)),
                BigDecimal.valueOf(100), dc, BusinessDayConvention.UNADJUSTED, rnd.nextBoolean());
        LocalDate settle = issue.plusDays(rnd.nextInt((int) ChronoUnit.DAYS.between(issue, maturity)));
        BigDecimal y = BigDecimal.valueOf(rnd.nextInt(2000) - 100, 4);         // -1% .. 18.99%
        return new Case(b, settle, y);
    }

    /** Independent double-precision ICMA pricer for bonds issued on the nominal grid. */
    private static double referenceIcmaDirtyPer100(Bond b, LocalDate settle, double y) {
        int m = 12 / b.frequency().perYear();
        double f = b.frequency().perYear();
        LocalDate next = b.maturityDate();
        int k = 0;
        while (b.maturityDate().minusMonths((long) (k + 1) * m).isAfter(settle)) {
            k++;
        }
        next = b.maturityDate().minusMonths((long) k * m);
        LocalDate prev = b.maturityDate().minusMonths((long) (k + 1) * m);
        double w = (double) ChronoUnit.DAYS.between(settle, next) / ChronoUnit.DAYS.between(prev, next);
        double c = 100 * b.couponRate().doubleValue() / f;
        double v = 1 + y / f;
        double pv = 0;
        for (int i = 0; i <= k; i++) {
            pv += (c + (i == k ? 100 : 0)) * Math.pow(v, -(w + i));
        }
        return pv;
    }

    @Test
    void agreesWithIndependentDoubleReferenceOnRandomBonds() {
        Random rnd = new Random(20261206);
        int checked = 0;
        for (int i = 0; i < CASES; i++) {
            Case c = randomCase(rnd, i, DayCountConvention.ACT_ACT_ICMA);
            // put issue on the nominal grid so the reference needs no stub logic
            int m = c.bond.frequency().monthsPerPeriod();
            long periods = ChronoUnit.MONTHS.between(c.bond.issueDate(), c.bond.maturityDate()) / m + 1;
            LocalDate issue = c.bond.maturityDate().minusMonths(periods * m);
            Bond b = new Bond(c.bond.id(), issue, c.bond.maturityDate(), c.bond.couponRate(), c.bond.frequency(),
                    BigDecimal.valueOf(100), BigDecimal.valueOf(100), DayCountConvention.ACT_ACT_ICMA,
                    BusinessDayConvention.UNADJUSTED, false);
            LocalDate settle = c.settle.isBefore(issue) ? issue : c.settle;
            double expected = referenceIcmaDirtyPer100(b, settle, c.yield.doubleValue());
            BigDecimal actual = pricer.priceFromYield(b, settle, c.yield).dirtyPer100();
            TestBonds.assertClose(expected, actual, 1e-9 * Math.max(1, expected), "case " + i);
            checked++;
        }
        assertEquals(CASES, checked);
    }

    @Test
    void publishedDirtyEqualsCleanPlusAccruedExactly() {
        Random rnd = new Random(11);
        for (int i = 0; i < CASES; i++) {
            Case c = randomCase(rnd, i, null);
            Valuation.Published p = pricer.priceFromYield(c.bond, c.settle, c.yield).publish();
            assertEquals(0, p.dirtyPrice().compareTo(p.cleanPrice().add(p.accruedInterest())), "per-100 identity " + i);
            assertEquals(0, p.dirtyAmount().compareTo(p.cleanAmount().add(p.accruedAmount())), "money identity " + i);
        }
    }

    @Test
    void icmaAccruedIsWithinCurrentCoupon() {
        Random rnd = new Random(12);
        for (int i = 0; i < CASES; i++) {
            Case c = randomCase(rnd, i, DayCountConvention.ACT_ACT_ICMA);
            Valuation v = pricer.priceFromYield(c.bond, c.settle, c.yield);
            BigDecimal firstCoupon = v.cashFlows().get(0).coupon();
            assertTrue(v.accruedAmount().signum() >= 0, "accrued >= 0");
            assertTrue(v.accruedAmount().compareTo(firstCoupon) < 0 || firstCoupon.signum() == 0, "accrued < coupon");
        }
    }

    /** Preconditions hold for every generated bond: all cash flows >= 0, redemption > 0, all t > 0. */
    @Test
    void priceStrictlyDecreasingConvexAndDurationMatchesFiniteDifference() {
        Random rnd = new Random(13);
        BigDecimal h = new BigDecimal("1e-12");
        for (int i = 0; i < CASES; i++) {
            Case c = randomCase(rnd, i, null);
            PricingContext ctx = pricer.context(c.bond, c.settle);
            Valuation mid = ctx.value(c.yield);
            BigDecimal up = ctx.value(c.yield.add(h)).dirtyAmount();
            BigDecimal down = ctx.value(c.yield.subtract(h)).dirtyAmount();
            assertTrue(down.compareTo(mid.dirtyAmount()) > 0 && mid.dirtyAmount().compareTo(up) > 0, "monotone " + i);
            assertTrue(mid.convexity().signum() > 0, "convexity > 0 " + i);
            BigDecimal fdDuration = down.subtract(up).divide(h.multiply(BigDecimal.TWO).multiply(mid.dirtyAmount()), MC);
            TestBonds.assertClose(mid.modifiedDuration(), fdDuration, "1e-15", "duration FD " + i);
            BigDecimal v = BigDecimal.ONE.add(c.yield.divide(c.bond.frequency().perYearDecimal(), MC));
            TestBonds.assertClose(mid.macaulayYears(), mid.modifiedDuration().multiply(v, MC), "1e-30", "Mac = Mod * v");
        }
    }

    /** Internal precision: no output rounding involved. */
    @Test
    void yieldRoundTripAtInternalPrecision() {
        Random rnd = new Random(14);
        for (int i = 0; i < 150; i++) {
            Case c = randomCase(rnd, i, null);
            PricingContext ctx = pricer.context(c.bond, c.settle);
            BigDecimal clean = ctx.value(c.yield).cleanPer100();
            BigDecimal solved = YieldSolver.solveFromCleanPer100(ctx, clean);
            TestBonds.assertClose(c.yield, solved, "1e-25", "internal round trip " + i);
        }
    }

    /**
     * Published precision: the clean price is rounded to 1e-9 per 100, i.e. it is uncertain by up
     * to 0.5e-9. The recovered yield can then be off by up to 0.5e-9 / |dP/dy| (first order).
     * We allow 2x that bound, plus solver tolerance. Regression for AI defect #2.
     */
    @Test
    void yieldRecoveryFromPublishedPriceWithinRoundingImpliedTolerance() {
        Random rnd = new Random(15);
        BigDecimal halfUlp = new BigDecimal("0.5e-9");
        for (int i = 0; i < 150; i++) {
            Case c = randomCase(rnd, i, null);
            PricingContext ctx = pricer.context(c.bond, c.settle);
            Valuation v = ctx.value(c.yield);
            BigDecimal publishedClean = v.publish().cleanPrice();
            BigDecimal slopePer100 = v.modifiedDuration().multiply(v.dirtyPer100(), MC);   // |dP/dy| per 100
            BigDecimal tol = halfUlp.divide(slopePer100, MC).multiply(BigDecimal.TWO).add(new BigDecimal("1e-25"));
            BigDecimal solved = YieldSolver.solveFromCleanPer100(ctx, publishedClean);
            assertTrue(solved.subtract(c.yield).abs().compareTo(tol) <= 0,
                    "case " + i + ": |dy| = " + solved.subtract(c.yield).abs() + " > " + tol);
        }
    }

    @Test
    void ambiguousSettlementBetweenNominalAndPaymentDateIsRejected() {
        LocalDate saturday = LocalDate.of(2030, 6, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        Bond b = TestBonds.bond(saturday.minusYears(5).toString(), saturday.plusYears(2).toString(), "0.06",
                Frequency.ANNUAL, "100", DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.FOLLOWING, false);
        LocalDate monday = saturday.plusDays(2);
        PricingException ex = assertThrows(PricingException.class,
                () -> pricer.priceFromYield(b, saturday.plusDays(1), new BigDecimal("0.05")));
        assertEquals(ErrorCode.AMBIGUOUS_SETTLEMENT, ex.code());
        // On the payment date itself the coupon belongs to the seller: excluded, accrual restarted.
        Valuation v = pricer.priceFromYield(b, monday, new BigDecimal("0.05"));
        assertEquals(2, v.cashFlows().size());
        assertTrue(v.accruedAmount().signum() > 0);
        // On the nominal date: excluded, zero accrued, no double count.
        Valuation onNominal = pricer.priceFromYield(b, saturday, new BigDecimal("0.05"));
        assertEquals(2, onNominal.cashFlows().size());
        assertEquals(0, onNominal.accruedAmount().signum());
    }

    @Test
    void paymentRolledBeforeNominalDateIsRejectedInsideTheGap() {
        // 2026-05-31 is a Sunday; MODIFIED_FOLLOWING pays Fri 2026-05-29. Settling 2026-05-30 would
        // otherwise count a coupon already paid to the seller.
        Bond b = TestBonds.bond("2025-05-31", "2028-05-31", "0.06", Frequency.ANNUAL, "100",
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.MODIFIED_FOLLOWING, false);
        PricingException ex = assertThrows(PricingException.class,
                () -> pricer.priceFromYield(b, LocalDate.parse("2026-05-30"), new BigDecimal("0.05")));
        assertEquals(ErrorCode.AMBIGUOUS_SETTLEMENT, ex.code());
    }

    @Test
    void invalidInputsFailWithTypedErrors() {
        assertCode(ErrorCode.INVALID_BOND, () -> TestBonds.icma("2030-01-01", "2029-01-01", "0.05", Frequency.ANNUAL));
        assertCode(ErrorCode.INVALID_BOND, () -> TestBonds.icma("2020-01-01", "2029-01-01", "-0.01", Frequency.ANNUAL));
        assertCode(ErrorCode.INVALID_BOND, () -> TestBonds.icma("2020-01-01", "2029-01-01", "1.5", Frequency.ANNUAL));
        assertCode(ErrorCode.INVALID_BOND, () -> TestBonds.bond("2020-01-01", "2029-01-01", "0.05", Frequency.ANNUAL,
                "0", DayCountConvention.ACT_360, BusinessDayConvention.UNADJUSTED, false));
        assertCode(ErrorCode.INVALID_BOND, () -> TestBonds.icma("2020-01-01", "2121-01-02", "0.05", Frequency.ANNUAL));
        assertCode(ErrorCode.INVALID_FIELD, () -> Frequency.ofPerYear(3));

        Bond b = TestBonds.icma("2020-01-01", "2029-01-01", "0.05", Frequency.SEMI_ANNUAL);
        assertCode(ErrorCode.SETTLEMENT_OUT_OF_RANGE, () -> pricer.priceFromYield(b, LocalDate.parse("2019-12-31"), BigDecimal.ONE));
        assertCode(ErrorCode.SETTLEMENT_OUT_OF_RANGE, () -> pricer.priceFromYield(b, LocalDate.parse("2029-01-01"), BigDecimal.ONE));
        assertCode(ErrorCode.YIELD_OUT_OF_DOMAIN, () -> pricer.priceFromYield(b, LocalDate.parse("2025-01-01"), new BigDecimal("-2")));
        assertCode(ErrorCode.YIELD_OUT_OF_DOMAIN, () -> pricer.priceFromYield(b, LocalDate.parse("2025-01-01"), new BigDecimal("10.5")));
        PricingContext ctx = pricer.context(b, LocalDate.parse("2025-01-01"));
        // Above the price at the lowest solver yield (1 + y/f = 0.1): ~100 * 10^16 for 16 half-years.
        assertCode(ErrorCode.PRICE_NOT_ATTAINABLE, () -> YieldSolver.solveFromCleanPer100(ctx, new BigDecimal("1e30")));
        assertCode(ErrorCode.PRICE_NOT_ATTAINABLE, () -> YieldSolver.solveFromCleanPer100(ctx, new BigDecimal("1e-9")));
    }

    @Test
    void fastScenarioPathEqualsFullValuation() {
        Random rnd = new Random(16);
        for (int i = 0; i < 100; i++) {
            Case c = randomCase(rnd, i, null);
            PricingContext ctx = pricer.context(c.bond, c.settle);
            assertEquals(0, ctx.value(c.yield).dirtyAmount().compareTo(ctx.dirtyAmount(c.yield)), "case " + i);
            TestBonds.assertClose(ctx.value(c.yield).cleanPer100(), ctx.cleanPer100(c.yield), "1e-30", "clean " + i);
        }
    }

    @Test
    void extremeButValidYieldsStayFinite() {
        Bond b = TestBonds.icma("2020-01-01", "2060-01-01", "0.05", Frequency.MONTHLY);
        for (String y : new String[]{"-0.5", "0", "9.99"}) {
            Valuation v = pricer.priceFromYield(b, LocalDate.parse("2021-03-17"), new BigDecimal(y));
            assertTrue(v.dirtyAmount().signum() > 0, y);
        }
    }

    private static void assertCode(ErrorCode expected, org.junit.jupiter.api.function.Executable e) {
        PricingException ex = assertThrows(PricingException.class, e);
        assertEquals(expected, ex.code(), ex.getMessage());
    }
}
