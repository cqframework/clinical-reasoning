package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * The results of one observation function for one subject. A type of its own, and not a list, so
 * that [CqlExpressionValue.asIterable] doesn't take it apart.
 */
class ObservationAccumulator(entries: List<ObservationEntry>) {
    @get:JvmName("entries") val entries: List<ObservationEntry> = entries.immutableCopy()
}

/**
 * An item of the population and what the observation function returned for it. The item can be any
 * CQL value, because a population basis doesn't have to be a resource type.
 */
data class ObservationEntry(
    @get:JvmName("inputResource") val inputResource: Any?,
    @get:JvmName("observation") val observation: QuantityDef?,
)

/** The results of one stratifier function for one subject, like [ObservationAccumulator]. */
class FunctionResultAccumulator(entries: List<FunctionResultEntry>) {
    @get:JvmName("entries") val entries: List<FunctionResultEntry> = entries.immutableCopy()
}

/** An item of the population and the value that the function gave it. */
data class FunctionResultEntry(
    @get:JvmName("input") val input: Any?,
    @get:JvmName("output") val output: Any?,
)
