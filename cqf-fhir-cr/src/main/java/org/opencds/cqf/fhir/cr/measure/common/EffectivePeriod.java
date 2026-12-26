package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.YearMonth;
import org.opencds.cqf.cql.engine.runtime.Date;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;

/**
 * The dates that a measure says its content is for. If its CQL has no "Measurement Period" parameter,
 * the period is fixed in the CQL, and these dates are how the measure says which it is.
 *
 * @param start the first day
 * @param end the last day
 */
public record EffectivePeriod(LocalDate start, LocalDate end) implements Serializable {

    /**
     * @param start as FHIR writes it, to any precision
     * @param end as FHIR writes it, to any precision
     * @return null unless there are both
     */
    @Nullable
    public static EffectivePeriod of(@Nullable String start, @Nullable String end) {
        return start == null || end == null ? null : new EffectivePeriod(firstDay(start), lastDay(end));
    }

    public Interval toInterval() {
        return new Interval(new Date(start), true, new Date(end), true);
    }

    /** By day, because a request has a time zone and the measure's CQL may not. */
    boolean isSameDays(Interval requested) {
        return requested.getStart() instanceof DateTime first
                && requested.getEnd() instanceof DateTime last
                && start.equals(first.getDateTime().toLocalDate())
                && end.equals(last.getDateTime().toLocalDate());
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
