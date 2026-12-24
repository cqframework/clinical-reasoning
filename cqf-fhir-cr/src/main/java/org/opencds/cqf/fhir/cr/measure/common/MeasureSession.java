package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import org.apache.commons.lang3.tuple.Pair;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.EvaluationResults;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;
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
    private static final String EXCEPTION_FOR_SUBJECT_ID_MESSAGE_TEMPLATE = "Exception for subjectId: %s, Message: %s";
    private static final int SUBJECT_LOG_INTERVAL = 100;

    private final CqlEngine engine;
    private final MultiLibraryIdMeasureEngineDetails details;

    @Nullable
    private final ZonedDateTime evaluationDateTime;

    private final Map<String, Object> parameters;
    private final MeasureLibraryPreValidator preValidator;
    private final CqlFhirParametersConverter parametersConverter;

    private final Set<VersionedIdentifier> validLibraries = new HashSet<>();
    private final Map<VersionedIdentifier, FunctionEvaluationHandler> functionHandlers = new HashMap<>();

    /**
     */
    public MeasureSession(
            CqlEngine engine,
            MultiLibraryIdMeasureEngineDetails details,
            @Nullable ZonedDateTime evaluationDateTime,
            Map<String, Object> parameters) {
        this.engine = engine;
        this.details = details;
        this.evaluationDateTime = evaluationDateTime;
        this.parameters = parameters;
        this.preValidator = new MeasureLibraryPreValidator(engine);
        this.parametersConverter = Engines.getCqlFhirParametersConverter(
                details.getLibraryEngine().getRepository().fhirContext());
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
        var libraryIds = validateLibraries(resultsBuilder);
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
        var libraryErrors = CompositeEvaluationResultsPerMeasure.builder();
        var libraryIds = validateLibraries(libraryErrors);
        if (libraryIds.size() < details.getLibraryIdentifiers().size()) {
            results.accept(null, libraryErrors.build());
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
     * The libraries to evaluate. A library that cannot be used has its error recorded and is left
     * out, which keeps the original diagnostic. Only success is remembered: a failure may be passing,
     * such as an unreachable terminology server, and must be reported with every set of results.
     */
    private List<VersionedIdentifier> validateLibraries(CompositeEvaluationResultsPerMeasure.Builder resultsBuilder) {
        var libraryIds = details.getLibraryIdentifiers();
        if (!validLibraries.containsAll(libraryIds)) {
            var failed = preValidator.validate(details, resultsBuilder);
            libraryIds.stream().filter(id -> !failed.contains(id)).forEach(validLibraries::add);
            return libraryIds.stream().filter(id -> !failed.contains(id)).toList();
        }
        return libraryIds;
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
            var results = details.getLibraryEngine()
                    .getEvaluationResult(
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
            addError(details.getAllMeasureDefs(), subjectId, e, resultsBuilder);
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

        var measureDefs = details.getMeasureDefsForLibrary(libraryId);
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

        var functions = functionHandlers.computeIfAbsent(libraryId, id -> new FunctionEvaluationHandler(engine, id));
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
        var error = EXCEPTION_FOR_SUBJECT_ID_MESSAGE_TEMPLATE.formatted(subjectId, exception.getMessage());
        resultsBuilder.addErrors(measureDefs, error);
        logger.error(error, exception);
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
