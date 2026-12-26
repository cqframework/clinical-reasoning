package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import kotlin.Pair;
import kotlin.Unit;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.EvaluationParams.Builder;
import org.opencds.cqf.cql.engine.execution.EvaluationResults;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluates the CQL of a plan's measures on one engine, for any number of subjects. Keep it for as long
 * as the engine is in use, because what is the same for every subject is only found out once.
 * <p>
 * Not thread-safe, like the engine it uses.
 */
public final class MeasureSession implements SubjectCqlSource {
    private static final Logger logger = LoggerFactory.getLogger(MeasureSession.class);

    /** Libraries that are evaluated together, because they can have the same parameters. */
    private record Batch(List<VersionedIdentifier> libraries, Map<String, Value> parameters) {}

    private final CqlEngine engine;
    private final MeasureChecks checks;
    private final ZonedDateTime evaluationDateTime;

    // Of each measure, in the order of the plan. Several can have the same library.
    private final List<MeasureDef> definitions;
    private final List<VersionedIdentifier> libraries;
    private final List<Interval> reportPeriods;

    private final List<Batch> batches;

    // Filled by the first check, for what did not fail
    private final Map<VersionedIdentifier, Library> usableLibraries;
    private final Map<Integer, CheckedMeasure> checkedMeasures;

    /**
     * Finds what the plan names.
     *
     * @param engine with the subjects' data
     * @param parameters the plan's, as values for CQL
     */
    public MeasureSession(EvaluationPlan plan, CqlEngine engine, FhirModel model, Map<String, Object> parameters) {
        this.engine = engine;
        this.checks = new MeasureChecks(model);
        this.evaluationDateTime = ZonedDateTime.parse(plan.evaluationDateTime());
        this.definitions = plan.measures().stream()
                .map(EvaluationPlan.PlannedMeasure::definition)
                .toList();
        this.libraries = plan.measures().stream()
                .map(measure -> new VersionedIdentifier().withId(measure.library()))
                .toList();
        this.usableLibraries = new HashMap<>();
        this.checkedMeasures = new HashMap<>();

        var requested = plan.period() == null ? null : plan.period().toInterval();
        var periods = new LibraryPeriods(
                requested,
                engine,
                libraries.stream().distinct().toList(),
                definitions.stream()
                        .map(measure -> Objects.requireNonNullElse(measure.url(), "Unknown Measure URL"))
                        .toList(),
                parameters);
        var converter = Engines.getCqlFhirParametersConverter(model.context());
        this.batches = periods.groups().stream()
                .map(group -> new Batch(group.libraries(), converter.toCqlParameters(group.parameters())))
                .toList();
        var reported = new ArrayList<Interval>();
        for (int i = 0; i < libraries.size(); i++) {
            var library = libraries.get(i);
            var effective = definitions.get(i).effectivePeriod();
            if (effective != null && periods.isFixed(library)) {
                reported.add(effective.toInterval());
                if (requested != null && !effective.isSameDays(requested)) {
                    logger.warn(
                            "Measure {} is evaluated for its effective period, {} to {}, and not for {}, because its CQL has no \"Measurement Period\" parameter",
                            definitions.get(i).url(),
                            effective.start(),
                            effective.end(),
                            requested);
                }
            } else {
                reported.add(requested != null ? requested : defaultPeriod(periods.periodOf(library), converter));
            }
        }
        this.reportPeriods = reported;
    }

    private MeasureSession(MeasureSession other, CqlEngine engine) {
        this.engine = engine;
        this.checks = other.checks;
        this.evaluationDateTime = other.evaluationDateTime;
        this.definitions = other.definitions;
        this.libraries = other.libraries;
        this.reportPeriods = other.reportPeriods;
        this.batches = other.batches;
        this.usableLibraries = other.usableLibraries;
        this.checkedMeasures = other.checkedMeasures;
    }

    /**
     * The same measures on another engine, without checking them again.
     *
     * @param other with the same libraries and terminology, but other data
     */
    public MeasureSession on(CqlEngine other) {
        return new MeasureSession(this, other);
    }

    @Nullable
    private static Interval defaultPeriod(@Nullable Object period, CqlFhirParametersConverter converter) {
        return period != null
                        && converter.toCqlParameters(Map.of("period", period)).get("period")
                                instanceof Interval interval
                ? interval
                : null;
    }

    /**
     * The period of each measure's report, in the order of the plan: what was asked for, or else the
     * default of the measure's own CQL, which can be null. If the CQL has no parameter for it, it is the
     * measure's effective period.
     */
    public List<Interval> reportPeriods() {
        return reportPeriods;
    }

