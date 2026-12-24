package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.opencds.cqf.cql.engine.execution.EvaluationResult;

/** What the CQL engine returned for the expressions of one library and one subject. */
public final class CqlEvaluationResult {
    private final EvaluationResult result;
    private final List<CqlExpressionValue> expressionResults;

    public CqlEvaluationResult(EvaluationResult result) {
        this(
                result,
                result.getExpressionResults().entrySet().stream()
                        .map(entry -> CqlExpressionValue.of(entry.getKey(), entry.getValue()))
                        .toList());
    }

    /** For values that do not come from an engine. */
    public CqlEvaluationResult(List<CqlExpressionValue> expressionResults) {
        this(new EvaluationResult(), expressionResults);
    }

    private CqlEvaluationResult(EvaluationResult result, List<CqlExpressionValue> expressionResults) {
        this.result = result;
        this.expressionResults = List.copyOf(expressionResults);
    }

    /** As the engine returned it, with its debug information. */
    public EvaluationResult getResult() {
        return result;
    }

    public List<CqlExpressionValue> getExpressionResults() {
        return expressionResults;
    }

    /** @return null if there is no such expression */
    @Nullable
    public CqlExpressionValue get(@Nullable String expression) {
        return StringUtils.isBlank(expression)
                ? null
                : expressionResults.stream()
                        .filter(r -> expression.equals(r.expressionName()))
                        .findFirst()
                        .orElse(null);
    }
}
