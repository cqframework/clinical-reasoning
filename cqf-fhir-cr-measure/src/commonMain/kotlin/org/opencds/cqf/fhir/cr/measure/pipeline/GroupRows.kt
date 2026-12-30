package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.GroupResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.ItemRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.Listed
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.ObservationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratifierResult

/** Makes one subject's rows for one group. */
internal class GroupRows(
    private val group: SubjectGroup,
    private val values: FhirValues,
    private val listsSubjects: Boolean,
) {
    private val current = group.current
    private val definition = group.definition

    fun rows(): GroupResult {
        val membership =
            group.membership
                ?: return GroupResult(
                    items = emptyList(),
                    observations = emptyList(),
                    stratifiers = emptyList(),
                    listed = emptyList(),
                )
        val stratification = Stratification(group, values, listsSubjects)
        return GroupResult(
            membership.items.map {
                val key =
                    if (definition.isBooleanBasis) current.subjectId else values.itemKey(it.value)
                ItemRow(key, it.populations)
            },
            observationRows(),
            definition.stratifiers.map { stratifier ->
                val inNoStratum = StratifierResult(perItem = false, strata = emptyList())
                current.attempt(Stage.STRATIFICATION, ifFailed = inNoStratum) {
                    stratification.stratify(stratifier)
                }
            },
            if (listsSubjects) definition.populations.map(::listedIn) else emptyList(),
        )
    }

    private fun observationRows(): List<ObservationRow> =
        definition.populations.flatMapIndexed { i, population ->
            group.observationsIn(population).map {
                ObservationRow(i, values.itemKey(it.item), it.value)
            }
        }

    private fun listedIn(population: PopulationDef): Listed =
        if (!group.isIn(population)) Listed.NONE
        else
            Listed(
                setOf(current.subjectId),
                group.itemsIn(population).filter(values::isResource).mapNotNull(values::itemKey),
            )
}
