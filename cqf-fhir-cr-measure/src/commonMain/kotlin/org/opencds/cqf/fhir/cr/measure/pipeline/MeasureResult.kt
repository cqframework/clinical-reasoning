package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType

/**
 * One subject's results for one measure, as keys, flags and numbers. It holds no CQL values or FHIR
 * objects, so it can be stored, or sent to another process to be aggregated.
 *
 * Lists are in the order of the measure's definition: a group result for each group, and a
 * stratifier result for each stratifier.
 *
 * @param details only for individual reports
 */
data class MeasureResult(
    @get:JvmName("groups") val groups: List<GroupResult>,
    @get:JvmName("sdes") val sdes: List<SdeRow>,
    @get:JvmName("errors") val errors: List<EvaluationError>,
    @get:JvmName("details") val details: IndividualDetails?,
) : JvmSerializable {

    /** @param listed for each population, only for subject lists, or else empty */
    data class GroupResult(
        @get:JvmName("items") val items: List<ItemRow>,
        @get:JvmName("observations") val observations: List<ObservationRow>,
        @get:JvmName("stratifiers") val stratifiers: List<StratifierResult>,
        @get:JvmName("listed") val listed: List<Listed>,
    ) : JvmSerializable

    /**
     * Who and what a subject list names in a population or stratum.
     *
     * @param resources references to the items that are resources
     */
    data class Listed(
        @get:JvmName("subjects") val subjects: Set<String>,
        @get:JvmName("resources") val resources: List<String>,
    ) : JvmSerializable {
        internal companion object {
            val NONE = Listed(emptySet(), emptyList())
        }
    }

    /**
     * An item that any population's criteria returned.
     *
     * @param itemKey the subject for a boolean basis, and otherwise the resource reference or value
     * @param populations those that it counts in, which can be none
     */
    data class ItemRow(
        @get:JvmName("itemKey") val itemKey: String?,
        @get:JvmName("populations") val populations: Set<MeasurePopulationType>,
    ) : JvmSerializable

    /**
     * What an observation function returned for an item that counts.
     *
     * @param population the position of the measure-observation population in its group
     */
    data class ObservationRow(
        @get:JvmName("population") val population: Int,
        @get:JvmName("itemKey") val itemKey: String?,
        @get:JvmName("observed") val observed: ObservedValue,
    ) : JvmSerializable

    /**
     * @param present false when the function returned nothing for the item. The item still counts,
     *   but it takes no part in the aggregate.
     */
    data class ObservedValue(
        @get:JvmName("present") val present: Boolean,
        @get:JvmName("value") val value: Double?,
    ) : JvmSerializable

    /**
     * @param perItem whether any component gave a value for each item, or several for the subject,
     *   rather than one for the subject
     */
    data class StratifierResult(
        @get:JvmName("perItem") val perItem: Boolean,
        @get:JvmName("strata") val strata: List<StratumRow>,
    ) : JvmSerializable

    /** The subject's part of one stratum. */
    data class StratumRow(
        @get:JvmName("values") val values: Set<StratumValue>,
        @get:JvmName("populations") val populations: List<StratumPopulationRow>,
    ) : JvmSerializable

    /**
     * @param count how many times the subject counts in the stratum's population
     * @param criteriaItems for a criteria stratifier, the items behind the count, or else empty
     * @param listed only for subject lists, or else empty
     */
    data class StratumPopulationRow(
        @get:JvmName("count") val count: Int,
        @get:JvmName("criteriaItems") val criteriaItems: Set<String>,
        @get:JvmName("observations") val observations: List<ObservedValue>,
        @get:JvmName("listed") val listed: Listed,
    ) : JvmSerializable

    /**
     * A component's value. The key alone decides which stratum it belongs to.
     *
     * @param component the position of the component in its stratifier
     */
    data class StratumValue(
        @get:JvmName("component") val component: Int,
        @get:JvmName("key") val key: String,
        @get:JvmName("display") val display: String?,
    ) : JvmSerializable {
        override fun equals(other: Any?): Boolean =
            other is StratumValue && component == other.component && key == other.key

        override fun hashCode(): Int = 31 * component + key.hashCode()
    }

    /**
     * A distinct supplemental data value.
     *
     * @param sde the position of the supplemental data element in its measure
     * @param count how many times the subject has the value
     * @param resource set when the value is a resource
     */
    data class SdeRow(
        @get:JvmName("sde") val sde: Int,
        @get:JvmName("valueKey") val valueKey: String,
        @get:JvmName("display") val display: String?,
        @get:JvmName("count") val count: Long,
        @get:JvmName("resource") val resource: SdeResource?,
    ) : JvmSerializable

    /**
     * @param reference such as `Encounter/1`
     * @param json the resource, or null when the measure's criteria also used it, because a report
     *   then refers to it and does not contain it
     */
    data class SdeResource(
        @get:JvmName("reference") val reference: String,
        @get:JvmName("json") val json: String?,
    ) : JvmSerializable

    internal companion object {
        /** For a subject about whom nothing is known but these. */
        fun ofErrors(errors: List<EvaluationError>) =
            MeasureResult(emptyList(), emptyList(), errors, null)
    }
}
