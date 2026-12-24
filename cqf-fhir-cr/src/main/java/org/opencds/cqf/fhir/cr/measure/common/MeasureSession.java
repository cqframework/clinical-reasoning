package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import org.apache.commons.lang3.tuple.Pair;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.EvaluationResults;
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
    private final Map<VersionedIdentifier, List<MeasureDef>> measuresByLibrary = new LinkedHashMap<>();
    private final ZonedDateTime evaluationDateTime;

    private final Map<String, Object> parameters;
    private final MeasureLibraryPreValidator preValidator;
    private final CqlFhirParametersConverter parametersConverter;

    // Found out once, because nothing about these depends on the subject
    private final Set<VersionedIdentifier> validLibraries = new HashSet<>();
    private final Map<VersionedIdentifier, FunctionEvaluationHandler> functionHandlers = new HashMap<>();
    private final Map<MeasureDef, EvaluationError> unusableMeasures = new LinkedHashMap<>();

    /**
     * Finds what the plan names.
     *
     * @param engine with the subjects' data
     * @param parameters the plan's, as values for CQL
     */
    public MeasureSession(CqlPlan plan, CqlEngine engine, LibraryEngine libraryEngine, Map<String, Object> parameters) {
        this.engine = engine;
        this.libraryEngine = libraryEngine;
        plan.definitionsByLibrary()
                .forEach((library, measures) ->
                        measuresByLibrary.put(new VersionedIdentifier().withId(library), List.copyOf(measures)));
        this.evaluationDateTime = ZonedDateTime.parse(plan.evaluationDateTime());
        this.preValidator = new MeasureLibraryPreValidator(engine);
        this.parametersConverter = Engines.getCqlFhirParametersConverter(
                libraryEngine.getRepository().fhirContext());
        this.parameters = new HashMap<>(parameters);
        MeasureProcessorTimeUtils.resolveMeasurementPeriodIntoParameters(
                plan.period() == null ? null : plan.period().toInterval(),
                engine,
                List.copyOf(measuresByLibrary.keySet()),
                plan.definitions().stream()
                        .map(measure -> Objects.requireNonNullElse(measure.url(), "Unknown Measure URL"))
                        .toList(),
                this.parameters);
    }

    public CqlEngine engine() {
        return engine;
    }

    /**
     * Evaluates every measure for each subject in turn.
     *
     * @param subjectIds subject references, such as {@code Patient/123}
     * @return the CQL results and errors for each measure
     */
    public CompositeEvaluationResultsPerMeasure evaluate(List<String> subjectIds) {
        var resultsBuilder = CompositeEvaluationResultsPerMeasure.builder();
        var libraryIds = bind(resultsBuilder);
        if (libraryIds.isEmpty()) {
            return resultsBuilder.build();
        }

        final long start = System.currentTimeMillis();
        for (int i = 0; i < subjectIds.size(); i++) {
            var subjectId = subjectIds.get(i);
            if (subjectId == null) {
                throw new InternalErrorException("SubjectId is required in order to calculate.");
            }
            if (i % SUBJECT_LOG_INTERVAL == 0) {
                logger.debug("Evaluating {} libraries for subject {}/{}", libraryIds.size(), i + 1, subjectIds.size());
            }
            evaluateSubject(subjectId, libraryIds, resultsBuilder);
        }
        logger.debug(
                "Evaluated {} libraries for {} subjects in {}ms",
                libraryIds.size(),
                subjectIds.size(),
                System.currentTimeMillis() - start);
        return resultsBuilder.build();
    }

    /**
     * Evaluates every measure for each subject in turn, passing on each subject's results before
     * evaluating the next. Errors that belong to no subject come first, with a null subject.
     */
    public void evaluateEach(
            Iterable<String> subjectIds, BiConsumer<String, CompositeEvaluationResultsPerMeasure> results) {
        var builder = CompositeEvaluationResultsPerMeasure.builder();
        var libraryIds = bind(builder);
        var bindErrors = builder.build();
        if (!bindErrors.getErrorsPerMeasure().isEmpty()) {
            results.accept(null, bindErrors);
        }
        int evaluated = 0;
        for (String subjectId : subjectIds) {
            if (subjectId == null) {
                throw new InternalErrorException("SubjectId is required in order to calculate.");
            }
            if (++evaluated % SUBJECT_LOG_INTERVAL == 0) {
                logger.debug("Evaluating libraries for subject {}", evaluated);
            }
            var subjectResults = CompositeEvaluationResultsPerMeasure.builder();
            if (!libraryIds.isEmpty()) {
                evaluateSubject(subjectId, libraryIds, subjectResults);
            }
            results.accept(subjectId, subjectResults.build());
        }
    }

    /**
     * Checks what does not depend on the subject. A library or measure that cannot be used has its
     * error recorded and is left out, which keeps the original diagnostic. A library's failure is not
     * remembered, because it may be passing, such as an unreachable terminology server.
     *
     * @return the libraries to evaluate
     */
    private List<VersionedIdentifier> bind(CompositeEvaluationResultsPerMeasure.Builder resultsBuilder) {
        if (!validLibraries.containsAll(measuresByLibrary.keySet())) {
            var failed = preValidator.validate(measuresByLibrary, resultsBuilder);
            measuresByLibrary.keySet().stream()
                    .filter(id -> !failed.contains(id) && validLibraries.add(id))
                    .forEach(this::bindMeasures);
        }
        unusableMeasures.forEach(resultsBuilder::addError);
        return validLibraries.isEmpty()
                ? List.of()
                : measuresByLibrary.entrySet().stream()
                        .filter(library -> validLibraries.contains(library.getKey()))
                        .filter(library -> !unusableMeasures.keySet().containsAll(library.getValue()))
                        .map(Map.Entry::getKey)
                        .toList();
    }

    private void bindMeasures(VersionedIdentifier libraryId) {
        var functions = new FunctionEvaluationHandler(engine, libraryId);
        if (!functions.canResolveLibrary()) {
            // Evaluating it says why
            return;
        }
        functionHandlers.put(libraryId, functions);
        for (var measure : measuresByLibrary.get(libraryId)) {
            try {
                functions.bind(measure);
            } catch (Exception e) {
                var message = "Exception for measure: %s, Message: %s".formatted(measure.url(), e.getMessage());
                unusableMeasures.put(measure, new EvaluationError(Stage.BIND, null, message));
                logger.error(message, e);
            }
        }
    }

    // All libraries are evaluated within one subject context, because the engine drops its cached
    // expression results when the subject changes.
    private void evaluateSubject(
            String subjectId,
            List<VersionedIdentifier> libraryIds,
            CompositeEvaluationResultsPerMeasure.Builder resultsBuilder) {

        var subject = getSubjectTypeAndId(subjectId);
        boolean isEnteredContext = false;
        try {
            isEnteredContext = engine.getState().enterContext(subject.getLeft(), subject.getRight());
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

            for (var libraryId : libraryIds) {
                addLibraryResults(libraryId, subjectId, subject.getLeft(), results, resultsBuilder);
            }
        } catch (Exception e) {
            // Nothing could be evaluated, so this concerns every measure
            addError(
                    usable(measuresByLibrary.values().stream()
                            .flatMap(List::stream)
                            .toList()),
                    subjectId,
                    e,
                    resultsBuilder);
        } finally {
            engine.getState().exitContext(isEnteredContext);
        }
    }

    private void addLibraryResults(
            VersionedIdentifier libraryId,
            String subjectId,
            String subjectType,
            EvaluationResults results,
            CompositeEvaluationResultsPerMeasure.Builder resultsBuilder) {

        var measureDefs = usable(measuresByLibrary.get(libraryId));
        if (!results.containsResultsFor(libraryId) && !results.containsExceptionsFor(libraryId)) {
            addError(
                    measureDefs,
                    subjectId,
                    new InternalErrorException(
                            "Evaluation result in versionless search not found for identifier with ID: %s"
                                    .formatted(libraryId.getId())),
                    resultsBuilder);
            return;
        }

        var result = results.getResultFor(libraryId);
        var exception = results.getExceptionFor(libraryId);
        if (exception != null) {
            // Functions would fail on the missing expression results, which hides the underlying cause
            measureDefs.forEach(measureDef -> resultsBuilder.addResult(measureDef, subjectId, result, List.of()));
            addError(measureDefs, subjectId, exception, resultsBuilder);
            return;
        }

        var functions = functionHandlers.get(libraryId);
        functions.startSubject();
        for (MeasureDef measureDef : measureDefs) {
            // What is wrong with one measure does not concern the others, even in the same library
            try {
                resultsBuilder.addResult(
                        measureDef, subjectId, result, functions.evaluate(measureDef, result, subjectType));
            } catch (Exception e) {
                addError(List.of(measureDef), subjectId, e, resultsBuilder);
            }
        }
    }

    private static void addError(
            List<MeasureDef> measureDefs,
            String subjectId,
            Throwable exception,
            CompositeEvaluationResultsPerMeasure.Builder resultsBuilder) {
        var error = new EvaluationError(Stage.CQL, subjectId, String.valueOf(exception.getMessage()));
        measureDefs.forEach(measureDef -> resultsBuilder.addError(measureDef, error));
        logger.error(error.text(), exception);
    }

    private List<MeasureDef> usable(List<MeasureDef> measureDefs) {
        return measureDefs.stream()
                .filter(measureDef -> !unusableMeasures.containsKey(measureDef))
                .toList();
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
