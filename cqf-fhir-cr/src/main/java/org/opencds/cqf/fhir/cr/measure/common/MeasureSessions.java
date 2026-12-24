package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Precision;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.LibraryEngine;
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan.PlannedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan.PlannedPeriod;

/** Makes plans, and opens sessions for them that evaluate CQL through a {@link LibraryEngine}. */
public final class MeasureSessions {

    private MeasureSessions() {}

    /** @param period of {@link DateTime}s, or null for the default of the CQL */
    public static CqlPlan plan(
            List<PlannedMeasure> measures, @Nullable Interval period, @Nullable Serializable parameters) {
        var now = MeasureProcessorTimeUtils.getZonedTimeZoneForEval(period);
        return new CqlPlan(
                List.copyOf(measures),
                period == null ? null : toPlanned(period),
                (now == null ? ZonedDateTime.now() : now).toString(),
                parameters);
    }

    /**
     * Finds what the plan names.
     *
     * @param engine with the subjects' data
     * @param parameters the plan's, as values for CQL
     */
    public static MeasureSession open(
            CqlPlan plan, CqlEngine engine, LibraryEngine libraryEngine, Map<String, Object> parameters) {
        var requested = periodOf(plan);
        var libraries = plan.measures().stream()
                .map(measure -> new VersionedIdentifier().withId(measure.library()))
                .toList();
        var periods = new LibraryPeriods(
                requested,
                engine,
                libraries.stream().distinct().toList(),
                plan.definitions().stream()
                        .map(measure -> Objects.requireNonNullElse(measure.url(), "Unknown Measure URL"))
                        .toList(),
                parameters);
        var evaluationDateTime = ZonedDateTime.parse(plan.evaluationDateTime());
        var converter = Engines.getCqlFhirParametersConverter(
                libraryEngine.getRepository().fhirContext());
        var isOnlyGroup = periods.groups().size() == 1;
        var groups = periods.groups().stream()
                .map(group -> new LibraryGroup(
                        group.libraries(),
                        isOnlyGroup ? Map.of() : converter.toCqlParameters(group.parameters()),
                        (evaluated, subjectId) -> libraryEngine.getEvaluationResult(
                                evaluated,
                                subjectId,
                                null,
                                group.parameters(),
                                null,
                                null,
                                converter,
                                evaluationDateTime,
                                engine)))
                .toList();
        var reportPeriods = new ArrayList<Interval>();
        for (var library : libraries) {
            reportPeriods.add(requested != null ? requested : toInterval(periods.periodOf(library), converter));
        }
        return new MeasureSession(plan, engine, reportPeriods, groups);
    }

    @Nullable
    private static Interval toInterval(@Nullable Object period, CqlFhirParametersConverter converter) {
        return period != null
                        && converter.toCqlParameters(Map.of("period", period)).get("period")
                                instanceof Interval interval
                ? interval
                : null;
    }

    private static PlannedPeriod toPlanned(Interval interval) {
        var start = (DateTime) interval.getLow();
        var end = (DateTime) interval.getHigh();
        return new PlannedPeriod(
                start.getDateTime().toString(),
                end.getDateTime().toString(),
                start.getPrecision().name());
    }

    /** The plan's period, or null for the default of the CQL. */
    @Nullable
    public static Interval periodOf(CqlPlan plan) {
        var period = plan.period();
        if (period == null) {
            return null;
        }
        var precision = Precision.valueOf(period.precision());
        return new Interval(
                new DateTime(OffsetDateTime.parse(period.start()), precision),
                true,
                new DateTime(OffsetDateTime.parse(period.end()), precision),
                true);
    }
}
