package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * How a measure defines one population of a group.
 *
 * @param populationBasis what the population's members are: subjects for a boolean basis, and
 *   otherwise resources or values
 * @param criteriaReference for a measure observation, the id of the population whose members it
 *   observes
 * @param aggregateMethod for a measure observation, how its values are combined
 */
class PopulationDef(
    @get:JvmName("id") val id: String?,
    @get:JvmName("code") val code: ConceptDef?,
    @get:JvmName("type") val type: MeasurePopulationType,
    @get:JvmName("expression") val expression: String?,
    val populationBasis: CodeDef,
    val criteriaReference: String?,
    val aggregateMethod: ContinuousVariableObservationAggregateMethod?,
    supportingEvidenceDefs: List<SupportingEvidenceDef>?,
) : JvmSerializable {

    constructor(
        id: String?,
        code: ConceptDef?,
        type: MeasurePopulationType,
        expression: String?,
        populationBasis: CodeDef,
        supportingEvidenceDefs: List<SupportingEvidenceDef>?,
    ) : this(id, code, type, expression, populationBasis, null, null, supportingEvidenceDefs)

    val supportingEvidenceDefs: List<SupportingEvidenceDef> =
        supportingEvidenceDefs.orEmpty().immutableCopy()

    val isBooleanBasis: Boolean
        get() = populationBasis.code == "boolean"

    override fun toString(): String =
        "PopulationDef{id='$id', type=$type, expression='$expression', " +
            "criteriaReference='$criteriaReference', aggregateMethod=$aggregateMethod}"
}
