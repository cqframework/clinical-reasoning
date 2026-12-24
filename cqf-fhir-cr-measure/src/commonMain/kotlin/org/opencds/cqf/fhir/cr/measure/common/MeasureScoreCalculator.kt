package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic
import org.cqframework.cql.shared.BigDecimal
import org.cqframework.cql.shared.RoundingMode
import org.cqframework.cql.shared.ZERO

/**
 * Pure mathematical functions for measure scoring calculations, for [MeasureScorer], for scorers
 * that operate on MeasureReport resources, and for clients with scoring or aggregation logic of
 * their own.
 * - **Proportion/Ratio**: `(n - nx) / (d - dx - de)`
 * - **Ratio Continuous Variable**: `numeratorAggregate / denominatorAggregate`
 * - **Continuous Variable**: Aggregates using SUM, AVG, MIN, MAX, MEDIAN, COUNT
 *
 * [MeasureScorer]: org.opencds.cqf.fhir.cr.measure.pipeline.MeasureScorer
 */
object MeasureScoreCalculator {

    /** How many significant digits a quotient is rounded to, half up. */
    private const val DIVISION_DIGITS = 17

    /**
     * Calculate proportion/ratio score using the formula: `(n - nx) / (d - dx - de)`
     *
     * Used for PROPORTION and RATIO scoring types (non-continuous-variable). For example, a
     * numerator of 4 with 1 excluded, and a denominator of 6 with 1 excluded and 1 exception, score
     * 3 / 4 = 0.75.
     *
     * @return The calculated score, or `null` if the effective denominator is 0
     */
    @JvmStatic
    fun calculateProportionScore(
        numerator: Int,
        numeratorExclusion: Int,
        denominator: Int,
        denominatorExclusion: Int,
        denominatorException: Int,
    ): Double? {
        val effectiveNumerator = numerator - numeratorExclusion
        val effectiveDenominator = denominator - denominatorExclusion - denominatorException
        return if (effectiveDenominator == 0) null
        else effectiveNumerator / effectiveDenominator.toDouble()
    }

    @JvmStatic
    fun scoreGroupAccordingToIncreaseImprovementNotation(
        originalScore: Double?,
        isIncreaseImprovementNotation: Boolean,
    ): Double? =
        when {
            // A ratio of observations can be negative, and has no score then
            originalScore == null || !(originalScore >= 0) -> null
            isIncreaseImprovementNotation -> originalScore
            else -> 1 - originalScore
        }

    /**
     * Calculate ratio score for continuous variable measures: `numeratorAggregate /
     * denominatorAggregate`
     *
     * Used for RATIO measures with MEASUREOBSERVATION populations where numerator and denominator
     * have separate observation aggregates.
     *
     * @return The calculated score, or `null` if either is missing, if the denominator is 0, or if
     *   the numerator is 0 and the denominator negative
     */
    @JvmStatic
    fun calculateRatioScore(numeratorAggregate: Double?, denominatorAggregate: Double?): Double? {
        if (numeratorAggregate == null || denominatorAggregate == null) {
            return null
        }
        // Compared as primitives, for which -0.0 is 0.0
        val numerator: Double = numeratorAggregate
        val denominator: Double = denominatorAggregate
        return when {
            denominator == 0.0 -> null
            numerator == 0.0 -> if (denominator > 0.0) 0.0 else null
            else -> numerator / denominator
        }
    }

    /**
     * Aggregate a list of QuantityDef values using the specified method.
     *
     * Used for CONTINUOUSVARIABLE and RATIO continuous variable scoring. The median of an even
     * count is the average of the middle two.
     *
     * @return the aggregate, or `null` if quantities is empty
     * @throws MeasureValidationException if method is N_A (NO-OP)
     */
    @JvmStatic
    fun aggregateContinuousVariable(
        quantities: List<QuantityDef?>?,
        method: ContinuousVariableObservationAggregateMethod,
    ): QuantityDef? {
        if (quantities.isNullOrEmpty()) {
            return null
        }
        val decimals = quantities.mapNotNull { it?.value?.toDecimal() }
        return QuantityDef.fromBigDecimal(aggregateContinuousVariableBigDecimal(decimals, method))
    }

    @JvmStatic
    fun aggregateContinuousVariableBigDecimal(
        quantities: List<BigDecimal?>?,
        method: ContinuousVariableObservationAggregateMethod,
    ): BigDecimal {
        val values = quantities.orEmpty().filterNotNull()
        if (values.isEmpty()) {
            return ZERO
        }
        return when (method) {
            ContinuousVariableObservationAggregateMethod.COUNT -> BigDecimal(values.size)
            ContinuousVariableObservationAggregateMethod.MEDIAN -> median(values)
            ContinuousVariableObservationAggregateMethod.SUM -> values.sum()
            ContinuousVariableObservationAggregateMethod.MAX -> values.reduce(::larger)
            ContinuousVariableObservationAggregateMethod.MIN -> values.reduce(::smaller)
            ContinuousVariableObservationAggregateMethod.AVG ->
                divide(values.sum(), BigDecimal(values.size))
            ContinuousVariableObservationAggregateMethod.N_A ->
                throw MeasureValidationException(
                    "Aggregate method must be provided for continuous variable scoring, but is NO-OP."
                )
        }
    }

    private fun List<BigDecimal>.sum(): BigDecimal = fold(ZERO) { sum, value -> sum.add(value) }

    internal fun larger(a: BigDecimal, b: BigDecimal): BigDecimal = if (b.compareTo(a) > 0) b else a

    internal fun smaller(a: BigDecimal, b: BigDecimal): BigDecimal =
        if (b.compareTo(a) < 0) b else a

    /** With the digits that the number is written with, rather than its exact binary value. */
    internal fun Double.toDecimal(): BigDecimal = BigDecimal(toString())

    private fun median(values: List<BigDecimal>): BigDecimal {
        val sorted = values.sortedWith { a, b -> a.compareTo(b) }
        val middle = sorted.size / 2
        return if (sorted.size % 2 != 0) sorted[middle]
        else divide(sorted[middle - 1].add(sorted[middle]), BigDecimal(2))
    }

    /** Rounded to a number of significant digits, as `java.math.MathContext` does. */
    internal fun divide(dividend: BigDecimal, divisor: BigDecimal): BigDecimal {
        if (dividend.compareTo(ZERO) == 0) {
            return ZERO
        }
        var scale = DIVISION_DIGITS
        while (true) {
            val digits =
                dividend
                    .divide(divisor, scale, RoundingMode.DOWN)
                    .abs()
                    .scaleByPowerOfTen(scale)
                    .toPlainString()
            if (digits != "0") {
                val places = scale + DIVISION_DIGITS - digits.length
                return dividend.divide(divisor, places, RoundingMode.HALF_UP)
            }
            scale += DIVISION_DIGITS
        }
    }
}
