package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.apache.commons.lang3.tuple.Pair;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.EvaluationResults;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.LibraryEngine;
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluates the CQL of a fixed set of measures on one engine, for any number of subjects.
 * <p>
 * Work that is the same for every subject is done once and kept: checking the libraries and their
 * value sets, validating stratifier expressions, and resolving function definitions. Keep a session
 * for as long as the engine is in use rather than creating one per subject.
 * <p>
 * Not thread-safe, like the engine it uses.
 */
public final class MeasureSession {
    private static final Logger logger = LoggerFactory.getLogger(MeasureSession.class);
    private static final int SUBJECT_LOG_INTERVAL = 100;

    private final CqlEngine engine;
    private final LibraryEngine libraryEngine;
    // In the order of the plan, which can have the same library several times
    private final List<MeasureInLibrary> measures;
    private final Set<VersionedIdentifier> libraries = new LinkedHashSet<>();
    private final ZonedDateTime evaluationDateTime;

    @Nullable
    private final Interval requestedPeriod;

    private final LibraryPeriods periods;
    private final MeasureLibraryPreValidator preValidator;
    private final CqlFhirParametersConverter parametersConverter;

    // Found out once, because nothing about these depends on the subject
    private final Set<VersionedIdentifier> validLibraries = new HashSet<>();
    private final Map<VersionedIdentifier, FunctionEvaluationHandler> functionHandlers = new HashMap<>();
    private final Map<MeasureDef, EvaluationError> unusableMeasures = new HashMap<>();

    private record MeasureInLibrary(MeasureDef definition, VersionedIdentifier library) {}

    /**
     * Finds what the plan names.
     *
     * @param engine with the subjects' data
     * @param parameters the plan's, as values for CQL
     */
    public MeasureSession(CqlPlan plan, CqlEngine engine, LibraryEngine libraryEngine, Map<String, Object> parameters) {
        this.engine = engine;
        this.libraryEngine = libraryEngine;
        this.measures = plan.measures().stream()
                .map(planned ->
                        new MeasureInLibrary(planned.definition(), new VersionedIdentifier().withId(planned.library())))
                .toList();
        measures.forEach(measure -> libraries.add(measure.library()));
        this.evaluationDateTime = ZonedDateTime.parse(plan.evaluationDateTime());
        this.preValidator = new MeasureLibraryPreValidator(engine);
        this.parametersConverter = Engines.getCqlFhirParametersConverter(
                libraryEngine.getRepository().fhirContext());
        this.requestedPeriod = plan.period() == null ? null : plan.period().toInterval();
        this.periods = new LibraryPeriods(
                requestedPeriod,
                engine,
                List.copyOf(libraries),
                plan.definitions().stream()
                        .map(measure -> Objects.requireNonNullElse(measure.url(), "Unknown Measure URL"))
                        .toList(),
                parameters);
    }

    /**
     * The period of each measure's report, in the order of the plan: what was asked for, or else the
     * default of the measure's own CQL, which can be null.
     */
    public List<Interval> reportPeriods() {
        return measures.stream()
                .map(measure -> requestedPeriod != null ? requestedPeriod : defaultPeriod(measure.library()))
                .toList();
    }

    @Nullable
    private Interval defaultPeriod(VersionedIdentifier library) {
        var period = periods.periodOf(library);
        return period != null
                        && parametersConverter
                                        .toCqlParameters(Map.of("period", period))
                                        .get("period")
                                instanceof Interval interval
                ? interval
                : null;
    }

    /**
     * Gives each subject its turn: evaluates the CQL of every measure, and has the results used while
     * the engine still is in the subject's context, so that functions can be called.
     *
     * @param subjectIds references to resources of any type, such as {@code Patient/123}
     * @param use makes something of a subject's results during its turn. Errors that belong to no subject
     *     come first, without one.
     * @param used takes what was made of them, when the turn is over
     */
    public <R> void evaluateEach(Iterable<String> subjectIds, Function<SubjectCql, R> use, Consumer<R> used) {
        var bound = bind();
        if (bound.stream().anyMatch(measure -> !measure.errors().isEmpty())) {
            used.accept(use.apply(new SubjectCql(null, bound)));
        }
        var usable = measures.stream()
                .filter(this::isUsable)
                .map(MeasureInLibrary::library)
                .distinct()
                .toList();
        int evaluated = 0;
        for (String subjectId : subjectIds) {
            if (subjectId == null) {
                throw new InternalErrorException("SubjectId is required in order to calculate.");
            }
            if (++evaluated % SUBJECT_LOG_INTERVAL == 0) {
                logger.debug("Evaluating {} libraries for subject {}", usable.size(), evaluated);
            }
            used.accept(evaluate(subjectId, usable, use));
        }
    }

    private boolean isUsable(MeasureInLibrary measure) {
        return validLibraries.contains(measure.library()) && !unusableMeasures.containsKey(measure.definition());
    }

