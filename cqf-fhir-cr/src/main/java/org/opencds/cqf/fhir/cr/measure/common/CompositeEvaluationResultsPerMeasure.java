package org.opencds.cqf.fhir.cr.measure.common;

import com.google.common.collect.ImmutableMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.opencds.cqf.cql.engine.execution.EvaluationResult;

/**
 * Container meant to hold the results or an early and cached CQL measure evaluation that holds
 * two data points:
 * <ol>
 * <li>To hold the results of a measure evaluation, grouped by measure ID, with each measure evaluation grouped by Subject ID</li>
 * <li>To hold any errors that occurred during the evaluation, grouped by measure ID</li>
 * </ol>
 * These data points are not mutually exclusive, meaning a measure may have both successful results and errors.
 */
public class CompositeEvaluationResultsPerMeasure {
    // The same measure may have successful results AND errors, so account for both
    private final Map<MeasureDef, Map<String, CqlEvaluationResult>> resultsPerMeasure;
    // We may get several errors for a given measure
    private final Map<MeasureDef, List<String>> errorsPerMeasure;

    private CompositeEvaluationResultsPerMeasure(
            Map<MeasureDef, Map<String, CqlEvaluationResult>> resultsPerMeasure,
            Map<MeasureDef, List<String>> errorsPerMeasure) {
        this.resultsPerMeasure = resultsPerMeasure;
        this.errorsPerMeasure = errorsPerMeasure;
    }

    private CompositeEvaluationResultsPerMeasure(Builder builder) {

        var resultsBuilder = ImmutableMap.<MeasureDef, Map<String, CqlEvaluationResult>>builder();
        builder.resultsPerMeasure.forEach((key, value) -> resultsBuilder.put(key, ImmutableMap.copyOf(value)));
        resultsPerMeasure = resultsBuilder.build();

        var errorsBuilder = ImmutableMap.<MeasureDef, List<String>>builder();
        builder.errorsPerMeasure.forEach((key, value) -> errorsBuilder.put(key, List.copyOf(value)));
        errorsPerMeasure = errorsBuilder.build();
    }

    /** The measure's results by subject, which is empty if nothing could be evaluated. */
    public Map<String, CqlEvaluationResult> resultsFor(MeasureDef measureDef) {
        return resultsPerMeasure.getOrDefault(measureDef, Map.of());
    }

    /** What went wrong while evaluating the measure's CQL. */
    public List<String> errorsFor(MeasureDef measureDef) {
        return errorsPerMeasure.getOrDefault(measureDef, List.of());
    }

    /**
     * Passes on the results of each subject separately. The errors come first, with a null subject,
     * because it is not recorded whose they are.
     *
     * @param subjectIds passed on even if they have no results
     */
    public void forEachSubject(
            Collection<String> subjectIds, BiConsumer<String, CompositeEvaluationResultsPerMeasure> results) {
        if (!errorsPerMeasure.isEmpty()) {
            results.accept(null, new CompositeEvaluationResultsPerMeasure(Map.of(), errorsPerMeasure));
        }
        var subjects = new LinkedHashSet<>(subjectIds);
        resultsPerMeasure.values().forEach(bySubject -> subjects.addAll(bySubject.keySet()));
        for (String subject : subjects) {
            var own = new HashMap<MeasureDef, Map<String, CqlEvaluationResult>>();
            resultsPerMeasure.forEach((measure, bySubject) -> {
                if (bySubject.containsKey(subject)) {
                    own.put(measure, Map.of(subject, bySubject.get(subject)));
                }
            });
            results.accept(subject, new CompositeEvaluationResultsPerMeasure(own, Map.of()));
        }
    }

    /**
     * Expose method to allow retrieval of evaluated cql results per Measure.
     * IIdType for Measure is key, Nested {@code Map<String, EvaluationResult>} has Key for subject evaluated,
     * and associated EvaluationResult produced from CQL expression evaluation
     * @return {@code Map<IIdType, Map<String, EvaluationResult>>}
     */
    public Map<MeasureDef, Map<String, CqlEvaluationResult>> getResultsPerMeasure() {
        return this.resultsPerMeasure;
    }

