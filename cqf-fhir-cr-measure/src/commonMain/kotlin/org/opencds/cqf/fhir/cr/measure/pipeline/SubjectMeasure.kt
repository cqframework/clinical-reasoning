package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef

/** The subject and measure that are being evaluated, and what has come of them so far. */
internal class SubjectMeasure(
    val subjectId: String,
    val measure: MeasureDef,
    val results: CqlEvaluationResult,
    val errors: SubjectErrors,
) {
    /** Such as `Patient`, which is also the context that CQL was evaluated in. */
    val subjectType: String = subjectId.substringBefore('/')
}
