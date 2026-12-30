package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.time.LocalDate;
import java.time.YearMonth;
import org.opencds.cqf.cql.engine.runtime.Date;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;

/** Between the FHIR and CQL forms of an {@link EffectivePeriod}. */
public final class EffectivePeriods {

    private EffectivePeriods() {}

    /**
     * @param start as FHIR writes it, to any precision
     * @param end as FHIR writes it, to any precision
     * @return null unless there are both
     */
    @Nullable
    public static EffectivePeriod of(@Nullable String start, @Nullable String end) {
        return start == null || end == null
                ? null
                : new EffectivePeriod(firstDay(start).toString(), lastDay(end).toString());
    }

    @Nullable
    static Interval toInterval(@Nullable EffectivePeriod period) {
        return period == null
                ? null
                : new Interval(
                        new Date(LocalDate.parse(period.start())), true, new Date(LocalDate.parse(period.end())), true);
    }

    /** By day, because a request has a time zone and the measure's CQL may not. */
    static boolean isSameDays(Interval effective, Interval requested) {
        return isSameDay(effective.getStart(), requested.getStart())
                && isSameDay(effective.getEnd(), requested.getEnd());
    }

    private static boolean isSameDay(Object day, Object time) {
        return time instanceof DateTime dateTime
                && day instanceof Date date
                && dateTime.getDateTime().toLocalDate().equals(date.getDate());
    }

    private static LocalDate firstDay(String date) {
        return switch (date.length()) {
            case 4 -> LocalDate.of(Integer.parseInt(date), 1, 1);
            case 7 -> YearMonth.parse(date).atDay(1);
            default -> LocalDate.parse(date.substring(0, 10));
        };
    }

    private static LocalDate lastDay(String date) {
        return switch (date.length()) {
            case 4 -> LocalDate.of(Integer.parseInt(date), 12, 31);
            case 7 -> YearMonth.parse(date).atEndOfMonth();
            default -> LocalDate.parse(date.substring(0, 10));
        };
    }
}
