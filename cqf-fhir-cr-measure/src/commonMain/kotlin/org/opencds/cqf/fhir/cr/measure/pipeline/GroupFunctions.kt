package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Integer
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.cql.engine.util.createIdentityHashMap
import org.opencds.cqf.fhir.cr.measure.common.EvaluationResultFormatter
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership
import org.opencds.cqf.fhir.cr.measure.common.reference

/**
 * What the functions of a group returned for one subject's items. They are called after membership
 * is decided, and only for the items that count.
 */
internal class GroupFunctions
private constructor(private val group: GroupDef, private val current: SubjectMeasure) {
    /** @param references to the resources that the function read */
    class Observations(val entries: List<ObservationEntry>, val references: Set<String>)

    private val observations = HashMap<PopulationDef, Observations>()
    private val valuesByFunction = HashMap<String, List<FunctionResultEntry>>()

    fun observationsOf(observation: PopulationDef): Observations =
        observations[observation] ?: NOTHING_OBSERVED

    /** The value of each item, or null if the expression is not a function. */
    fun valuesOf(expression: String?): List<FunctionResultEntry>? = valuesByFunction[expression]

    private fun observe(
        observation: PopulationDef,
        membership: SubjectMembership,
        functions: ItemFunctions,
    ): Observations {
        val population = group.populations.firstOrNull { it.id == observation.criteriaReference }
        val returned = itemsOf(population)
        val entries = ArrayList<ObservationEntry>()
        val references = LinkedHashSet<String>()
        // Items mostly read the same resources, so each is only looked at once
        val read = createIdentityHashMap<Any, Boolean>()
        for (item in membership.itemsToObserve(group, population!!, returned)) {
            val result = functions.call(observation.expression!!, argument(item))
            entries += ObservationEntry(item, toQuantity(result.raw, item))
            for (resource in result.evaluatedResources) {
                if (resource != null && read.put(resource, true) == null) {
                    (resource as? ClassInstance)?.reference?.let { references += it }
                }
            }
        }
        return Observations(entries, references)
    }

    /**
     * Gives each item of the initial population its value, which all the others are within. A
     * component that is not a function has one value for the subject, which is the result of the
     * expression itself.
     */
    private fun stratify(stratifier: StratifierDef, functions: ItemFunctions) {
        for (component in stratifier.components) {
            val function = component.expression!!
            if (function in valuesByFunction || !functions.isFunction(function)) {
                continue
            }
            // Asked for all, because a population without a result is an error
            group.populations.filter { it.type != MEASUREOBSERVATION }.forEach(::itemsOf)
            val initial = group.getPopulationDefs(INITIALPOPULATION).firstOrNull() ?: continue
            valuesByFunction[function] =
                itemsOf(initial).map {
                    FunctionResultEntry(it, functions.call(function, argument(it)).raw)
                }
        }
    }

    /** What the criteria of a population returned. */
    private fun itemsOf(population: PopulationDef?): Iterable<Any?> {
        val expression =
            checkNotNull(population?.expression) {
                "PopulationDef criteria reference: expression name is missing for continuous variable observation"
            }
        val results = current.results
        val result =
            results[expression]
                ?: throw MeasureValidationException(
                    "Could not find expression result for expression: $expression. Available expressions: ${results.expressionResults.map { it.expressionName }}"
                )
        return SubjectMembership.criteriaItems(current.subjectType, result, results)
    }

    /** A function about the subject as a whole has no parameter. */
    private fun argument(item: Any?): Any? = if (group.isBooleanBasis) null else item

    /** CQL can only return a string or an integer here, and never a FHIR Quantity. */
    private fun toQuantity(result: Any?, item: Any?): QuantityDef =
        when (result) {
            is Integer -> QuantityDef(result.value.toDouble())
            is CqlString ->
                QuantityDef(
                    result.value.toDoubleOrNull()
                        ?: throw MeasureValidationException("String is not a valid number: $result")
                )
            else ->
                throw IllegalArgumentException(
                    "continuous variable observation CQL \"MeasureObservation\" function result must be of type String or Integer but was: ${EvaluationResultFormatter.printValue(item)}"
                )
        }

    companion object {
        private val NOTHING_OBSERVED = Observations(emptyList(), emptySet())

        /**
         * Calls the functions, which is only possible while the subject is being evaluated.
         *
         * @param functions null if none can be called, and then nothing is observed
         */
        fun call(
            group: GroupDef,
            current: SubjectMeasure,
            membership: SubjectMembership,
            functions: ItemFunctions?,
        ): GroupFunctions {
            val returned = GroupFunctions(group, current)
            // Nothing is asked about a group whose criteria are wrong
            if (functions != null && membership !== SubjectMembership.NONE) {
                for (observation in observationsThatCount(group)) {
                    returned.observations[observation] =
                        returned.observe(observation, membership, functions)
                }
                group.stratifiers
                    .filter { it.isNonSubjectValueStratifier }
                    .forEach { returned.stratify(it, functions) }
            }
            return returned
        }

        /** A ratio needs one for each of its sides, which refer to different populations. */
        private fun observationsThatCount(group: GroupDef): List<PopulationDef> {
            val observations = group.getPopulationDefs(MEASUREOBSERVATION)
            return when (group.measureScoring) {
                MeasureScoring.RATIO -> {
                    val sides =
                        listOf(NUMERATOR, DENOMINATOR).mapNotNull {
                            group.findRatioObservationPopulationDef(observations, it)
                        }
                    if (sides.size == 2) sides else emptyList()
                }
                MeasureScoring.CONTINUOUSVARIABLE -> observations
                else -> emptyList()
            }
        }
    }
}
