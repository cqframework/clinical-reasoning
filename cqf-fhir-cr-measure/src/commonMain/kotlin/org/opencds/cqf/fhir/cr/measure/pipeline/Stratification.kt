package org.opencds.cqf.fhir.cr.measure.pipeline

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.fhir.cr.measure.common.CqlValueSet
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.Listed
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratifierResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratumPopulationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratumRow

private val logger = KotlinLogging.logger {}

/**
 * Decides which strata one subject is in, and how it counts in each.
 * - A criteria stratifier has one stratum, with the items that its criteria returned. In each
 *   population, those count that are also in the population.
 * - Any other stratifier has a stratum for each combination of its components' values, which
 *   [ValueStrata] finds. In each population, the stratum's items count that are also in the
 *   population.
 */
internal class Stratification(
    private val group: SubjectGroup,
    private val values: FhirValues,
    private val listsSubjects: Boolean,
) {
    private val valueStrata = ValueStrata(group, values)

    fun stratify(stratifier: StratifierDef): StratifierResult {
        checkTypes(stratifier)
        return if (stratifier.isCriteriaStratifier) byCriteria(stratifier) else byValue(stratifier)
    }

    /** Only finds what could not be known from the types that CQL declares. */
    private fun checkTypes(stratifier: StratifierDef) {
        val url = group.current.measure.url
        if (stratifier.isCriteriaStratifier) {
            values.types.checkCriteria(
                url,
                group.definition,
                stratifier,
                group.resultOf(stratifier.expression),
            )
        } else {
            stratifier.components.forEach {
                values.types.checkValue(
                    url,
                    group.definition,
                    stratifier,
                    it,
                    group.resultOf(it.expression),
                )
            }
        }
    }

    private fun byCriteria(stratifier: StratifierDef): StratifierResult {
        val result = group.resultOf(stratifier.expression)
        if (result == null || result.isNull) {
            logger.warn { "Stratifier expression '${stratifier.expression}' returned null result" }
        }
        val stratumItems = result?.valueAsSet() ?: CqlValueSet()
        val populations =
            group.definition.populations.map { population ->
                val common = group.itemsIn(population).filter { it != null && it in stratumItems }
                // The same item can be in the stratum through several subjects, and counts once
                val keys =
                    if (group.definition.isBooleanBasis) emptySet()
                    else common.mapNotNullTo(HashSet(), values::itemKey)
                StratumPopulationRow(
                    count = common.size,
                    criteriaItems = keys,
                    observations = emptyList(),
                    listed = Listed.NONE,
                )
            }
        return StratifierResult(perItem = false, listOf(StratumRow(emptySet(), populations)))
    }

    private fun byValue(stratifier: StratifierDef): StratifierResult {
        val result = valueStrata.of(stratifier)
        return StratifierResult(
            result.perItem,
            result.strata.map { stratum ->
                StratumRow(
                    stratum.combination,
                    group.definition.populations.map { populationRow(it, stratum.items) },
                )
            },
        )
    }

    /** @param stratumItems the keys of those in the stratum, or empty if it holds for all */
    private fun populationRow(
        population: PopulationDef,
        stratumItems: List<String>,
    ): StratumPopulationRow =
        when {
            !group.isIn(population) ->
                StratumPopulationRow(
                    count = 0,
                    criteriaItems = emptySet(),
                    observations = emptyList(),
                    listed = Listed.NONE,
                )
            group.definition.isBooleanBasis ->
                StratumPopulationRow(
                    count = 1,
                    criteriaItems = emptySet(),
                    observations = group.observationsIn(population).map { it.value },
                    listed = listed(emptyList()),
                )
            else -> itemsRow(population, stratumItems)
        }

    private fun itemsRow(
        population: PopulationDef,
        stratumItems: List<String>,
    ): StratumPopulationRow {
        val populationItems = itemKeys(population)
        val items =
            if (stratumItems.isEmpty()) populationItems.all
            else stratumItems.filter { it in populationItems.distinct }
        val counted = items.toHashSet()
        return StratumPopulationRow(
            count = items.size,
            criteriaItems = emptySet(),
            observations =
                group
                    .observationsIn(population)
                    .filter { values.isResource(it.item) && values.itemKey(it.item) in counted }
                    .map { it.value },
            listed = listed(items),
        )
    }

    /** @param distinct the same as [all], to look them up */
    private class ItemKeys(val all: List<String>, val distinct: Set<String>)

    private val keysByPopulation = HashMap<PopulationDef, ItemKeys>()

    /**
     * What the subject's items in the population are counted by, or for observations, their inputs.
     * Every stratum asks for them, so they are only made once.
     */
    private fun itemKeys(population: PopulationDef): ItemKeys =
        keysByPopulation.getOrPut(population) {
            val items =
                if (population.type == MEASUREOBSERVATION)
                    group.observationsIn(population).map { it.item }
                else group.itemsIn(population)
            val keys = items.mapNotNull(values::itemKey)
            ItemKeys(keys, keys.toHashSet())
        }

    private fun listed(resources: List<String>): Listed =
        if (listsSubjects) Listed(setOf(group.current.subjectId), resources) else Listed.NONE
}
