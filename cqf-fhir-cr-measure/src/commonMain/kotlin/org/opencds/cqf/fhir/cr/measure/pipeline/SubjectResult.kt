package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable

/**
 * One member's results.
 *
 * @param subjectId such as `Patient/123`, or null for errors that belong to no member, such as a
 *   library that cannot be used
 * @param measures a result for each measure of the [EvaluationPlan], in its order
 */
data class SubjectResult(
    @get:JvmName("subjectId") val subjectId: String?,
    @get:JvmName("measures") val measures: List<MeasureResult>,
) : JvmSerializable
