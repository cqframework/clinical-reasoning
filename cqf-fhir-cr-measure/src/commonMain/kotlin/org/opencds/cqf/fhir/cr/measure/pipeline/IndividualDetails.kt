package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.cql.engine.util.Date
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable

/**
 * What only individual reports show: why a subject is in each population. It is kept apart from the
 * membership rows, which are the same for every kind of report.
 *
 * @param groups by group and then population, in the order of the measure's definition
 * @param sdeReferences the resources that each supplemental data element used
 * @param expressions encoded results of expressions that the measure does not declare, in the order
 *   of their names
 */
data class IndividualDetails(
    @get:JvmName("groups") val groups: List<List<PopulationDetails>>,
    @get:JvmName("sdeReferences") val sdeReferences: List<Set<String>>,
    @get:JvmName("expressions") val expressions: Map<String, String>,
) : JvmSerializable {

    /**
     * @param evaluatedReferences the resources that the criteria used
     * @param evidence the results of the population's supporting evidence, in its order, each
     *   encoded by a [FhirModel][org.opencds.cqf.fhir.cr.measure.common.FhirModel], or null if it
     *   cannot be shown
     */
    data class PopulationDetails(
        @get:JvmName("evaluatedReferences") val evaluatedReferences: Set<String>,
        @get:JvmName("evidence") val evidence: List<String?>,
        @get:JvmName("complianceDates") val complianceDates: ComplianceDates?,
    ) : JvmSerializable

    data class ComplianceDates(
        @get:JvmName("start") val start: Date?,
        @get:JvmName("end") val end: Date?,
    ) : JvmSerializable
}
