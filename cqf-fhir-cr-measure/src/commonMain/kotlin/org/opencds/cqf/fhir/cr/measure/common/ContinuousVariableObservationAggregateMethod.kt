package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic

/** All continuous variable scoring aggregation methods. */
enum class ContinuousVariableObservationAggregateMethod(val text: String?) {
    AVG("average"),
    COUNT("count"),
    MAX("maximum"),
    MEDIAN("median"),
    MIN("minimum"),
    SUM("sum"),
    N_A(null);

    companion object {
        @JvmStatic
        fun fromString(text: String?): ContinuousVariableObservationAggregateMethod? =
            entries.firstOrNull { it.text == text }
    }
}
