package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName
import kotlin.jvm.JvmStatic

/**
 * What CQL returned for one subject. It holds CQL values and can call functions, so it is only of
 * use during the subject's turn.
 *
 * @param subjectId a reference to a resource of any type, such as `Patient/123` or `Encounter/1`.
 *   The type is the context that CQL is evaluated in. Null for errors that belong to no subject,
 *   such as a library that cannot be used.
 * @param measures for each measure of the plan, in its order
 */
class SubjectCql(
    @get:JvmName("subjectId") val subjectId: String?,
    @get:JvmName("measures") val measures: List<MeasureCql>,
)

/**
 * What CQL returned for one subject and measure, before it is decided what counts.
 *
 * @param results of the library's expressions, or null if there are none
 * @param errors what went wrong while evaluating them
 * @param functions null if none can be called, because the library failed or its results are from
 *   earlier. Observations and values for each item are then left out.
 */
class MeasureCql(
    @get:JvmName("results") val results: CqlEvaluationResult?,
    @get:JvmName("errors") val errors: List<EvaluationError>,
    @get:JvmName("functions") val functions: ItemFunctions?,
) {
    companion object {
        internal val NONE = MeasureCql(null, emptyList(), null)

        internal fun failed(error: EvaluationError): MeasureCql =
            MeasureCql(null, listOf(error), null)

        /** Results from CQL that was evaluated earlier. */
        @JvmStatic
        fun ofResults(results: CqlEvaluationResult?): MeasureCql =
            MeasureCql(results, emptyList(), null)
    }
}

/**
 * The functions of a measure's library, for the subject that is being evaluated. Their bodies can
 * retrieve the subject's data, so they can only be called during its turn.
 */
interface ItemFunctions {

    /**
     * Whether the name is that of a function, and not of an expression with one value for the
     * subject.
     */
    fun isFunction(expression: String): Boolean

    /**
     * @param item what to call the function with, or null to call it without an argument
     * @return what the function returned, with the resources that it read
     */
    fun call(function: String, item: Any?): CqlExpressionValue
}
