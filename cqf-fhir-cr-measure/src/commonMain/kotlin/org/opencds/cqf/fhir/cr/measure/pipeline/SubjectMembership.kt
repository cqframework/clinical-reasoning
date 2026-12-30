package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.CqlValueSet
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.ScoringPopulations

/**
 * Which of a group's populations each of one subject's items counts in. CQL evaluates every
 * criteria on its own, and this step after it relates the populations as the measure's scoring
 * requires, such as that only items in the denominator count in the numerator. It always applies.
 * Whoever wants what CQL returned takes the CQL results, which are the stage before this one.
 *
 * Classifying reads only this subject's CQL results and changes nothing else, so its cost does not
 * depend on the size of the cohort. It comes before the observation functions, and decides which
 * items they are needed for.
 */
internal class SubjectMembership private constructor(val items: List<Item>) {

    /**
     * An item that any population's criteria returned, and the populations it counts in, if any.
     */
    class Item(val value: Any?, val populations: Set<MeasurePopulationType>)

    private val itemsByPopulation = HashMap<MeasurePopulationType, CqlValueSet<Any?>>()

    init {
        for (item in items) {
            for (type in item.populations) {
                itemsByPopulation.getOrPut(type) { CqlValueSet() }.add(item.value)
            }
        }
    }

    /** The subject's items that count in the population, or null when there are none. */
    fun itemsIn(population: PopulationDef?): CqlValueSet<Any?>? =
        population?.let { itemsByPopulation[it.type] }

    /**
     * The criteria items whose observations count, in the order that CQL returned them. An
     * observation counts when its item is still in the population it observes and is not in that
     * population's exclusion.
     *
     * All of a subject's observations are kept or dropped together where evaluation does so: when
     * any criteria item has been removed from the population, and, for ratio measures, when any is
     * in the exclusion.
     *
     * @param population the population the observations refer to
     * @param criteriaItems what CQL returned for that population
     */
    fun itemsToObserve(
        group: GroupDef,
        population: PopulationDef,
        criteriaItems: Iterable<Any?>,
    ): List<Any?> {
        val ratio = group.measureScoring != MeasureScoring.CONTINUOUSVARIABLE
        val observed = if (ratio) population.type else MEASUREPOPULATION
        val kept = itemsByPopulation[observed].orEmpty()
        val excluded = itemsByPopulation[exclusionFor(observed)].orEmpty()

        return when {
            criteriaItems.any { it !in kept } -> emptyList()
            ratio && criteriaItems.any { it in excluded } -> emptyList()
            else -> criteriaItems.filter { it !in excluded }
        }
    }

    companion object {
        fun classify(
            group: GroupDef,
            subjectType: String,
            results: CqlEvaluationResult,
        ): SubjectMembership {
            val returnedByType = LinkedHashMap<MeasurePopulationType, CqlValueSet<Any?>>()
            val distinct = CqlValueSet<Any?>()
            for (type in ScoringPopulations.of(group.measureScoring).classified) {
                val returned = returnedFor(group.getSingle(type), subjectType, results)
                if (returned.isNotEmpty()) {
                    returnedByType[type] = returned
                    distinct.addAll(returned)
                }
            }

            // For a boolean basis the subject is the item. DSTU3 lets such criteria return lists.
            // Then what holds for the subject holds for everything in them.
            val subjectPopulations =
                if (group.isBooleanBasis) countedIn(returnedByType.keys) else null

            // Most items are in the same few combinations of populations, which then share a set
            val combinations = HashMap<Set<MeasurePopulationType>, Set<MeasurePopulationType>>()
            return SubjectMembership(
                distinct.map { value ->
                    val returned =
                        returnedByType.entries.mapNotNullTo(LinkedHashSet()) { (type, items) ->
                            type.takeIf { value in items }
                        }
                    Item(
                        value,
                        combinations.getOrPut(returned) {
                            if (subjectPopulations == null) countedIn(returned)
                            else returned intersect subjectPopulations
                        },
                    )
                }
            )
        }

        /** @param returned the populations whose criteria returned an item */
        private fun countedIn(returned: Set<MeasurePopulationType>): Set<MeasurePopulationType> {
            val counted = returned.toMutableSet()
            fun keepWithin(population: MeasurePopulationType, container: MeasurePopulationType) {
                if (container !in counted) {
                    counted -= population
                }
            }
            keepWithin(DENOMINATOR, INITIALPOPULATION)
            keepWithin(NUMERATOR, DENOMINATOR)
            keepWithin(DENOMINATOREXCLUSION, DENOMINATOR)
            if (DENOMINATOREXCLUSION in counted) {
                counted -= NUMERATOR
            }
            keepWithin(NUMERATOREXCLUSION, NUMERATOR)
            keepWithin(DENOMINATOREXCEPTION, DENOMINATOR)
            if (NUMERATOR in counted) {
                counted -= DENOMINATOREXCEPTION
            }
            keepWithin(MEASUREPOPULATION, INITIALPOPULATION)
            keepWithin(MEASUREPOPULATIONEXCLUSION, MEASUREPOPULATION)
            return counted
        }

        private fun exclusionFor(observed: MeasurePopulationType): MeasurePopulationType =
            when (observed) {
                NUMERATOR -> NUMERATOREXCLUSION
                DENOMINATOR -> DENOMINATOREXCLUSION
                else -> MEASUREPOPULATIONEXCLUSION
            }

        private fun returnedFor(
            population: PopulationDef?,
            subjectType: String,
            results: CqlEvaluationResult,
        ): CqlValueSet<Any?> {
            val value = results[population?.expression] ?: return CqlValueSet()
            return CqlValueSet(criteriaItems(subjectType, value, results))
        }

        /**
         * The population members a criteria result stands for: the subject itself for true, nothing
         * for false or null, and otherwise the value or its elements.
         */
        fun criteriaItems(
            subjectType: String,
            value: CqlExpressionValue,
            results: CqlEvaluationResult,
        ): Iterable<Any?> =
            when {
                !value.isBoolean -> value.asIterable()
                value.isTrue ->
                    listOf(
                        checkNotNull(results[subjectType]) {
                                "No result for the subject context: $subjectType"
                            }
                            .raw
                    )
                else -> emptyList()
            }
    }
}
