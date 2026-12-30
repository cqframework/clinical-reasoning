package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * The dates that a measure says its content is for. If its CQL has no "Measurement Period"
 * parameter, the period is fixed in the CQL, and these dates are how the measure says which it is.
 *
 * @param start the first day, as `yyyy-MM-dd`
 * @param end the last day, as `yyyy-MM-dd`
 */
data class EffectivePeriod(
    @get:JvmName("start") val start: String,
    @get:JvmName("end") val end: String,
) : JvmSerializable
