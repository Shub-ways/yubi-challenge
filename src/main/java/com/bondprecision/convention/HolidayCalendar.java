package com.bondprecision.convention;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Set;

/**
 * Saturday/Sunday weekends plus an explicit, user-supplied holiday set. No market calendar is
 * built in: an embedded exchange calendar would be an unverifiable lookup table.
 */
public final class HolidayCalendar {

    public static final HolidayCalendar WEEKENDS_ONLY = new HolidayCalendar(Set.of());

    private final Set<LocalDate> holidays;

    public HolidayCalendar(Collection<LocalDate> holidays) {
        this.holidays = Set.copyOf(holidays);
    }

    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY && !holidays.contains(date);
    }

    public int holidayCount() {
        return holidays.size();
    }
}
