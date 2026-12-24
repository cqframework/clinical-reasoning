package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Precision;

/**
 * What to evaluate for every subject. It has names and values but nothing compiled, so it can be made
 * once and sent to every process that evaluates subjects. There, a {@link MeasureSession} finds what it
 * names.
 *
 * @param period the one that was asked for, or null for the default of the CQL
 * @param evaluationDateTime what {@code Now()} is for every subject, wherever they are evaluated
 * @param parameters those of the request, in the form of the FHIR version that made the plan
 * @param evalType the kind of report, which decides what is kept of each subject
 */
public record EvaluationPlan(
        List<PlannedMeasure> measures,
        @Nullable PlannedPeriod period,
        String evaluationDateTime,
        @Nullable Serializable parameters,
        MeasureEvalType evalType,
        SupportingEvidenceMode evidenceMode)
        implements Serializable {

    /** @param library the name of the measure's library */
    public record PlannedMeasure(MeasureDef definition, String library) implements Serializable {}

    public EvaluationPlan {
        measures = List.copyOf(measures);
    }

    /** @param period of {@link DateTime}s, or null for the default of the CQL */
    public static EvaluationPlan of(
            List<PlannedMeasure> measures,
            @Nullable Interval period,
            @Nullable Serializable parameters,
            MeasureEvalType evalType,
            SupportingEvidenceMode evidenceMode) {
        var now = MeasureProcessorTimeUtils.getZonedTimeZoneForEval(period);
        return new EvaluationPlan(
                measures,
                period == null ? null : PlannedPeriod.of(period),
                (now == null ? ZonedDateTime.now() : now).toString(),
                parameters,
                evalType,
                evidenceMode);
    }

    /** A closed interval, as ISO 8601 date times with an offset. */
    public record PlannedPeriod(String start, String end, String precision) implements Serializable {

        static PlannedPeriod of(Interval interval) {
            var start = (DateTime) interval.getLow();
            var end = (DateTime) interval.getHigh();
            return new PlannedPeriod(
                    start.getDateTime().toString(),
                    end.getDateTime().toString(),
                    start.getPrecision().name());
        }

        public Interval toInterval() {
            return new Interval(dateTime(start), true, dateTime(end), true);
        }

        private DateTime dateTime(String text) {
            return new DateTime(OffsetDateTime.parse(text), Precision.valueOf(precision));
        }
    }
}
