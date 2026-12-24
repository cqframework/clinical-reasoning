package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * A measure that [MeasureChecks] has looked at, before any subject is evaluated.
 *
 * @param error why the measure cannot be evaluated, or null if it can
 */
data class CheckedMeasure(
    @get:JvmName("definition") val definition: MeasureDef,
    @get:JvmName("error") val error: EvaluationError?,
) {
    val isUsable: Boolean
        get() = error == null
}
