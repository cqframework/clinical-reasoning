package org.opencds.cqf.fhir.cr.measure.common

import org.opencds.cqf.cql.engine.execution.EvaluationResult

/**
 * One subject's results from the CQL engine, together with those of the functions that measures
 * apply to a population's items.
 */
class CqlEvaluationResult(val result: EvaluationResult) {

    constructor() : this(EvaluationResult())

    private val values =
        result.expressionResults.mapTo(ArrayList()) { (name, value) ->
            CqlExpressionValue.of(name, value)
        }

    val expressionResults: List<CqlExpressionValue>
        get() = values

    fun addExpressionResult(result: CqlExpressionValue) {
        values += result
    }

    operator fun get(expression: String?): CqlExpressionValue? =
        if (expression.isNullOrBlank()) null
        else values.firstOrNull { it.expressionName == expression }
}
