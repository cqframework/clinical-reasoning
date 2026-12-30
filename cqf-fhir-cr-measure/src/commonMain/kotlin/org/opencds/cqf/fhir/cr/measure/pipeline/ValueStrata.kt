package org.opencds.cqf.fhir.cr.measure.pipeline

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.pipeline.FunctionResults.ItemValue
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratumValue

private val logger = KotlinLogging.logger {}

/**
 * Finds the strata that a value stratifier puts one subject in: one for each combination of its
 * components' values. How the subject counts in them is not decided here.
 *
 * A component has a single value for the subject, such as its gender, or several. Usually those are
 * from a function, which gives each item a value. Then the items are divided between strata, and a
 * component with a single value has that value in all of them.
 */
internal class ValueStrata(private val group: SubjectGroup, private val values: FhirValues) {

    /** @param perItem whether any component is a function or a list, even one without elements */
    class Strata(val perItem: Boolean, val strata: List<Stratum>)

    /**
     * @param items the keys of those in the stratum. If there are none, its values are about the
     *   subject, and it holds for all of the subject's items.
     */
    class Stratum(val combination: Set<StratumValue>, val items: List<String>)

    /** What a value is about. */
    private sealed interface Target {
        /** Its key, if the value is about one. */
        val item: String?
            get() = null
    }

    private object WholeSubject : Target

    private data class WholeItem(override val item: String) : Target

    /** An item with several values is in a stratum for each of them. */
    private data class ItemPart(override val item: String, val position: Int) : Target

    /** One of several values of the subject, which are not about particular items. */
    private data class SubjectPart(val position: Int, val text: String?) : Target

    private sealed interface ComponentResult

    private class SingleValue(val value: Any?) : ComponentResult

    private sealed class SeveralValues(val byTarget: Map<Target, Any?>) : ComponentResult

    /** What a function gave to each item. */
    private class ValuesOfItems(byTarget: Map<Target, Any?>) : SeveralValues(byTarget)

    /** A list. */
    private class ValuesOfSubject(byTarget: Map<Target, Any?>) : SeveralValues(byTarget)

    fun of(stratifier: StratifierDef): Strata {
        val results = stratifier.components.map(::resultOf)
        val several = results.filterIsInstance<SeveralValues>()
        val targets = if (several.isEmpty()) setOf(WholeSubject) else targetsOf(several)
        val partsByItem = targets.filterIsInstance<ItemPart>().groupBy { it.item }

        val combinations = LinkedHashMap<Target, MutableSet<StratumValue>>()
        results.forEachIndexed { component, result ->
            val byTarget =
                when (result) {
                    null -> emptyMap()
                    is SingleValue -> targets.associateWith { result.value }
                    is ValuesOfItems -> giveToParts(result.byTarget, partsByItem)
                    is ValuesOfSubject -> result.byTarget
                }
            for ((target, value) in byTarget) {
                combinations.getOrPut(target) { LinkedHashSet() } += stratumValue(component, value)
            }
        }

        val targetsByStratum = combinations.entries.groupBy({ it.value }, { it.key })
        return Strata(
            perItem = several.isNotEmpty(),
            targetsByStratum.map { (combination, its) ->
                Stratum(combination, its.mapNotNull { it.item })
            },
        )
    }

    /** What any component has a value for. An item that one of them divides is only in parts. */
    private fun targetsOf(results: List<SeveralValues>): Set<Target> {
        val targets = results.flatMapTo(LinkedHashSet()) { it.byTarget.keys }
        val divided = targets.filterIsInstance<ItemPart>().mapTo(HashSet()) { it.item }
        targets.removeAll { it is WholeItem && it.item in divided }
        return targets
    }

    /** The value of an item that another component divides is that of each part. */
    private fun giveToParts(
        byTarget: Map<Target, Any?>,
        partsByItem: Map<String, List<ItemPart>>,
    ): Map<Target, Any?> {
        val given = LinkedHashMap<Target, Any?>()
        for ((target, value) in byTarget) {
            val parts = if (target is WholeItem) partsByItem[target.item] else null
            for (each in parts ?: listOf(target)) {
                given[each] = value
            }
        }
        return given
    }

    private fun stratumValue(component: Int, value: Any?): StratumValue {
        val described = values.describe(value)
        return StratumValue(component, described.key, described.text)
    }

    /** @return null if the subject is to be left out of the component */
    private fun resultOf(component: StratifierComponentDef): ComponentResult? {
        val ofItems = group.valuesOf(component.expression)
        if (ofItems != null) {
            return ValuesOfItems(valuesOfItems(ofItems))
        }
        val result = group.resultOf(component.expression)
        if (result == null || result.isNull) {
            logger.warn {
                "Stratifier component expression '${component.expression}' returned null result"
            }
            // Items without a value belong in a stratum for that
            return if (group.definition.isBooleanBasis) null else SingleValue(null)
        }
        return if (result.isIterable) ValuesOfSubject(valuesOfSubject(result.asIterable()))
        else SingleValue(result.raw)
    }

    private fun valuesOfItems(ofItems: List<ItemValue>): Map<Target, Any?> {
        val byTarget = LinkedHashMap<Target, Any?>()
        for (itemValue in ofItems) {
            val item = values.itemKey(itemValue.item).toString()
            val elements = elementsOf(itemValue.value)
            if (elements.size == 1) {
                byTarget[WholeItem(item)] = elements[0]
            } else {
                elements.forEachIndexed { i, element -> byTarget[ItemPart(item, i)] = element }
            }
        }
        return byTarget
    }

    private fun valuesOfSubject(elements: Iterable<Any?>): Map<Target, Any?> {
        val byTarget = LinkedHashMap<Target, Any?>()
        elements.forEachIndexed { position, value ->
            val key = values.itemKey(value)
            val target =
                if (key != null && values.hasId(value)) WholeItem(key)
                else SubjectPart(position, key)
            byTarget[target] = value
        }
        return byTarget
    }

    /** The elements of a list with any, or else the value itself. */
    private fun elementsOf(value: Any?): List<Any?> =
        (value as? Iterable<*>)?.toList().orEmpty().ifEmpty { listOf(value) }
}
