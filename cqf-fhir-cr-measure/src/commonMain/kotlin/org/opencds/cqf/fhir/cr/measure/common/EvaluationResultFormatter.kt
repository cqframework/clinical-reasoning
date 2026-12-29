package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic
import org.opencds.cqf.cql.engine.runtime.ClassInstance

/** Formats CQL results into human-readable strings, for messages and debugging. */
object EvaluationResultFormatter {

    /** The reference of a resource, and otherwise CQL's own text form. */
    @JvmStatic
    fun printValue(value: Any?): String = (value as? ClassInstance)?.reference ?: value.toString()
}
