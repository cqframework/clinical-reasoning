package org.opencds.cqf.fhir.cr.measure.pipeline

import org.cqframework.cql.shared.BigDecimal
import org.cqframework.cql.shared.ZERO
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator.larger
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator.smaller
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator.toDecimal

/**
 * Running totals of an observation, enough for its aggregate method. Only a median needs the values
 * themselves. Sums are exact, so the order in which values are added does not matter.
 */
internal class ObservationTotals(
    private val method: ContinuousVariableObservationAggregateMethod?
) : JvmSerializable {

    private var count = 0
    private var sum: BigDecimal = ZERO
    private var min: BigDecimal? = null
    private var max: BigDecimal? = null
    private val values = ArrayList<BigDecimal>()

    fun add(observed: Double) {
        val value = observed.toDecimal()
        count++
        sum = sum.add(value)
        min = min?.let { smaller(it, value) } ?: value
        max = max?.let { larger(it, value) } ?: value
        if (method == ContinuousVariableObservationAggregateMethod.MEDIAN) {
            values += value
        }
    }

    fun merge(other: ObservationTotals) {
        val otherMin = other.min ?: return
        val otherMax = other.max ?: return
        count += other.count
        sum = sum.add(other.sum)
        min = min?.let { smaller(it, otherMin) } ?: otherMin
        max = max?.let { larger(it, otherMax) } ?: otherMax
        values += other.values
    }

    /**
     * The same result as [MeasureScoreCalculator.aggregateContinuousVariable] over all the values,
     * or null if there are none.
     */
    fun aggregate(): Double? {
        if (count == 0) {
            return null
        }
        val total =
            when (checkNotNull(method) { "The observation has no aggregate method" }) {
                ContinuousVariableObservationAggregateMethod.COUNT -> BigDecimal(count)
                ContinuousVariableObservationAggregateMethod.SUM -> sum
                ContinuousVariableObservationAggregateMethod.MIN -> min!!
                ContinuousVariableObservationAggregateMethod.MAX -> max!!
                ContinuousVariableObservationAggregateMethod.AVG ->
                    MeasureScoreCalculator.divide(sum, BigDecimal(count))
                ContinuousVariableObservationAggregateMethod.MEDIAN ->
                    MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(values, method)
                // The calculator reports a missing method
                ContinuousVariableObservationAggregateMethod.N_A ->
                    MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                        listOf(sum),
                        method,
                    )
            }
        return total.toDouble()
    }
}
