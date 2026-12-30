package org.opencds.cqf.fhir.cr.measure.core

/**
 * Indicate whether a given [org.opencds.cqf.fhir.cr.measure.core.StratifierDef] is criteria or
 * value based.
 */
enum class MeasureStratifierType(val textValue: String) {
    CRITERIA("criteria"),
    VALUE("value"),
    NON_SUBJECT_VALUE("non-subject-value"),
}
