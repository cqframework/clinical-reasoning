package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.SdeDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue

/**
 * Everything that a report says about a measure, for one subject or for a cohort, in terms that are
 * the same for every FHIR version. [MeasureScorer] makes it, and the report builder of a FHIR
 * version only has to write it down. Everything is in the order of the definition.
 *
 * @param undeclaredEvidence encoded results of expressions that the measure does not declare, in
 *   the order of their names. Only individual reports have it.
 */
data class ScoredMeasure(
    @get:JvmName("def") val def: MeasureDef,
    @get:JvmName("groups") val groups: List<Group>,
    @get:JvmName("sdes") val sdes: List<Sde>,
    @get:JvmName("errors") val errors: List<EvaluationError>,
    @get:JvmName("undeclaredEvidence") val undeclaredEvidence: Map<String, String>,
) {
    data class Group(
        @get:JvmName("def") val def: GroupDef,
        @get:JvmName("score") val score: Double?,
        @get:JvmName("populations") val populations: List<Population>,
        @get:JvmName("stratifiers") val stratifiers: List<Stratifier>,
    ) {
        /** The first population of the type, or null. */
        fun population(type: MeasurePopulationType): Population? =
            populations.firstOrNull { it.def.type == type }

        fun population(id: String?): Population? =
            populations.firstOrNull { id != null && it.def.id == id }
    }

    /**
     * A population of a group or of a stratum.
     *
     * @param observationCount how many observations count, for a measure observation
     * @param observationTotal the observations combined by the aggregate method, for a measure
     *   observation
     * @param subjects references to the subjects, only for subject lists
     * @param resources references to the items, only for subject lists
     * @param evaluatedReferences the resources that the criteria used, only for individual reports
     * @param evidence encoded results of supporting evidence, only for individual reports
     */
    data class Population(
        @get:JvmName("def") val def: PopulationDef,
        @get:JvmName("count") val count: Int,
        @get:JvmName("observationCount") val observationCount: Int,
        @get:JvmName("observationTotal") val observationTotal: Double?,
        @get:JvmName("subjects") val subjects: Set<String>,
        @get:JvmName("resources") val resources: List<String>,
        @get:JvmName("evaluatedReferences") val evaluatedReferences: Set<String>,
        @get:JvmName("evidence") val evidence: List<String?>,
        @get:JvmName("complianceDates") val complianceDates: ComplianceDates?,
    )

    data class Stratifier(
        @get:JvmName("def") val def: StratifierDef,
        @get:JvmName("strata") val strata: List<Stratum>,
    )

    /** @param values one for each component, or none for a criteria stratifier */
    data class Stratum(
        @get:JvmName("values") val values: Set<StratumValue>,
        @get:JvmName("score") val score: Double?,
        @get:JvmName("populations") val populations: List<Population>,
    )

    /**
     * @param evaluatedReferences the resources that the expression used. Reports about several
     *   subjects have only those that are themselves a value.
     */
    data class Sde(
        @get:JvmName("def") val def: SdeDef,
        @get:JvmName("values") val values: List<SdeValue>,
        @get:JvmName("evaluatedReferences") val evaluatedReferences: Set<String>,
    )

    data class SdeValue(
        @get:JvmName("key") val key: String,
        @get:JvmName("display") val display: String?,
        @get:JvmName("count") val count: Long,
        @get:JvmName("resource") val resource: SdeResource?,
    )
}