    /**
     * Checks what does not depend on the subject. A library or measure that cannot be used has its
     * error recorded and is left out, which keeps the original diagnostic. A library's failure is not
     * remembered, because it may be passing, such as an unreachable terminology server.
     *
     * @return what is wrong with each measure
     */
    private List<MeasureCql> bind() {
        var unchecked = libraries.stream()
                .filter(library -> !validLibraries.contains(library))
                .toList();
        var failed = preValidator.validate(unchecked);
        for (var library : unchecked) {
            if (!failed.containsKey(library)) {
                validLibraries.add(library);
                bindMeasures(library);
            }
        }
        return measures.stream()
                .map(measure -> failed.getOrDefault(measure.library(), unusableMeasures.get(measure.definition())))
                .map(error -> error == null ? MeasureCql.NONE : MeasureCql.failed(error))
                .toList();
    }

    private void bindMeasures(VersionedIdentifier library) {
        var functions = new FunctionEvaluationHandler(engine, library, functionParameters(library));
        if (!functions.canResolveLibrary()) {
            // Evaluating it says why
            return;
        }
        functionHandlers.put(library, functions);
        for (var measure : measures) {
            if (!measure.library().equals(library)) {
                continue;
            }
            var definition = measure.definition();
            try {
                functions.bind(definition);
            } catch (Exception e) {
                var message = "Exception for measure: %s, Message: %s".formatted(definition.url(), e.getMessage());
                unusableMeasures.put(definition, new EvaluationError(Stage.BIND, null, message));
                logger.error(message, e);
            }
        }
    }

    /**
     * What a function has to be called with. If the libraries are in several groups, those of another one
     * may have been evaluated since.
     */
    private Map<String, Value> functionParameters(VersionedIdentifier library) {
        if (periods.groups().size() == 1) {
            return Map.of();
        }
        return periods.groups().stream()
                .filter(group -> group.libraries().contains(library))
                .findFirst()
                .map(group -> parametersConverter.toCqlParameters(group.parameters()))
                .orElseThrow();
    }

    // All libraries are evaluated within one subject context, because the engine drops its cached
    // expression results when the subject changes.
    private <R> R evaluate(String subjectId, List<VersionedIdentifier> usable, Function<SubjectCql, R> use) {
        if (usable.isEmpty()) {
            return use.apply(resultsOf(subjectId, Map.of()));
        }
        var subject = getSubjectTypeAndId(subjectId);
        boolean isEnteredContext = engine.getState().enterContext(subject.getLeft(), subject.getRight());
        try {
            return use.apply(resultsOf(subjectId, evaluateLibraries(subjectId, usable)));
        } finally {
            engine.getState().exitContext(isEnteredContext);
        }
    }

    private SubjectCql resultsOf(String subjectId, Map<VersionedIdentifier, MeasureCql> byLibrary) {
        return new SubjectCql(
                subjectId,
                measures.stream()
                        .map(measure -> isUsable(measure)
                                ? byLibrary.getOrDefault(measure.library(), MeasureCql.NONE)
                                : MeasureCql.NONE)
                        .toList());
    }

    /** @return what each library returned, for all the measures that use it */
    private Map<VersionedIdentifier, MeasureCql> evaluateLibraries(
            String subjectId, List<VersionedIdentifier> libraryIds) {
        var byLibrary = new HashMap<VersionedIdentifier, MeasureCql>();
        for (var group : periods.groups()) {
            var libraries =
                    group.libraries().stream().filter(libraryIds::contains).toList();
            if (!libraries.isEmpty()) {
                evaluateGroup(subjectId, libraries, group.parameters(), byLibrary);
            }
        }
        return byLibrary;
    }

    private void evaluateGroup(
            String subjectId,
            List<VersionedIdentifier> libraryIds,
            Map<String, Object> parameters,
            Map<VersionedIdentifier, MeasureCql> byLibrary) {
        try {
            var results = libraryEngine.getEvaluationResult(
                    libraryIds,
                    subjectId,
                    null,
                    parameters,
                    null,
                    null,
                    parametersConverter,
                    evaluationDateTime,
                    engine);
            libraryIds.forEach(library -> byLibrary.put(library, resultsOf(library, subjectId, results)));
        } catch (Exception e) {
            // Nothing could be evaluated, so this concerns every measure
            var failed = MeasureCql.failed(errorOf(subjectId, e));
            libraryIds.forEach(library -> byLibrary.put(library, failed));
        }
    }

    private MeasureCql resultsOf(VersionedIdentifier library, String subjectId, EvaluationResults results) {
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
        var functions = functionHandlers.get(library);
        return new MeasureCql(cql, List.of(), functions == null ? null : functions.forSubject());
    }

    private static EvaluationError errorOf(String subjectId, Throwable exception) {
        var error = new EvaluationError(Stage.CQL, subjectId, String.valueOf(exception.getMessage()));
        logger.error(error.text(), exception);
        return error;
    }

    static Pair<String, String> getSubjectTypeAndId(String subjectId) {
        if (subjectId.contains("/")) {
            String[] subjectIdParts = subjectId.split("/");
            return Pair.of(subjectIdParts[0], subjectIdParts[1]);
        } else {
            throw new InvalidRequestException(
                    "Unable to determine Subject type for id: %s. SubjectIds must be in the format {subjectType}/{subjectId} (e.g. Patient/123)"
                            .formatted(subjectId));
        }
    }
}
