package com.bondprecision.schedule;

import com.bondprecision.convention.HolidayCalendar;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.CouponPeriod;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds the coupon schedule by rolling backward from maturity.
 *
 * <p>Anchoring: nominal date k is computed directly as {@code maturity - k * monthsPerPeriod}.
 * It is never derived from the previous (possibly clamped or adjusted) date. This prevents
 * day-of-month drift such as Aug-31, Feb-28, Aug-28.
 *
 * <p>Stubs: if the issue date is not on the nominal grid, the first period is a SHORT stub
 * [issue, firstNominalDate] whose reference period is the regular period that contains the issue
 * date. Long first stubs and explicit first-coupon dates are not supported, so they cannot occur.
 */
public final class ScheduleGenerator {

    private ScheduleGenerator() {
    }

    public static List<CouponPeriod> generate(Bond bond, HolidayCalendar calendar) {
        List<LocalDate> nominal = nominalDatesAscending(bond);
        List<CouponPeriod> periods = new ArrayList<>(nominal.size() - 1);
        for (int i = 1; i < nominal.size(); i++) {
            LocalDate refStart = nominal.get(i - 1);
            LocalDate refEnd = nominal.get(i);
            LocalDate accrualStart = refStart.isBefore(bond.issueDate()) ? bond.issueDate() : refStart;
            LocalDate payment = bond.businessDayConvention().adjust(refEnd, calendar);
            periods.add(new CouponPeriod(accrualStart, refEnd, refStart, refEnd, payment));
        }
        return List.copyOf(periods);
    }

    /** Nominal dates n0 <= issue < n1 < ... < nK = maturity. */
    static List<LocalDate> nominalDatesAscending(Bond bond) {
        LocalDate maturity = bond.maturityDate();
        int step = bond.frequency().monthsPerPeriod();
        boolean snapToMonthEnd = bond.endOfMonth() && isMonthEnd(maturity);
        List<LocalDate> dates = new ArrayList<>();
        for (int k = 0; ; k++) {
            LocalDate d = maturity.minusMonths((long) k * step);
            if (snapToMonthEnd) {
                d = d.with(TemporalAdjusters.lastDayOfMonth());
            }
            dates.add(d);
            if (!d.isAfter(bond.issueDate())) {
                break;
            }
        }
        Collections.reverse(dates);
        return dates;
    }

    static boolean isMonthEnd(LocalDate d) {
        return d.getDayOfMonth() == d.lengthOfMonth();
    }
}
