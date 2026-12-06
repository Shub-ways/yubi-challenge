package com.bondprecision.convention;

import java.time.LocalDate;

/** Rolls a nominal payment date onto a business day. Accrual dates are never adjusted. */
public enum BusinessDayConvention {
    UNADJUSTED,
    FOLLOWING,
    MODIFIED_FOLLOWING,
    PRECEDING;

    /** Upper bound on consecutive non-business days, guards against a malformed calendar. */
    private static final int MAX_ROLL_DAYS = 31;

    public LocalDate adjust(LocalDate date, HolidayCalendar calendar) {
        return switch (this) {
            case UNADJUSTED -> date;
            case FOLLOWING -> roll(date, calendar, 1);
            case PRECEDING -> roll(date, calendar, -1);
            case MODIFIED_FOLLOWING -> {
                LocalDate following = roll(date, calendar, 1);
                yield following.getMonth() == date.getMonth() ? following : roll(date, calendar, -1);
            }
        };
    }

    private static LocalDate roll(LocalDate date, HolidayCalendar calendar, int step) {
        LocalDate d = date;
        for (int i = 0; i <= MAX_ROLL_DAYS; i++) {
            if (calendar.isBusinessDay(d)) {
                return d;
            }
            d = d.plusDays(step);
        }
        throw new IllegalStateException("no business day within " + MAX_ROLL_DAYS + " days of " + date);
    }
}
