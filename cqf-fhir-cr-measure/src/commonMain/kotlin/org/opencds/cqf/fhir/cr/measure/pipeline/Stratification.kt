package org.opencds.cqf.fhir.cr.measure.pipeline

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Members
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue

private val logger = KotlinLogging.logger {}

/**
 * Decides which strata one member is in, and how it counts in each.
 * - A criteria stratifier has one stratum, with the items that its criteria returned. In each
 *   population, those count that are also in the population.
 * - Any other stratifier has a stratum for each combination of its components' values. For a
 *   boolean basis the member as a whole is in one stratum. Otherwise a function gives each item a
 *   value, and the items are divided between strata. A component with a single value for the member
 *   has that value in all of them.
 */
internal class Stratification(
    private val evaluation: GroupEvaluation,
    private val values: FhirValues,
) {
    fun stratify(stratifier: StratifierDef): StratifierResult =
        if (stratifier.isCriteriaStratifier) byCriteria(stratifier) else byValue(stratifier)

    private fun byCriteria(stratifier: StratifierDef): StratifierResult {
        val result = evaluation.results[stratifier.expression]
        if (result == null || result.isNull) {
            logger.warn { "Stratifier expression '${stratifier.expression}' returned null result" }
        }
        val stratumItems = result?.valueAsSet()
        val populations =
            evaluation.group.populations.map { population ->
                val common =
                    evaluation
                        .itemsIn(population)
                        .mapNotNull { it.raw }
                        .filter { stratumItems != null && it in stratumItems }
                // The same item can be in the stratum through several members, and then counts once
                val keys =
                    if (evaluation.group.isBooleanBasis) emptySet()
                    else common.mapNotNullTo(HashSet(), values::itemKey)
                StratumPopulationRow(common.size, keys, emptyList(), Members.NONE)
            }
        return StratifierResult(false, listOf(StratumRow(emptySet(), populations)))
    }

    /**
     * What a combination of values is about. If only the element is set, it is one of several
     * values of the member, which has no item.
     *
     * @param item the key of an item, or null for the member as a whole
     * @param element the position of the value among several for the same item or member, or else
     *   -1
     * @param text tells values of the member at the same position apart
     */
    private data class Unit(val item: String?, val element: Int = -1, val text: String? = null)

    /**
     * The result of a component.
     *
     * @param byFunction the value of each item, or null if the component is not a function
     * @param value otherwise the one of the member, which can be a list
     */
    private class ComponentResult(
        val byFunction: List<FunctionResultEntry>?,
        val value: CqlExpressionValue,
    ) {
        val hasOwnUnits: Boolean
            get() = byFunction != null || value.isIterable
    }

    private fun byValue(stratifier: StratifierDef): StratifierResult {
        val results = stratifier.components.map(::resultOf)
        val divisions = results.filterNotNull().filter { it.hasOwnUnits }
        val perItem = divisions.isNotEmpty()
        val units = divisions.flatMapTo(LinkedHashSet()) { unitsOf(it).keys }

        // An item that one component divides is not also in a stratum as a whole
        val divided =
            units.filter { it.item != null && it.element >= 0 }.mapTo(HashSet()) { it.item }
        units.removeAll { it.element < 0 && it.item in divided }

        val valuesByUnit = LinkedHashMap<Unit, MutableSet<StratumValue>>()
        results.forEachIndexed { component, result ->
            if (result != null) {
                for ((unit, value) in valuesOf(result, perItem, units)) {
                    val described = values.describe(value)
                    valuesByUnit.getOrPut(unit) { LinkedHashSet() } +=
                        StratumValue(component, described.key, described.text)
                }
            }
        }

        val strata = LinkedHashMap<Set<StratumValue>, MutableList<Unit>>()
        for ((unit, combination) in valuesByUnit) {
            strata.getOrPut(combination) { ArrayList() } += unit
        }
        return StratifierResult(
            perItem,
            strata.map { (combination, itsUnits) ->
                StratumRow(
                    combination,
                    evaluation.group.populations.map { populationRow(it, itsUnits) },
                )
            },
        )
    }

    /** @return null if the member is to be left out of the component */
    private fun resultOf(component: StratifierComponentDef): ComponentResult? {
        evaluation.valuesOf(component.expression)?.let {
            return ComponentResult(it, CqlExpressionValue.empty())
        }
        val result = evaluation.results[component.expression]
        if (result != null && !result.isNull) {
            return ComponentResult(null, result)
        }
        logger.warn {
            "Stratifier component expression '${component.expression}' returned null result"
        }
        // Otherwise the member's items would be in none of the strata, and they belong in a "null"
        // one
        return if (evaluation.group.isBooleanBasis) null
        else ComponentResult(null, CqlExpressionValue.empty())
    }

    /**
     * Each value of a result that has several. An item with several values is in a stratum for each
     * of them.
     */
    private fun unitsOf(result: ComponentResult): Map<Unit, Any?> {
        val units = LinkedHashMap<Unit, Any?>()
        if (result.byFunction != null) {
            for (entry in result.byFunction) {
                val item = values.itemKey(entry.input).toString()
                val elements = elementsOf(entry.output)
                if (elements.size == 1) {
                    units[Unit(item)] = elements[0]
                } else {
                    elements.forEachIndexed { i, element -> units[Unit(item, i)] = element }
                }
            }
            return units
        }
        result.value.asIterable().forEachIndexed { position, value ->
            val key = values.itemKey(value)
            units[if (values.hasId(value)) Unit(key) else Unit(null, position, key)] = value
        }
        return units
    }

    /** The elements of a list with any, or else the value itself. */
    private fun elementsOf(value: Any?): List<Any?> =
        (value as? Iterable<*>)?.toList().orEmpty().ifEmpty { listOf(value) }

    /** @param allUnits those of every component, when any has its own */
    private fun valuesOf(
        result: ComponentResult,
        perItem: Boolean,
        allUnits: Set<Unit>,
    ): Map<Unit, Any?> {
        if (!perItem) {
            return mapOf(MEMBER to result.value.raw)
        }
        if (!result.hasOwnUnits) {
            return allUnits.associateWith { result.value.raw }
        }
        if (result.byFunction == null) {
            return unitsOf(result)
        }
        // Another component can have divided an item further, and then its value is in each part
        val partsByItem = allUnits.filter { it.element >= 0 && it.item != null }.groupBy { it.item }
        val valuesByUnit = LinkedHashMap<Unit, Any?>()
        for ((unit, value) in unitsOf(result)) {
            val parts = if (unit.element < 0) partsByItem[unit.item] else null
            (parts ?: listOf(unit)).forEach { valuesByUnit[it] = value }
        }
        return valuesByUnit
    }

    private fun populationRow(population: PopulationDef, units: List<Unit>): StratumPopulationRow {
        if (!evaluation.isMemberIn(population)) {
            return StratumPopulationRow(0, emptySet(), emptyList(), Members.NONE)
        }
        val observations = evaluation.observationsIn(population)
        if (evaluation.group.isBooleanBasis) {
            return StratumPopulationRow(
                1,
                emptySet(),
                observed(observations),
                evaluation.members(emptyList()),
            )
        }
        val populationItems = evaluation.itemKeys(population)
        val unitItems = units.mapNotNull { it.item }
        // Values that are not about particular items hold for all of the member's
        val items =
            if (unitItems.isEmpty()) populationItems
            else {
                val retained = populationItems.toHashSet()
                unitItems.filter { it in retained }
            }
        val counted = items.toHashSet()
        return StratumPopulationRow(
            items.size,
            emptySet(),
            observed(
                observations.filter {
                    values.isResource(it.inputResource) &&
                        values.itemKey(it.inputResource) in counted
                }
            ),
            evaluation.members(items),
        )
    }

    private fun observed(observations: List<ObservationEntry>): List<ObservedValue> =
        observations.mapNotNull { it.observation }.map(GroupEvaluation::observed)

    private companion object {
        val MEMBER = Unit(null)
    }
}
