package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable

/**
 * One subject's rows.
 *
 * @param subjectId such as `Patient/123`
 * @param measures a result for each measure of the plan, in its order
 */
data class SubjectResult(
    @get:JvmName("subjectId") val subjectId: String,
    @get:JvmName("measures") val measures: List<MeasureResult>,
) : JvmSerializable
