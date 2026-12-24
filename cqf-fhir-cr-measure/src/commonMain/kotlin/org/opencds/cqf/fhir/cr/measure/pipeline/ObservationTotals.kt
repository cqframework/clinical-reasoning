package org.opencds.cqf.fhir.cr.measure.pipeline

import org.cqframework.cql.shared.BigDecimal
import org.cqframework.cql.shared.ZERO
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator.larger
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator.smaller
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator.toDecimal
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue

/**
 * Running totals of an observation, enough for its aggregate method. Only a median needs the values
 * themselves. Sums are exact, so the order in which values are added does not matter.
 */
internal class ObservationTotals(
    private val method: ContinuousVariableObservationAggregateMethod?
) : JvmSerializable {

    private var anyPresent = false
    private var count = 0
    private var sum: BigDecimal = ZERO
    private var min: BigDecimal? = null
    private var max: BigDecimal? = null
    private val values = ArrayList<BigDecimal>()

    fun add(observed: ObservedValue) {
        anyPresent = anyPresent || observed.present
        val value = observed.value?.toDecimal() ?: return
        count++
        sum = sum.add(value)
        min = min?.let { smaller(it, value) } ?: value
        max = max?.let { larger(it, value) } ?: value
        if (method == ContinuousVariableObservationAggregateMethod.MEDIAN) {
            values += value
        }
    }

    fun merge(other: ObservationTotals) {
        anyPresent = anyPresent || other.anyPresent
        val otherMin = other.min ?: return
        val otherMax = other.max ?: return
        count += other.count
        sum = sum.add(other.sum)
        min = min?.let { smaller(it, otherMin) } ?: otherMin
        max = max?.let { larger(it, otherMax) } ?: otherMax
        values += other.values
    }

    /**
     * The same result as [MeasureScoreCalculator.aggregateContinuousVariable] over all the values.
     */
    fun aggregate(): QuantityDef? {
        if (!anyPresent) {
            return null
        }
        if (count == 0) {
            return QuantityDef.fromBigDecimal(ZERO)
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
        return QuantityDef.fromBigDecimal(total)
    }
}
