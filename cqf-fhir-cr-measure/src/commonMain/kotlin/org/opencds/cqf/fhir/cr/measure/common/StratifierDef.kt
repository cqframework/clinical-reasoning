package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName
import kotlin.jvm.JvmOverloads
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType

/** How a measure divides a group into strata. */
class StratifierDef
@JvmOverloads
constructor(
    @get:JvmName("id") val id: String?,
    @get:JvmName("code") val code: ConceptDef?,
    @get:JvmName("expression") val expression: String?,
    val stratifierType: MeasureStratifierType?,
    components: List<StratifierComponentDef> = emptyList(),
) : JvmSerializable {

    @get:JvmName("components")
    val components: List<StratifierComponentDef> = components.immutableCopy()

    val isCriteriaStratifier: Boolean
        get() = stratifierType == MeasureStratifierType.CRITERIA

    val isNonSubjectValueStratifier: Boolean
        get() = stratifierType == MeasureStratifierType.NON_SUBJECT_VALUE
}

/** One of the values that together decide a subject's stratum. */
data class StratifierComponentDef(
    @get:JvmName("id") val id: String?,
    @get:JvmName("code") val code: ConceptDef?,
    @get:JvmName("expression") val expression: String?,
) : JvmSerializable
