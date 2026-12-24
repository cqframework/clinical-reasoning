package org.opencds.cqf.fhir.cr.measure.pipeline

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage

private val logger = KotlinLogging.logger {}

/**
 * What went wrong for one member and measure. A failure costs the member only the part that failed,
 * and never reaches the other members.
 *
 * @param earlier errors from before the member's rows are made
 */
internal class MemberErrors(private val subjectId: String, earlier: List<EvaluationError>) {

    private val errors = earlier.toMutableList()

    /** The result, or the fallback if there is none because of an error, which is recorded. */
    fun <T> orElse(fallback: T, stage: Stage, part: () -> T): T =
        try {
            part()
        } catch (e: Exception) {
            val error = EvaluationError(stage, subjectId, e.message.toString())
            // The same value can fail in several places
            if (errors.none { it.text() == error.text() }) {
                errors += error
            }
            logger.error(e) { error.text() }
            fallback
        }

    /** @return whether there was no error */
    fun record(stage: Stage, part: () -> Unit): Boolean =
        orElse(false, stage) {
            part()
            true
        }

    fun all(): List<EvaluationError> = errors.toList()
}
