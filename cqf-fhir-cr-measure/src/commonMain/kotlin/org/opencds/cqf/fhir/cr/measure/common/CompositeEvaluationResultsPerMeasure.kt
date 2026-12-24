package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic
import org.opencds.cqf.cql.engine.execution.EvaluationResult

/** Takes the CQL results of one subject after another. */
fun interface SubjectResultsConsumer {

    /**
     * @param subjectId such as `Patient/123`, or null for errors that belong to no subject, or not
     *   known to which
     */
    fun accept(subjectId: String?, results: CompositeEvaluationResultsPerMeasure)
}

/**
 * The CQL results of some subjects for some measures, by measure and then subject, and any errors
 * by measure. A measure may have both results and errors.
 */
class CompositeEvaluationResultsPerMeasure
private constructor(
    /** By subject, for each measure that has results. */
    val resultsPerMeasure: Map<MeasureDef, Map<String, CqlEvaluationResult>>,
    /** Of each measure that has any. */
    val errorsPerMeasure: Map<MeasureDef, List<EvaluationError>>,
) {

    /** The measure's results by subject, which is empty if nothing could be evaluated. */
    fun resultsFor(measure: MeasureDef): Map<String, CqlEvaluationResult> =
        resultsPerMeasure[measure].orEmpty()

    /** What went wrong while evaluating the measure's CQL. */
    fun errorsFor(measure: MeasureDef): List<EvaluationError> = errorsPerMeasure[measure].orEmpty()

    /**
     * Passes on the results of each subject separately. The errors come first, with a null subject,
     * because it is not recorded whose they are.
     *
     * @param subjectIds passed on even if they have no results
     */
    fun forEachSubject(subjectIds: Collection<String>, results: SubjectResultsConsumer) {
        if (errorsPerMeasure.isNotEmpty()) {
            results.accept(null, CompositeEvaluationResultsPerMeasure(emptyMap(), errorsPerMeasure))
        }
        val subjects = LinkedHashSet(subjectIds)
        resultsPerMeasure.values.forEach { subjects += it.keys }
        for (subject in subjects) {
            val own = HashMap<MeasureDef, Map<String, CqlEvaluationResult>>()
            for ((measure, bySubject) in resultsPerMeasure) {
                bySubject[subject]?.let { own[measure] = mapOf(subject to it) }
            }
            results.accept(subject, CompositeEvaluationResultsPerMeasure(own, emptyMap()))
        }
    }

    override fun toString(): String = buildString {
        append("CompositeEvaluationResultsPerMeasure:\n")
        append("Results Per Measure:\n")
        appendByMeasure(resultsPerMeasure) { bySubject ->
            if (bySubject.isEmpty()) {
                append("    (no subject results)\n")
            }
            for ((subject, results) in bySubject) {
                append("    Subject: ").append(subject).append("\n")
                append(EvaluationResultFormatter.format(results, 3))
            }
        }
        append("Errors Per Measure:\n")
        appendByMeasure(errorsPerMeasure) { errors ->
            if (errors.isEmpty()) {
                append("    (no errors)\n")
            }
            errors.forEach { append("    ").append(shortened(it.text())).append("\n") }
        }
    }

    private fun shortened(text: String): String =
        if (text.length > MAX_ERROR) text.take(MAX_ERROR) + "..." else text

    private fun <T> StringBuilder.appendByMeasure(
        parts: Map<MeasureDef, T>,
        appendPart: StringBuilder.(T) -> Unit,
    ) {
        if (parts.isEmpty()) {
            append("  (none)\n")
        }
        for ((measure, part) in parts) {
            append("  Measure ID: ").append(measure.id).append("\n")
            append("  Measure URL: ").append(measure.url ?: "(none)").append("\n")
            appendPart(part)
            append("\n")
        }
    }

    class Builder {
        private val resultsPerMeasure =
            HashMap<MeasureDef, MutableMap<String, CqlEvaluationResult>>()
        private val errorsPerMeasure = HashMap<MeasureDef, MutableList<EvaluationError>>()

        fun build(): CompositeEvaluationResultsPerMeasure =
            CompositeEvaluationResultsPerMeasure(
                resultsPerMeasure.immutableCopy { bySubject -> bySubject.immutableCopy { it } },
                errorsPerMeasure.immutableCopy { it.immutableCopy() },
            )

        /** @param functionResults of the measure's observation and stratifier functions */
        fun addResult(
            measure: MeasureDef,
            subjectId: String,
            result: EvaluationResult?,
            functionResults: List<CqlEvaluationResult>,
        ) {
            // if we have no results, we don't need to add anything
            if (result == null || result.expressionResults.isEmpty()) {
                return
            }
            val all = CqlEvaluationResult(result)
            functionResults.forEach { it.expressionResults.forEach(all::addExpressionResult) }
            resultsPerMeasure.getOrPut(measure) { HashMap() }[subjectId] = all
        }

        fun addError(measure: MeasureDef, error: EvaluationError) {
            errorsPerMeasure.getOrPut(measure) { ArrayList() } += error
        }
    }

    companion object {
        private const val MAX_ERROR = 20

        /** Results of one measure, by subject. */
        @JvmStatic
        fun of(
            measure: MeasureDef,
            resultsBySubject: Map<String, CqlEvaluationResult>,
        ): CompositeEvaluationResultsPerMeasure =
            CompositeEvaluationResultsPerMeasure(mapOf(measure to resultsBySubject), emptyMap())

        internal fun of(outcomes: Sequence<MeasureOutcome>): CompositeEvaluationResultsPerMeasure {
            val builder = Builder()
            for (outcome in outcomes) {
                if (outcome.subjectId != null) {
                    builder.addResult(
                        outcome.measure,
                        outcome.subjectId,
                        outcome.result,
                        outcome.functionResults,
                    )
                }
                outcome.error?.let { builder.addError(outcome.measure, it) }
            }
            return builder.build()
        }

        @JvmStatic fun builder(): Builder = Builder()
    }
}
