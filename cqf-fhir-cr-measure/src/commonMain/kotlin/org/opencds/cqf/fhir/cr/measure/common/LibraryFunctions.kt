package org.opencds.cqf.fhir.cr.measure.common

import org.hl7.elm.r1.FunctionDef
import org.hl7.elm.r1.Library
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.EvaluationFunctionRef
import org.opencds.cqf.cql.engine.execution.ExpressionResult
import org.opencds.cqf.cql.engine.execution.Libraries
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.createIdentityHashMap

/**
 * Calls the functions of one library, for the subject whose context the engine is in.
 *
 * @param library what the identifier stands for
 * @param changedParameters to change to before a call, if the engine may have others by then
 */
internal class LibraryFunctions(
    private val engine: CqlEngine,
    private val identifier: VersionedIdentifier,
    private val library: Library,
    private val changedParameters: Map<String, Value?>,
) : ItemFunctions {

    // Function name -> item -> result. An item is often in several populations, and measures can
    // share a function. Keyed by reference because hashing a CQL value walks the whole resource.
    private val results = HashMap<String, MutableMap<Any, CqlExpressionValue>>()

    override fun isFunction(expression: String): Boolean =
        Libraries.resolveExpressionRef(expression, library) is FunctionDef

    override fun call(function: String, item: Any?): CqlExpressionValue =
        results
            .getOrPut(function) { createIdentityHashMap<Any, CqlExpressionValue>() }
            .getOrPut(item ?: NO_ARGUMENT) {
                try {
                    CqlExpressionValue.of(function, evaluate(function, item))
                } catch (e: RuntimeException) {
                    throw MeasureValidationException(
                        "CQL Exception while evaluating function: $function",
                        e,
                    )
                }
            }

    private fun evaluate(function: String, item: Any?): ExpressionResult? {
        // CQL arguments must be a valid CQL Value
        val ref = EvaluationFunctionRef(function, null, listOfNotNull(item as? Value))
        return engine
            .evaluate {
                library(identifier) { expressions(ref) }
                parameters = changedParameters
                // Another time would change Now(), and make the engine drop what it has cached for
                // this subject
                evaluationDateTime = engine.state.evaluationZonedDateTime
            }
            .onlyResultOrThrow[ref]
    }

    private companion object {
        /** Stands in for the argument of a function called without one. */
        val NO_ARGUMENT = Any()
    }
}
