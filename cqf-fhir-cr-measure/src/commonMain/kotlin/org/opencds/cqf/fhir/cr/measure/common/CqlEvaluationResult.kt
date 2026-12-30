package org.opencds.cqf.fhir.cr.measure.common

import org.opencds.cqf.cql.engine.execution.EvaluationResult

/** What the CQL engine returned for the expressions of one library and one subject. */
class CqlEvaluationResult
private constructor(
    /** As the engine returned it, with its debug information. */
    val result: EvaluationResult,
    expressionResults: List<CqlExpressionValue>,
) {
    constructor(
        result: EvaluationResult
    ) : this(
        result,
        result.expressionResults.map { (name, value) -> CqlExpressionValue.of(name, value) },
    )

    /** For values that do not come from an engine. */
    constructor(
        expressionResults: List<CqlExpressionValue>
    ) : this(EvaluationResult(), expressionResults)

    val expressionResults: List<CqlExpressionValue> = expressionResults.immutableCopy()

    /** Null if there is no such expression. */
    operator fun get(expression: String?): CqlExpressionValue? =
        if (expression.isNullOrBlank()) null
        else expressionResults.firstOrNull { it.expressionName == expression }
}
