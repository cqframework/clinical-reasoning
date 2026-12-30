package org.opencds.cqf.fhir.cr.measure.pipeline

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef

private val logger = KotlinLogging.logger {}

/**
 * The subject and measure that are being evaluated, and what has gone wrong so far. A failure costs
 * the subject only the part that failed, and never reaches the other subjects.
 *
 * @param cqlErrors what went wrong before
 */
internal class SubjectMeasure(
    val subjectId: String,
    val measure: MeasureDef,
    val results: CqlEvaluationResult,
    cqlErrors: List<EvaluationError>,
) {
    /** Such as `Patient`, which is also the context that CQL was evaluated in. */
    val subjectType: String = subjectId.substringBefore('/')

    private val found = cqlErrors.toMutableList()

    /** All until now. */
    val errors: List<EvaluationError>
        get() = found.toList()

    /** What the part returns. If it fails, the error is recorded, and [ifFailed] counts instead. */
    fun <T> attempt(stage: Stage, ifFailed: T, part: () -> T): T =
        try {
            part()
        } catch (e: Exception) {
            val error = EvaluationError(stage, subjectId, e.message.toString())
            // The same value can fail in several places
            if (found.none { it.text() == error.text() }) {
                found += error
            }
            logger.error(e) { error.text() }
            ifFailed
        }
}