    /**
     * {@inheritDoc}
     * <p>
     * A library's failure is not remembered, because it may be passing, such as an unreachable
     * terminology server.
     */
    @Override
    public List<CheckedMeasure> check() {
        var failures = new HashMap<VersionedIdentifier, EvaluationError>();
        for (var library : libraries) {
            if (!usableLibraries.containsKey(library) && !failures.containsKey(library)) {
                var failure = checks.checkLibrary(library, engine.getEnvironment());
                if (failure != null) {
                    failures.put(library, failure);
                } else {
                    var compiled = resolve(library);
                    if (compiled != null) {
                        usableLibraries.put(library, compiled);
                    }
                }
            }
        }
        var checked = new ArrayList<CheckedMeasure>();
        for (int i = 0; i < definitions.size(); i++) {
            var definition = definitions.get(i);
            var library = libraries.get(i);
            if (failures.containsKey(library)) {
                checked.add(new CheckedMeasure(definition, failures.get(library)));
            } else if (usableLibraries.containsKey(library)) {
                checked.add(checkedMeasures.computeIfAbsent(
                        i, k -> checks.check(definition, usableLibraries.get(library))));
            } else {
                checked.add(checks.check(definition, null));
            }
        }
        return checked;
    }

    /** @return null if there is no such library, which evaluating it reports */
    @Nullable
    private Library resolve(VersionedIdentifier library) {
        try {
            return engine.getEnvironment().resolveLibrary(library);
        } catch (RuntimeException e) {
            logger.debug("Could not resolve library {}", library.getId(), e);
            return null;
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * All libraries are evaluated within one context, because the engine drops the expression results
     * that they share when the subject changes.
     */
    @Override
    public <T> T evaluate(String subjectId, List<CheckedMeasure> measures, Function<SubjectCql, T> use) {
        var subject = typeAndId(subjectId);
        boolean isEnteredContext = engine.getState().enterContext(subject.getFirst(), subject.getSecond());
        try {
            var ofUsable = new HashSet<VersionedIdentifier>();
            for (int i = 0; i < measures.size(); i++) {
                if (measures.get(i).isUsable()) {
                    ofUsable.add(libraries.get(i));
                }
            }
            var byLibrary = new HashMap<VersionedIdentifier, MeasureCql>();
            for (var batch : batches) {
                var needed =
                        batch.libraries().stream().filter(ofUsable::contains).toList();
                if (!needed.isEmpty()) {
                    byLibrary.putAll(evaluate(subjectId, subject, needed, batch.parameters()));
                }
            }
            var results = new ArrayList<MeasureCql>();
            for (int i = 0; i < measures.size(); i++) {
                results.add(measures.get(i).isUsable() ? byLibrary.get(libraries.get(i)) : MeasureCql.NONE);
            }
            return use.apply(new SubjectCql(subjectId, results));
        } finally {
            engine.getState().exitContext(isEnteredContext);
        }
    }

    private Map<VersionedIdentifier, MeasureCql> evaluate(
            String subjectId,
            Pair<String, String> subject,
            List<VersionedIdentifier> needed,
            Map<String, Value> parameters) {
        var byLibrary = new HashMap<VersionedIdentifier, MeasureCql>();
        try {
            var params = new Builder();
            params.setParameters(parameters);
            params.setContextParameter(subject);
            params.setEvaluationDateTime(evaluationDateTime);
            needed.forEach(library -> params.library(library, everything -> Unit.INSTANCE));
            var results = engine.evaluate(params.build());
            needed.forEach(library -> byLibrary.put(library, resultsOf(library, subjectId, results, parameters)));
        } catch (Exception e) {
            // Nothing could be evaluated, so this concerns every measure
            var failed = MeasureCql.failed(errorOf(subjectId, e));
            needed.forEach(library -> byLibrary.put(library, failed));
        }
        return byLibrary;
    }

    private MeasureCql resultsOf(
            VersionedIdentifier library, String subjectId, EvaluationResults results, Map<String, Value> parameters) {
        var result = results.getResultFor(library);
        var exception = results.getExceptionFor(library);
        if (result == null && exception == null) {
            return MeasureCql.failed(errorOf(
                    subjectId,
                    new InternalErrorException(
                            "Evaluation result in versionless search not found for identifier with ID: %s"
                                    .formatted(library.getId()))));
        }
        var cql = result == null || result.getExpressionResults().isEmpty() ? null : new CqlEvaluationResult(result);
        if (exception != null) {
            // Functions would fail on the missing expression results, which hides the underlying cause
            return new MeasureCql(cql, List.of(errorOf(subjectId, exception)), null);
        }
        var compiled = usableLibraries.get(library);
        // Libraries of another batch may have been evaluated by the time that a function is called
        var changed = batches.size() == 1 ? Map.<String, Value>of() : parameters;
        return new MeasureCql(
                cql, List.of(), compiled == null ? null : new LibraryFunctions(engine, library, compiled, changed));
    }

    private static EvaluationError errorOf(String subjectId, Throwable exception) {
        var error = new EvaluationError(Stage.CQL, subjectId, String.valueOf(exception.getMessage()));
        logger.error(error.text(), exception);
        return error;
    }

    private static Pair<String, String> typeAndId(@Nullable String subjectId) {
        if (subjectId == null) {
            throw new InternalErrorException("SubjectId is required in order to calculate.");
        }
        var parts = subjectId.split("/");
        if (parts.length < 2) {
            throw new InvalidRequestException(
                    "Unable to determine Subject type for id: %s. SubjectIds must be in the format {subjectType}/{subjectId} (e.g. Patient/123)"
                            .formatted(subjectId));
        }
        return new Pair<>(parts[0], parts[1]);
    }
}
