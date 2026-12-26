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
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationPlan.PlannedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationPlan.PlannedPeriod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Makes plans, and opens sessions for them on an engine. */
public final class MeasureSessions {

    private static final Logger logger = LoggerFactory.getLogger(MeasureSessions.class);

    private MeasureSessions() {}

    /** @param period of {@link DateTime}s, or null for the default of the CQL */
    public static EvaluationPlan plan(
            List<PlannedMeasure> measures,
            @Nullable Interval period,
            @Nullable Serializable parameters,
            MeasureEvalType evalType,
            SupportingEvidenceMode evidenceMode) {
        var now = MeasureProcessorTimeUtils.getZonedTimeZoneForEval(period);
        return new EvaluationPlan(
                List.copyOf(measures),
                period == null ? null : toPlanned(period),
                (now == null ? ZonedDateTime.now() : now).toString(),
                parameters,
                evalType,
                evidenceMode);
    }

    /**
     * Finds what the plan names.
     *
     * @param engine with the subjects' data
     * @param parameters the plan's, as values for CQL
     */
    public static MeasureSession open(
            EvaluationPlan plan, CqlEngine engine, BaseHapiFhirModel model, Map<String, Object> parameters) {
        var requested = periodOf(plan);
        var libraries = plan.measures().stream()
                .map(measure -> new VersionedIdentifier().withId(measure.library()))
                .toList();
        var periods = new LibraryPeriods(
                requested,
                engine,
                libraries.stream().distinct().toList(),
                plan.measures().stream()
                        .map(measure ->
                                Objects.requireNonNullElse(measure.definition().url(), "Unknown Measure URL"))
                        .toList(),
                parameters);
        var converter = Engines.getCqlFhirParametersConverter(model.context());
        var batches = periods.groups().stream()
                .map(group -> new LibraryBatch(group.libraries(), converter.toCqlParameters(group.parameters())))
                .toList();
        var reportPeriods = new ArrayList<Interval>();
        for (int i = 0; i < libraries.size(); i++) {
            var library = libraries.get(i);
            var definition = plan.measures().get(i).definition();
            var effective = EffectivePeriods.toInterval(definition.effectivePeriod());
            if (effective != null && periods.isFixed(library)) {
                reportPeriods.add(effective);
                if (requested != null && !EffectivePeriods.isSameDays(effective, requested)) {
                    logger.warn(
                            "Measure {} is evaluated for its effective period, {}, and not for {}, because its CQL has no \"Measurement Period\" parameter",
                            definition.url(),
                            effective,
                            requested);
                }
            } else {
                reportPeriods.add(requested != null ? requested : toInterval(periods.periodOf(library), converter));
            }
        }
        return new MeasureSession(
                plan, engine, model, ZonedDateTime.parse(plan.evaluationDateTime()), reportPeriods, batches);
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
    public static Interval periodOf(EvaluationPlan plan) {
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
