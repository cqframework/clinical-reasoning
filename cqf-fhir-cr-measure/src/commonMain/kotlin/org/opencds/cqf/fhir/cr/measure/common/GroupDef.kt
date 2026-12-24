package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/** How a measure defines one group: its scoring, populations and stratifiers. */
class GroupDef(
    @get:JvmName("id") val id: String?,
    @get:JvmName("code") val code: ConceptDef?,
    stratifiers: List<StratifierDef>,
    populations: List<PopulationDef>,
    @get:JvmName("measureScoring") val measureScoring: MeasureScoring?,
    val isGroupImprovementNotation: Boolean,
    val improvementNotation: CodeDef?,
    val populationBasis: CodeDef,
) : JvmSerializable {

    @get:JvmName("stratifiers") val stratifiers: List<StratifierDef> = stratifiers.immutableCopy()

    @get:JvmName("populations") val populations: List<PopulationDef> = populations.immutableCopy()

    fun hasPopulationType(type: MeasurePopulationType): Boolean =
        populations.any { it.type == type }

    fun getSingle(type: MeasurePopulationType): PopulationDef? {
        val ofType = getPopulationDefs(type)
        check(ofType.size <= 1) { "There is more than one PopulationDef of type: ${type.toCode()}" }
        return ofType.firstOrNull()
    }

    fun getPopulationDefs(type: MeasurePopulationType): List<PopulationDef> =
        populations.filter { it.type == type }

    /**
     * Get the first population of the specified type, but only if it has a non-null ID. Returns
     * null if the first population doesn't have an ID. Used for finding populations that can be
     * referenced by criteriaReference.
     */
    fun getFirstWithTypeAndNonNullId(type: MeasurePopulationType): PopulationDef? =
        populations.firstOrNull { it.type == type }?.takeIf { it.id != null }

    /**
     * Find MEASUREOBSERVATION PopulationDef that references the specified population type. Used for
     * ratio observation scoring to locate numerator/denominator observations.
     *
     * @param observations list of MEASUREOBSERVATION populations
     * @param targetType the population type (NUMERATOR or DENOMINATOR) to find
     */
    fun findRatioObservationPopulationDef(
        observations: List<PopulationDef>,
        targetType: MeasurePopulationType,
    ): PopulationDef? {
        val referenced = getFirstWithTypeAndNonNullId(targetType) ?: return null
        return observations.firstOrNull { it.criteriaReference == referenced.id }
    }

    /** Whether a higher score is better, which it is unless the measure says otherwise. */
    val isIncreaseImprovementNotation: Boolean
        get() = improvementNotation == null || improvementNotation.code == "increase"

    val isBooleanBasis: Boolean
        get() = populationBasis.code == "boolean"
}
