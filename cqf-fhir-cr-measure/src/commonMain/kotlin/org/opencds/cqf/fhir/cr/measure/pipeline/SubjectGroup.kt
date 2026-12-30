package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.reference

/**
 * All that is known about one subject in one group: which items count, and what functions returned
 * for them. Everything that is reported about the subject is made from this, and nothing is decided
 * here.
 *
 * @param membership null if the criteria are wrong, and then nothing counts
 */
internal class SubjectGroup(
    val current: SubjectMeasure,
    val definition: GroupDef,
    val membership: SubjectMembership?,
    private val functions: FunctionResults,
) {
    fun resultOf(expression: String?): CqlExpressionValue? = current.results[expression]

    /** The value that a function gave to each item, or null if the expression is not a function. */
    fun valuesOf(expression: String?): List<FunctionResults.ItemValue>? =
        functions.valuesOf(expression)

    /** The subject's items that count in the population. */
    fun itemsIn(population: PopulationDef): Set<Any?> = membership?.itemsIn(population).orEmpty()

    fun observationsIn(population: PopulationDef): List<FunctionResults.Observation> =
        functions.observationsOf(population).entries

    fun isIn(population: PopulationDef): Boolean =
        observationsIn(population).isNotEmpty() || itemsIn(population).isNotEmpty()

    /** The resources that CQL used to decide who is in the population. */
    fun evaluatedReferences(population: PopulationDef): Set<String> =
        when {
            membership == null || population.type == DATEOFCOMPLIANCE -> emptySet()
            population.type == MEASUREOBSERVATION -> functions.observationsOf(population).references
            else -> resultOf(population.expression).evaluatedReferences
        }
}

/** The resources that CQL used for a result. */
internal val CqlExpressionValue?.evaluatedReferences: Set<String>
    get() =
        this?.evaluatedResources.orEmpty().mapNotNullTo(LinkedHashSet()) {
            (it as? ClassInstance)?.reference
        }
