package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Integer
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.cql.engine.util.createIdentityHashMap
import org.opencds.cqf.fhir.cr.measure.common.EvaluationResultFormatter
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.pipeline.FunctionResults.ItemValue
import org.opencds.cqf.fhir.cr.measure.pipeline.FunctionResults.Observation
import org.opencds.cqf.fhir.cr.measure.pipeline.FunctionResults.Observations

/**
 * Calls the functions of one group for one subject's items, which is only possible while the
 * subject is being evaluated.
 */
internal class GroupFunctions(
    private val current: SubjectMeasure,
    private val group: GroupDef,
    private val membership: SubjectMembership,
    private val functions: ItemFunctions,
) {
    fun call(): FunctionResults {
        val observations = observationsThatCount().associateWith(::observe)
        return FunctionResults(observations, stratifierValues())
    }

    /** A ratio needs one for each of its sides, which refer to different populations. */
    private fun observationsThatCount(): List<PopulationDef> {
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

    private fun observe(observation: PopulationDef): Observations {
        val population = group.populations.firstOrNull { it.id == observation.criteriaReference }
        val returned = itemsOf(population)
        val entries = ArrayList<Observation>()
        val references = LinkedHashSet<String>()
        // Items mostly read the same resources, so each is only looked at once
        val read = createIdentityHashMap<Any, Boolean>()
        for (item in membership.itemsToObserve(group, population!!, returned)) {
            val result = functions.call(observation.expression!!, argument(item))
            entries += Observation(item, toNumber(result.raw, item))
            for (resource in result.evaluatedResources) {
                if (resource != null && read.put(resource, true) == null) {
                    (resource as? ClassInstance)?.reference?.let { references += it }
                }
            }
        }
        return Observations(entries, references)
    }

    /**
     * The value that each stratifier function gives to each item of the initial population, which
     * all the others are within. A component that is not a function has one value for the subject,
     * which is the result of the expression itself.
     */
    private fun stratifierValues(): Map<String, List<ItemValue>> {
        val stratifierFunctions =
            group.stratifiers
                .filter { it.isNonSubjectValueStratifier }
                .flatMap { it.components }
                .map { it.expression!! }
                .distinct()
                .filter(functions::isFunction)
        if (stratifierFunctions.isEmpty()) {
            return emptyMap()
        }
        // Asked for all, because a population without a result is an error
        group.populations.filter { it.type != MEASUREOBSERVATION }.forEach(::itemsOf)
        val initial = group.getPopulationDefs(INITIALPOPULATION).firstOrNull() ?: return emptyMap()
        val items = itemsOf(initial)
        return stratifierFunctions.associateWith { function ->
            items.map { ItemValue(it, functions.call(function, argument(it)).raw) }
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
    private fun toNumber(result: Any?, item: Any?): Double =
        when (result) {
            is Integer -> result.value.toDouble()
            is CqlString ->
                result.value.toDoubleOrNull()
                    ?: throw MeasureValidationException("String is not a valid number: $result")
            else ->
                throw IllegalArgumentException(
                    "continuous variable observation CQL \"MeasureObservation\" function result must be of type String or Integer but was: ${EvaluationResultFormatter.printValue(item)}"
                )
        }
}
