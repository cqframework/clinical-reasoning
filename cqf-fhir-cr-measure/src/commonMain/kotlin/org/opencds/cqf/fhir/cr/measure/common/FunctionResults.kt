package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/**
 * An item of the population and what the observation function returned for it. The item can be any
 * CQL value, because a population basis doesn't have to be a resource type.
 */
data class ObservationEntry(
    @get:JvmName("inputResource") val inputResource: Any?,
    @get:JvmName("observation") val observation: QuantityDef?,
)

/** An item of the population and the value that the function gave it. */
data class FunctionResultEntry(
    @get:JvmName("input") val input: Any?,
    @get:JvmName("output") val output: Any?,
)
