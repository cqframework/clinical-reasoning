package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * Which CQL to evaluate for each subject, and with what. It has names and values but nothing
 * compiled, so it can be made once and sent to every process that evaluates subjects. There, a
 * [MeasureSession] finds what it names.
 *
 * @param period the one that was asked for, or null for the default of the CQL
 * @param evaluationDateTime what `Now()` is for every subject, wherever they are evaluated
 * @param parameters those of the request, in the form of the FHIR version that made the plan
 */
class CqlPlan(
    measures: List<PlannedMeasure>,
    @get:JvmName("period") val period: PlannedPeriod?,
    @get:JvmName("evaluationDateTime") val evaluationDateTime: String,
    @get:JvmName("parameters") val parameters: JvmSerializable?,
) : JvmSerializable {

    @get:JvmName("measures") val measures: List<PlannedMeasure> = measures.immutableCopy()

    /** @param library the name of the measure's library */
    data class PlannedMeasure(
        @get:JvmName("definition") val definition: MeasureDef,
        @get:JvmName("library") val library: String,
    ) : JvmSerializable

    /** A closed interval, as ISO 8601 date times with an offset. */
    data class PlannedPeriod(
        @get:JvmName("start") val start: String,
        @get:JvmName("end") val end: String,
        @get:JvmName("precision") val precision: String,
    ) : JvmSerializable

    fun definitions(): List<MeasureDef> = measures.map { it.definition }

    /** The names of the measures' libraries, each once. */
    fun libraries(): List<String> = measures.map { it.library }.distinct()
}
