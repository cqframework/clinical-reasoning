package org.opencds.cqf.fhir.cr.measure.common;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.opencds.cqf.cql.engine.runtime.Value;

public class SdeDef {

    private final String id;
    private final ConceptDef code;
    private final String expression;
    private final String description;
    private final Map<String, CqlExpressionValue> results = new HashMap<>();

    // Pre-accumulated state (populated by MeasureMultiSubjectEvaluator)
    private final Map<StratumValueWrapper, Long> accumulatedValues = new HashMap<>();

    /**
     * Keyed by resource identity rather than by {@link Value#hashCode}. These are engine values —
     * a FHIR resource arrives as a {@code ClassInstance} whose hash is a recursive walk of the whole
     * element tree — and {@link #accumulate} merges every subject's set into this one, so a plain
     * {@link HashSet} pays that walk per resource per subject.
     */
    private final Set<Value> allEvaluatedResources = new HashSetForFhirResourcesAndCqlTypes<>();

    private final Set<String> evaluatedReferences = new HashSet<>();

    public SdeDef(String id, ConceptDef code, String expression) {
        this(id, code, expression, null);
    }

    public SdeDef(String id, ConceptDef code, String expression, String description) {
        this.id = id;
        this.code = code;
        this.expression = expression;
        this.description = description;
    }

    public String id() {
        return this.id;
    }

    public String expression() {
        return this.expression;
    }

    public ConceptDef code() {
        return this.code;
    }

    public String description() {
        return this.description;
    }

    public void putResult(String subject, String expression, Object value, Set<Value> evaluatedResources) {
        this.results.put(subject, CqlExpressionValue.ofRaw(expression, value, evaluatedResources));
    }

    public Map<StratumValueWrapper, Long> getAccumulatedValues() {
        return this.accumulatedValues;
    }

    /** References to resources that criteria used, where the resources themselves are not kept. */
    public Set<String> getEvaluatedReferences() {
        return this.evaluatedReferences;
    }

    public void addEvaluatedReference(String reference) {
        this.evaluatedReferences.add(reference);
    }

    public Set<Value> getAllEvaluatedResources() {
        return this.allEvaluatedResources;
    }

    /**
     * Aggregates per-subject SDE results into value counts and a merged set of evaluated resources.
     * Called by {@link MeasureMultiSubjectEvaluator#postEvaluationMultiSubject} for population reports.
     */
    public void accumulate() {
        // Merge all evaluated resources across subjects
        for (CqlExpressionValue result : results.values()) {
            allEvaluatedResources.addAll(result.evaluatedResources());
        }

        // Count occurrences of each distinct value across all subjects
        Map<StratumValueWrapper, Long> counts = results.values().stream()
                .flatMap(result -> result.nonNullValues().stream())
                .map(StratumValueWrapper::new)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        accumulatedValues.putAll(counts);
    }
}
