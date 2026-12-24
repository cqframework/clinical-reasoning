package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic
import org.opencds.cqf.cql.engine.runtime.Boolean as CqlBoolean
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Date
import org.opencds.cqf.cql.engine.runtime.Decimal
import org.opencds.cqf.cql.engine.runtime.Integer
import org.opencds.cqf.cql.engine.runtime.Long as CqlLong
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.cql.engine.util.toPaddedString

/** Formats CQL results into human-readable strings, for messages and debugging. */
object EvaluationResultFormatter {

    private const val INDENT = "  "

    /**
     * An indented description of each expression's result, without debug results and trace.
     *
     * @param baseIndent the base indentation level (number of indent units)
     */
    @JvmStatic
    fun format(results: CqlEvaluationResult?, baseIndent: Int): String {
        val indent = INDENT.repeat(maxOf(0, baseIndent))
        if (results == null) {
            return "${indent}null"
        }
        if (results.expressionResults.isEmpty()) {
            return "$indent(no expression results)"
        }
        return buildString {
            for (result in results.expressionResults) {
                append(indent).append("Expression: \"").append(result.expressionName).append("\"\n")
                if (result.evaluatedResources.isNotEmpty()) {
                    append(indent).append(INDENT).append("Evaluated Resources:\n")
                    for (resource in result.evaluatedResources) {
                        append(indent).append(INDENT).append(INDENT)
                        append(formatSingleValue(resource)).append("\n")
                    }
                }
                append(indent).append(INDENT).append("Value: ")
                append(formatExpressionValue(result.raw)).append("\n")
            }
        }
    }

    /** A value according to its type, where a list has all of its elements. */
    @JvmStatic
    fun formatExpressionValue(value: Any?): String =
        if (value is Iterable<*>) value.joinToString(", ", "[", "]") { formatSingleValue(it) }
        else formatSingleValue(value)

    /** CQL's own text form of a scalar adds formatting, such as the quotes around a string. */
    private fun formatSingleValue(value: Any?): String =
        when (value) {
            is Date ->
                "${value.date.getYear().toPaddedString(4)}-${value.date.getMonthValue().toPaddedString(2)}-${value.date.getDayOfMonth().toPaddedString(2)}:00:00:00"
            is ClassInstance -> value.reference ?: value.toString()
            is CqlString -> value.value
            is CqlBoolean -> value.value.toString()
            is Integer -> value.value.toString()
            is CqlLong -> value.value.toString()
            is Decimal -> value.value.toString()
            else -> value.toString()
        }

    @JvmStatic
    fun printValues(values: Collection<Any?>): String =
        if (values.isEmpty()) "{empty}" else values.joinToString(", ") { printValue(it) }

    /** The reference of a resource, and otherwise CQL's own text form. */
    @JvmStatic
    fun printValue(value: Any?): String = (value as? ClassInstance)?.reference ?: value.toString()
}
