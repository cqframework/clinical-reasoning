package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * Something that went wrong while evaluating a measure.
 *
 * @param subjectId whom it concerns, such as `Patient/123`, or null if it is everybody
 */
data class EvaluationError(
    @get:JvmName("stage") val stage: Stage,
    @get:JvmName("subjectId") val subjectId: String?,
    @get:JvmName("message") val message: String,
) : JvmSerializable {

    /** Where in the pipeline it went wrong, in the order of its stages. */
    enum class Stage {
        /**
         * The measure or its library cannot be used, which is found before any subject is
         * evaluated.
         */
        BIND,
        CQL,
        MEMBERSHIP,
        STRATIFICATION,
        SUPPLEMENTAL_DATA,
        EVIDENCE,
    }

    /** As it is written in a report. */
    fun text(): String =
        if (subjectId == null) message else "Exception for subjectId: $subjectId, Message: $message"
}