    /**
     * Expose method to allow retrieval of captured errors produced from evaluated cql per Measure.
     * When an error is produced while evaluating, we capture the errors generated in this object, which can be rendered per Measure evaluated.
     * @return {@code Map<IIdType, List<String>>}
     */
    public Map<MeasureDef, List<String>> getErrorsPerMeasure() {
        return this.errorsPerMeasure;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(CompositeEvaluationResultsPerMeasure.class.getSimpleName()).append(":\n");

        // Format resultsPerMeasure
        sb.append("Results Per Measure:\n");
        if (resultsPerMeasure.isEmpty()) {
            sb.append("  (none)\n");
        } else {
            for (var measureEntry : resultsPerMeasure.entrySet()) {
                var measureDef = measureEntry.getKey();
                var subjectResults = measureEntry.getValue();

                sb.append("  Measure ID: ").append(measureDef.id()).append("\n");
                sb.append("  Measure URL: ")
                        .append(measureDef.url() != null ? measureDef.url() : "(none)")
                        .append("\n");

                if (subjectResults.isEmpty()) {
                    sb.append("    (no subject results)\n");
                } else {
                    for (var subjectEntry : subjectResults.entrySet()) {
                        var subjectId = subjectEntry.getKey();
                        var evaluationResult = subjectEntry.getValue();

                        sb.append("    Subject: ").append(subjectId).append("\n");
                        sb.append(EvaluationResultFormatter.format(evaluationResult, 3));
                    }
                }
                sb.append("\n");
            }
        }

        // Format errorsPerMeasure
        sb.append("Errors Per Measure:\n");
        if (errorsPerMeasure.isEmpty()) {
            sb.append("  (none)\n");
        } else {
            for (Map.Entry<MeasureDef, List<String>> measureEntry : errorsPerMeasure.entrySet()) {
                MeasureDef measureDef = measureEntry.getKey();
                List<String> errors = measureEntry.getValue();

                sb.append("  Measure ID: ").append(measureDef.id()).append("\n");
                sb.append("  Measure URL: ")
                        .append(measureDef.url() != null ? measureDef.url() : "(none)")
                        .append("\n");

                if (errors.isEmpty()) {
                    sb.append("    (no errors)\n");
                } else {
                    for (String error : errors) {
                        String truncatedError = error.length() > 20 ? error.substring(0, 20) + "..." : error;
                        sb.append("    ").append(truncatedError).append("\n");
                    }
                }
                sb.append("\n");
            }
        }

        return sb.toString();
    }

    /** Results of one measure, by subject. */
    public static CompositeEvaluationResultsPerMeasure of(
            MeasureDef measureDef, Map<String, CqlEvaluationResult> resultsBySubject) {
        return new CompositeEvaluationResultsPerMeasure(Map.of(measureDef, resultsBySubject), Map.of());
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private final Map<MeasureDef, Map<String, CqlEvaluationResult>> resultsPerMeasure = new HashMap<>();
        private final Map<MeasureDef, List<String>> errorsPerMeasure = new HashMap<>();

        public CompositeEvaluationResultsPerMeasure build() {
            return new CompositeEvaluationResultsPerMeasure(this);
        }

        public void addResults(
                List<MeasureDef> measureDefs,
                String subjectId,
                EvaluationResult evaluationResult,
                List<CqlEvaluationResult> measureObservationResults) {
            for (MeasureDef measureDef : measureDefs) {
                addResult(measureDef, subjectId, evaluationResult, measureObservationResults);
            }
        }

        public void addResult(
                MeasureDef measureDef,
                String subjectId,
                EvaluationResult evaluationResult,
                List<CqlEvaluationResult> measureObservationResults) {

            // if we have no results, we don't need to add anything
            if (evaluationResult == null
                    || evaluationResult.getExpressionResults().isEmpty()) {
                return;
            }

            var evaluationResultToUse = mergeEvaluationResults(evaluationResult, measureObservationResults);

            var resultPerMeasure = resultsPerMeasure.computeIfAbsent(measureDef, k -> new HashMap<>());

            resultPerMeasure.put(subjectId, evaluationResultToUse);
        }

        public void addErrors(List<MeasureDef> measureDefs, String error) {
            if (error == null || error.isEmpty()) {
                return;
            }

            for (MeasureDef measureDef : measureDefs) {
                addError(measureDef, error);
            }
        }

        public void addError(MeasureDef measureDef, String error) {
            if (error == null || error.isBlank()) {
                return;
            }

            errorsPerMeasure.computeIfAbsent(measureDef, k -> new ArrayList<>()).add(error);
        }

        private CqlEvaluationResult mergeEvaluationResults(
                EvaluationResult origEvaluationResult, List<CqlEvaluationResult> measureObservationResults) {
            // Preserve debug information from the original evaluation result
            final var evaluationResult = new CqlEvaluationResult(origEvaluationResult);
            measureObservationResults.forEach(
                    r -> r.getExpressionResults().forEach(evaluationResult::addExpressionResult));

            return evaluationResult;
        }
    }
}
