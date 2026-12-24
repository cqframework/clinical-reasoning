package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName
import kotlin.jvm.JvmStatic
import org.opencds.cqf.cql.engine.execution.EvaluationResult
import org.opencds.cqf.cql.engine.execution.ExpressionResult
import org.opencds.cqf.cql.engine.runtime.Boolean as CqlBoolean
import org.opencds.cqf.cql.engine.runtime.Value

/**
 * Wrapper around the raw `Value` returned by [ExpressionResult.value].
 *
 * Centralizes the null / Boolean / Iterable / scalar normalization that was previously scattered
 * across measure-evaluation call sites, so the contract between the CQL engine and the measure
 * pipeline is testable in one place.
 */
class CqlExpressionValue
private constructor(
    @get:JvmName("expressionName") val expressionName: String?,
    @get:JvmName("raw") val raw: Any?,
    @get:JvmName("evaluatedResources") val evaluatedResources: Set<Value?>,
) {
    val isNull: Boolean
        get() = raw == null

    val isBoolean: Boolean
        get() = raw is CqlBoolean

    val isTrue: Boolean
        get() = raw is CqlBoolean && raw.value

    val isIterable: Boolean
        get() = raw is Iterable<*>

    /** True when the underlying value is null, or a list without elements. */
    val isEmpty: Boolean
        get() = raw == null || (raw is Iterable<*> && !raw.iterator().hasNext())

    /** The observations of a population's items, if that is what this holds. */
    fun asObservationAccumulator(): ObservationAccumulator? = raw as? ObservationAccumulator

    /** What a function returned for each of a population's items, if that is what this holds. */
    fun asFunctionResultAccumulator(): FunctionResultAccumulator? =
        raw as? FunctionResultAccumulator

    /**
     * Normalizes the value to an [Iterable]: null becomes an empty list, an existing iterable is
     * returned as-is, and a scalar is wrapped in a single-element list.
     */
    fun asIterable(): Iterable<Any?> =
        when (raw) {
            null -> emptyList()
            is Iterable<*> -> raw
            else -> listOf(raw)
        }

    /**
     * Resolves a population-criterion value to the population's members: the subject for true,
     * nothing for false or null, and otherwise the value or its elements.
     *
     * @throws CqlExpressionValueException if there is no result for the subject
     */
    fun resolveForPopulation(subjectType: String, results: EvaluationResult): Iterable<Any?> {
        if (!isBoolean) {
            return asIterable()
        }
        if (!isTrue) {
            return emptyList()
        }
        val subject =
            results[subjectType]
                ?: throw CqlExpressionValueException(
                    "expression result is null for subject type: $subjectType"
                )
        return listOf(subject.value)
    }

    /** The underlying values as a set that identifies resources by their type and id. */
    fun valueAsSet(): CqlValueSet<Any?> = CqlValueSet(asIterable())

    /** The value or its elements, without nulls. */
    fun nonNullValues(): List<Any> = asIterable().filterNotNull()

    companion object {
        private val EMPTY = CqlExpressionValue(null, null, emptySet())

        /** Accepts a null result and yields an empty wrapper. */
        @JvmStatic
        fun of(expressionName: String?, result: ExpressionResult?): CqlExpressionValue =
            if (result == null) EMPTY
            else
                CqlExpressionValue(
                    expressionName,
                    result.value,
                    @Suppress("DEPRECATION") result.evaluatedResources.orEmpty(),
                )

        /** Wraps a raw value plus its evaluated-resource set directly. */
        @JvmStatic
        fun ofRaw(
            expressionName: String?,
            value: Any?,
            evaluatedResources: Set<Value?>?,
        ): CqlExpressionValue =
            if (value is ExpressionResult) of(expressionName, value)
            else CqlExpressionValue(expressionName, value, evaluatedResources.orEmpty())

        /** A wrapper whose value is null and whose evaluated-resources set is empty. */
        @JvmStatic fun empty(): CqlExpressionValue = EMPTY
    }
}
