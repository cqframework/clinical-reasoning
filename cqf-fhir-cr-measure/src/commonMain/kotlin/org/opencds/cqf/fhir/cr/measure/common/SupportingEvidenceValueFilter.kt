package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.List as CqlList
import org.opencds.cqf.cql.engine.runtime.Tuple
import org.opencds.cqf.cql.engine.runtime.Value

/**
 * Decides whether a CQL expression result is in scope to be surfaced as supporting evidence.
 * Selection is per expression, not per leaf: a value containing anything out of scope takes the
 * whole expression out.
 */
object SupportingEvidenceValueFilter {

    private const val MAX_DEPTH = 25

    @JvmStatic
    fun isSupported(value: Any?, model: FhirModel): Boolean = isSupported(value, model, 0)

    private fun isSupported(value: Any?, model: FhirModel, depth: Int): Boolean =
        when {
            depth > MAX_DEPTH -> false
            // null is representable: it encodes as a data-absent marker
            value == null -> true
            // FHIR resources encode as reference strings; FHIR elements have no reference form
            value is ClassInstance -> model.isResource(value)
            value is CqlList -> value.all { isSupported(it, model, depth + 1) }
            value is Interval ->
                isSupported(value.low, model, depth + 1) &&
                    isSupported(value.high, model, depth + 1)
            value is Tuple -> value.elements.values.all { isSupported(it, model, depth + 1) }
            // Anything that is not an engine value did not come from a top-level define, e.g. the
            // accumulators FunctionEvaluationHandler merges into the per-subject results.
            else -> value is Value
        }
}
