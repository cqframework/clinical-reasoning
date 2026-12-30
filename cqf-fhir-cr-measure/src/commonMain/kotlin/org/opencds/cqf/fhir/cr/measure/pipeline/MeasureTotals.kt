package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.GroupResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.Listed
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.SdeResource
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.SdeRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratifierResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratumPopulationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratumValue

/**
 * Totals for one measure over any number of subjects. A cohort can be split, each part added up
 * separately, and the parts merged in any order: the totals are the same as for the whole.
 *
 * One subject's rows are totals too, of a cohort of one.
 *
 * Its size depends on the number of strata and distinct supplemental data values and not on the
 * number of subjects, except for subject lists, medians, errors of subjects, and criteria
 * stratifiers with a non-boolean basis.
 */
class MeasureTotals(@get:JvmName("definition") val definition: MeasureDef) : JvmSerializable {

    internal val groups: List<GroupTotals> = definition.groups.map(::GroupTotals)

    /** By value key, for each supplemental data element. */
    internal val sdes: List<MutableMap<String, SdeTotal>> = definition.sdes.map { LinkedHashMap() }

    internal var details: IndividualDetails? = null
        private set

    // Each part of a cohort finds the same error in a measure
    private val allErrors = LinkedHashSet<EvaluationError>()

    @get:JvmName("errors")
    val errors: List<EvaluationError>
        get() = allErrors.toList()

    /** A measure with an error keeps it, however many subjects there are. */
    constructor(measure: CheckedMeasure) : this(measure.definition) {
        measure.error?.let { allErrors += it }
    }

    fun add(rows: MeasureRows): MeasureTotals {
        rows.groups.forEachIndexed { i, group -> groups[i].add(group) }
        rows.sdes.forEach { addSde(it.sde, it.valueKey, SdeTotal(it)) }
        allErrors += rows.errors
        addDetails(rows.details)
        return this
    }

    private fun addSde(sde: Int, key: String, total: SdeTotal) {
        val values = sdes[sde]
        values[key] = values[key]?.plus(total) ?: total
    }

    private fun addDetails(other: IndividualDetails?) {
        if (other != null) {
            check(details == null) { "An individual report has only one subject" }
            details = other
        }
    }

    /** Adds the other's totals to this one. The other must not be used afterwards. */
    fun merge(other: MeasureTotals): MeasureTotals {
        require(definition == other.definition) {
            "Totals of ${other.definition} cannot be merged into those of $definition"
        }
        groups.forEachIndexed { i, group -> group.merge(other.groups[i]) }
        other.sdes.forEachIndexed { sde, values ->
            values.forEach { (key, total) -> addSde(sde, key, total) }
        }
        allErrors += other.allErrors
        addDetails(other.details)
        return this
    }

    /** Totals for one population, of a group or a stratum. */
    internal class PopulationTotals(population: PopulationDef) : JvmSerializable {
        var count = 0
            private set

        var observationCount = 0
            private set

        val observations = ObservationTotals(population.aggregateMethod)
        val subjects = LinkedHashSet<String>()
        val resources = ArrayList<String>()
        private val criteriaItems = HashSet<String>()

        /** The number of distinct criteria items, which can be the same for several subjects. */
        val distinctCriteriaItems: Int
            get() = criteriaItems.size

        fun addCount(added: Int) {
            count += added
        }

        fun observe(observed: Double) {
            observations.add(observed)
            observationCount++
        }

        fun add(row: StratumPopulationRow) {
            count += row.count
            criteriaItems += row.criteriaItems
            row.observations.forEach(observations::add)
            add(row.listed)
        }

        fun add(listed: Listed) {
            subjects += listed.subjects
            resources += listed.resources
        }

        fun merge(other: PopulationTotals) {
            count += other.count
            criteriaItems += other.criteriaItems
            observations.merge(other.observations)
            observationCount += other.observationCount
            subjects += other.subjects
            resources += other.resources
        }
    }

    internal class GroupTotals(private val group: GroupDef) : JvmSerializable {
        val populations: List<PopulationTotals> = group.populations.map(::PopulationTotals)
        val stratifiers: List<StratifierTotals> =
            group.stratifiers.map { StratifierTotals(group, it) }

        fun add(result: GroupResult) {
            populations.forEachIndexed { i, totals ->
                val type = group.populations[i].type
                val counted =
                    if (type == MEASUREOBSERVATION) {
                        val rows = result.observations.filter { it.population == i }
                        rows.forEach { totals.observe(it.observed) }
                        rows.size
                    } else {
                        result.items.count { type in it.populations }
                    }
                totals.addCount(if (group.isBooleanBasis) minOf(counted, 1) else counted)
            }
            result.listed.forEachIndexed { i, listed -> populations[i].add(listed) }
            result.stratifiers.forEachIndexed { i, stratifier -> stratifiers[i].add(stratifier) }
        }

        fun merge(other: GroupTotals) {
            merge(populations, other.populations)
            stratifiers.forEachIndexed { i, stratifier -> stratifier.merge(other.stratifiers[i]) }
        }
    }

    internal class StratifierTotals(private val group: GroupDef, stratifier: StratifierDef) :
        JvmSerializable {
        private var anyPerItem = false

        // Once any subject has values per item, subjects that have none are left out of the
        // stratifier. That is only known when all have been added, so their strata are kept apart.
        private val perItem = LinkedHashMap<Set<StratumValue>, List<PopulationTotals>>()
        private val perSubject = LinkedHashMap<Set<StratumValue>, List<PopulationTotals>>()

        val strata: Map<Set<StratumValue>, List<PopulationTotals>>
            get() = if (anyPerItem) perItem else perSubject

        init {
            if (stratifier.isCriteriaStratifier) {
                // Always has its one stratum, even if no subject is in it
                stratum(perSubject, emptySet())
            }
        }

        private fun stratum(
            strata: MutableMap<Set<StratumValue>, List<PopulationTotals>>,
            values: Set<StratumValue>,
        ): List<PopulationTotals> =
            strata.getOrPut(values) { group.populations.map(::PopulationTotals) }

        fun add(result: StratifierResult) {
            anyPerItem = anyPerItem || result.perItem
            val itsStrata = if (result.perItem) perItem else perSubject
            for (row in result.strata) {
                val totals = stratum(itsStrata, row.values)
                totals.zip(row.populations).forEach { (total, itsRow) -> total.add(itsRow) }
            }
        }

        fun merge(other: StratifierTotals) {
            anyPerItem = anyPerItem || other.anyPerItem
            other.perItem.forEach { (values, totals) -> merge(stratum(perItem, values), totals) }
            other.perSubject.forEach { (values, totals) ->
                merge(stratum(perSubject, values), totals)
            }
        }
    }

    internal data class SdeTotal(
        val display: String?,
        val count: Long,
        val resource: SdeResource?,
    ) : JvmSerializable {
        constructor(row: SdeRow) : this(row.display, row.count, row.resource)

        fun plus(other: SdeTotal): SdeTotal {
            // A resource that any subject's criteria used is referred to and not contained
            val merged = if (resource?.json == null) resource else other.resource
            return SdeTotal(display, count + other.count, merged)
        }
    }

    private companion object {
        fun merge(into: List<PopulationTotals>, from: List<PopulationTotals>) =
            into.forEachIndexed { i, totals -> totals.merge(from[i]) }
    }
}
