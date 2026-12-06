package com.bondprecision.schedule;

import com.bondprecision.TestBonds;
import com.bondprecision.convention.BusinessDayConvention;
import com.bondprecision.convention.DayCountConvention;
import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.CouponPeriod;
import com.bondprecision.domain.Frequency;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleGeneratorTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static List<LocalDate> nominalEnds(Bond b) {
        return ScheduleGenerator.generate(b, HolidayCalendar.WEEKENDS_ONLY).stream()
                .map(CouponPeriod::accrualEnd).toList();
    }

    @Test
    void endOfMonthRuleSnapsEveryDateIncludingLeapFebruary() {
        Bond b = TestBonds.bond("2027-02-28", "2030-02-28", "0.05", Frequency.SEMI_ANNUAL, "100",
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED, true);
        assertEquals(List.of(d("2027-08-31"), d("2028-02-29"), d("2028-08-31"), d("2029-02-28"),
                d("2029-08-31"), d("2030-02-28")), nominalEnds(b));
    }

    @Test
    void anchoredToMaturityNoDayOfMonthDrift() {
        // Repeated subtraction would give 2030-02-28 -> 2029-08-28 (drift). Anchoring keeps the 31st.
        Bond b = TestBonds.bond("2028-08-31", "2030-08-31", "0.05", Frequency.SEMI_ANNUAL, "100",
                DayCountConvention.ACT_ACT_ICMA, BusinessDayConvention.UNADJUSTED, false);
        assertEquals(List.of(d("2029-02-28"), d("2029-08-31"), d("2030-02-28"), d("2030-08-31")), nominalEnds(b));
        assertTrue(ScheduleGenerator.generate(b, HolidayCalendar.WEEKENDS_ONLY).stream().allMatch(CouponPeriod::isRegular));
    }

    @Test
    void leapDayMaturityAnnualReturnsToLeapDay() {
        Bond b = TestBonds.icma("2027-02-28", "2032-02-29", "0.05", Frequency.ANNUAL);
        assertEquals(List.of(d("2028-02-29"), d("2029-02-28"), d("2030-02-28"), d("2031-02-28"), d("2032-02-29")),
                nominalEnds(b));
    }

    @Test
    void shortFirstStubKeepsNominalReferencePeriod() {
        Bond b = TestBonds.icma("2026-01-15", "2028-03-15", "0.08", Frequency.SEMI_ANNUAL);
        List<CouponPeriod> s = ScheduleGenerator.generate(b, HolidayCalendar.WEEKENDS_ONLY);
        assertEquals(5, s.size());
        CouponPeriod first = s.get(0);
        assertEquals(d("2026-01-15"), first.accrualStart());
        assertEquals(d("2025-09-15"), first.refStart());
        assertEquals(d("2026-03-15"), first.refEnd());
        assertFalse(first.isRegular());
        assertTrue(s.subList(1, 5).stream().allMatch(CouponPeriod::isRegular));
    }

    @Test
    void modifiedFollowingStaysInMonthAndHolidaysAreHonoured() {
        // 2026-05-31 is a Sunday: FOLLOWING -> 2026-06-01 crosses the month, so MODIFIED_FOLLOWING -> Fri 2026-05-29
        assertEquals(d("2026-06-01"), BusinessDayConvention.FOLLOWING.adjust(d("2026-05-31"), HolidayCalendar.WEEKENDS_ONLY));
        assertEquals(d("2026-05-29"), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(d("2026-05-31"), HolidayCalendar.WEEKENDS_ONLY));
        HolidayCalendar cal = new HolidayCalendar(Set.of(d("2026-05-29")));
        assertEquals(d("2026-05-28"), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(d("2026-05-31"), cal));
        assertEquals(d("2026-05-28"), BusinessDayConvention.PRECEDING.adjust(d("2026-05-31"), cal));
    }

    @Test
    void randomizedScheduleInvariants() {
        Random rnd = new Random(42);
        Frequency[] fs = Frequency.values();
        BusinessDayConvention[] bdcs = BusinessDayConvention.values();
        for (int i = 0; i < 2000; i++) {
            LocalDate issue = d("2015-01-01").plusDays(rnd.nextInt(5000));
            LocalDate maturity = issue.plusDays(30 + rnd.nextInt(365 * 40));
            Bond b = new Bond("R" + i, issue, maturity, new java.math.BigDecimal("0.05"), fs[rnd.nextInt(4)],
                    java.math.BigDecimal.TEN, java.math.BigDecimal.valueOf(100), DayCountConvention.ACT_ACT_ICMA,
                    bdcs[rnd.nextInt(bdcs.length)], rnd.nextBoolean());
            List<CouponPeriod> s = ScheduleGenerator.generate(b, HolidayCalendar.WEEKENDS_ONLY);
            assertFalse(s.isEmpty());
            assertEquals(issue, s.get(0).accrualStart(), "first accrual starts at issue");
            assertFalse(s.get(0).refStart().isAfter(issue));
            assertEquals(maturity, s.get(s.size() - 1).accrualEnd(), "last accrual ends at maturity");
            for (int k = 0; k < s.size(); k++) {
                CouponPeriod p = s.get(k);
                assertTrue(p.accrualStart().isBefore(p.accrualEnd()));
                assertEquals(p.accrualEnd(), p.refEnd());
                if (k > 0) {
                    assertEquals(s.get(k - 1).accrualEnd(), p.accrualStart(), "contiguous accrual");
                    assertTrue(p.isRegular(), "only the first period may be a stub");
                }
                if (b.businessDayConvention() != BusinessDayConvention.UNADJUSTED) {
                    assertTrue(HolidayCalendar.WEEKENDS_ONLY.isBusinessDay(p.paymentDate()));
                }
                if (b.businessDayConvention() == BusinessDayConvention.MODIFIED_FOLLOWING) {
                    assertEquals(p.accrualEnd().getMonth(), p.paymentDate().getMonth());
                }
            }
        }
    }
}
