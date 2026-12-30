package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.PopulationDef

/** What the functions of one group returned for one subject's items. */
internal class FunctionResults(
    private val observations: Map<PopulationDef, Observations>,
    private val valuesByFunction: Map<String, List<ItemValue>>,
) {
    /** An item that counts, and what the observation function returned for it. */
    class Observation(val item: Any?, val value: Double)

    /** @param references to the resources that the function read */
    class Observations(val entries: List<Observation>, val references: Set<String>)

    /** An item of the initial population, and the value that a stratifier function gave it. */
    class ItemValue(val item: Any?, val value: Any?)

    fun observationsOf(observation: PopulationDef): Observations =
        observations[observation] ?: NOTHING_OBSERVED

    /** The value of each item, or null if the expression is not a function. */
    fun valuesOf(expression: String?): List<ItemValue>? = valuesByFunction[expression]

    companion object {
        private val NOTHING_OBSERVED = Observations(emptyList(), emptySet())

        /** When no function was called. */
        val NONE = FunctionResults(emptyMap(), emptyMap())
    }
}
