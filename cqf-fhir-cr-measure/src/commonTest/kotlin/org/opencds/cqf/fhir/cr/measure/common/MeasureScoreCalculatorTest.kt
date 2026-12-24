package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.cqframework.cql.shared.BigDecimal
import org.cqframework.cql.shared.ONE
import org.cqframework.cql.shared.ZERO

/**
 * Comprehensive unit tests for [MeasureScoreCalculator].
 *
 * Tests all scoring algorithms with valid inputs, edge cases, and error conditions.
 */
class MeasureScoreCalculatorTest {

    // ========== calculateProportionScore Tests ==========

    @Test
    fun testCalculateProportionScore_ValidInputs() {
        // (4-1) / (6-1-1) = 0.75
        val score = MeasureScoreCalculator.calculateProportionScore(4, 1, 6, 1, 1)
        assertNotNull(score)
        assertEquals(0.75, score, 0.0001)
    }

    @Test
    fun testCalculateProportionScore_NoExclusions() {
        // 3/4 = 0.75
        val score = MeasureScoreCalculator.calculateProportionScore(3, 0, 4, 0, 0)
        assertNotNull(score)
        assertEquals(0.75, score, 0.0001)
    }

    @Test
    fun testCalculateProportionScore_ZeroDenominator() {
        // Denominator becomes 0 after exclusions: 5 - 3 - 2 = 0
        val score = MeasureScoreCalculator.calculateProportionScore(3, 0, 5, 3, 2)
        assertNull(score, "Should return null when denominator is 0")
    }

    @Test
    fun testCalculateProportionScore_ZeroNumerator() {
        // 0/4 = 0.0
        val score = MeasureScoreCalculator.calculateProportionScore(0, 0, 4, 0, 0)
        assertNotNull(score)
        assertEquals(0.0, score, 0.0001)
    }

    @Test
    fun testCalculateProportionScore_ZeroNumeratorAfterExclusion() {
        // (2-2) / 4 = 0.0
        val score = MeasureScoreCalculator.calculateProportionScore(2, 2, 4, 0, 0)
        assertNotNull(score)
        assertEquals(0.0, score, 0.0001)
    }

    @Test
    fun testCalculateProportionScore_PerfectScore() {
        // 10/10 = 1.0
        val score = MeasureScoreCalculator.calculateProportionScore(10, 0, 10, 0, 0)
        assertNotNull(score)
        assertEquals(1.0, score, 0.0001)
    }

    @Test
    fun testCalculateProportionScore_AllExcluded() {
        // (10-5) / (10-5) = 1.0
        val score = MeasureScoreCalculator.calculateProportionScore(10, 5, 10, 5, 0)
        assertNotNull(score)
        assertEquals(1.0, score, 0.0001)
    }

    // ========== calculateRatioScore Tests ==========

    @Test
    fun testCalculateRatioScore_ValidInputs() {
        // 100.0 / 50.0 = 2.0
        val score = MeasureScoreCalculator.calculateRatioScore(100.0, 50.0)
        assertNotNull(score)
        assertEquals(2.0, score, 0.0001)
    }

    @Test
    fun testCalculateRatioScore_LessThanOne() {
        // 25.0 / 50.0 = 0.5
        val score = MeasureScoreCalculator.calculateRatioScore(25.0, 50.0)
        assertNotNull(score)
        assertEquals(0.5, score, 0.0001)
    }

    @Test
    fun testCalculateRatioScore_ZeroDenominator() {
        val score = MeasureScoreCalculator.calculateRatioScore(100.0, 0.0)
        assertNull(score, "Should return null when denominator is 0")
    }

    @Test
    fun testCalculateRatioScore_ZeroNumerator() {
        // 0.0 / 50.0 = 0.0 (explicit handling)
        val score = MeasureScoreCalculator.calculateRatioScore(0.0, 50.0)
        assertNotNull(score)
        assertEquals(0.0, score, 0.0001)
    }

    @Test
    fun testCalculateRatioScore_BothZero() {
        // 0.0 / 0.0 = null
        val score = MeasureScoreCalculator.calculateRatioScore(0.0, 0.0)
        assertNull(score, "Should return null when both are zero")
    }

    @Test
    fun testCalculateRatioScore_EqualValues() {
        // 42.5 / 42.5 = 1.0
        val score = MeasureScoreCalculator.calculateRatioScore(42.5, 42.5)
        assertNotNull(score)
        assertEquals(1.0, score, 0.0001)
    }

    @Test
    fun testCalculateRatioScore_DecimalPrecision() {
        // Test with precise decimal values
        val score = MeasureScoreCalculator.calculateRatioScore(1.0 / 3.0, 2.0 / 3.0)
        assertNotNull(score)
        assertEquals(0.5, score, 0.0001)
    }

    @Test
    fun testCalculateRatioScore_NullNumerator() {
        // Test with null numerator - should return null
        assertNull(
            MeasureScoreCalculator.calculateRatioScore(null, 50.0),
            "Should return null when numerator is null",
        )
    }

    @Test
    fun testCalculateRatioScore_NullDenominator() {
        // Test with null denominator - should return null
        assertNull(
            MeasureScoreCalculator.calculateRatioScore(100.0, null),
            "Should return null when denominator is null",
        )
    }

    @Test
    fun testCalculateRatioScore_BothNull() {
        // Test with both null - should return null
        assertNull(
            MeasureScoreCalculator.calculateRatioScore(null, null),
            "Should return null when both parameters are null",
        )
    }

    @Test
    fun testCalculateRatioScore_NullNumeratorWithZeroDenominator() {
        // Test with null numerator and zero denominator - should return null
        val score = MeasureScoreCalculator.calculateRatioScore(null, 0.0)
        assertNull(score, "Should return null when numerator is null even if denominator is zero")
    }

    // ========== aggregateContinuousVariable Tests ==========

    @Test
    fun testAggregateContinuousVariable_Sum() {
        val quantities = listOf(QuantityDef(10.0), QuantityDef(20.0), QuantityDef(30.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(60.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_Avg() {
        val quantities = listOf(QuantityDef(10.0), QuantityDef(20.0), QuantityDef(30.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        assertEquals(20.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_Min() {
        val quantities = listOf(QuantityDef(10.0), QuantityDef(5.0), QuantityDef(30.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.MIN,
            )

        assertNotNull(result)
        assertEquals(5.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_Max() {
        val quantities = listOf(QuantityDef(10.0), QuantityDef(20.0), QuantityDef(5.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.MAX,
            )

        assertNotNull(result)
        assertEquals(20.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_MedianOdd() {
        // Median of odd count: [10, 20, 30] -> 20
        val quantities = listOf(QuantityDef(10.0), QuantityDef(30.0), QuantityDef(20.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        assertEquals(20.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_MedianEven() {
        // Median of even count: [10, 20, 30, 40] -> (20 + 30) / 2 = 25
        val quantities =
            listOf(QuantityDef(10.0), QuantityDef(40.0), QuantityDef(20.0), QuantityDef(30.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        assertEquals(25.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_Count() {
        val quantities = listOf(QuantityDef(10.0), QuantityDef(20.0), QuantityDef(30.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.COUNT,
            )

        assertNotNull(result)
        assertEquals(3.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_EmptyList() {
        val quantities = emptyList<QuantityDef>()

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNull(result, "Should return null for empty list")
    }

    @Test
    fun testAggregateContinuousVariable_NullList() {
        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                null,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNull(result, "Should return null for null list")
    }

    @Test
    fun testAggregateContinuousVariable_NoOpMethod() {
        val quantities = listOf(QuantityDef(10.0))

        val exception =
            assertFailsWith<MeasureValidationException> {
                MeasureScoreCalculator.aggregateContinuousVariable(
                    quantities,
                    ContinuousVariableObservationAggregateMethod.N_A,
                )
            }

        assertTrue("NO-OP" in exception.message!!)
    }

    @Test
    fun testAggregateContinuousVariable_WithNullValues() {
        // Should filter out null values
        val quantities = listOf(QuantityDef(10.0), QuantityDef(null), QuantityDef(20.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(30.0, result.value!!, 0.0001)
    }

    @Test
    fun testAggregateContinuousVariable_SingleValue() {
        val quantities = listOf(QuantityDef(42.0))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        assertEquals(42.0, result.value!!, 0.0001)
    }

    // ========== Edge Cases and Integration Tests ==========

    @Test
    fun testProportionScoreIntegration_RealWorldScenario() {
        // Real-world scenario from measure evaluation
        // Initial Population: 100
        // Denominator: 100
        // Denominator Exclusion: 10
        // Denominator Exception: 5
        // Numerator: 70
        // Numerator Exclusion: 5

        // Score = (70 - 5) / (100 - 10 - 5) = 65 / 85 ≈ 0.7647
        val score = MeasureScoreCalculator.calculateProportionScore(70, 5, 100, 10, 5)

        assertNotNull(score)
        assertEquals(0.7647, score, 0.0001)
    }

    @Test
    fun testRatioScoreIntegration_ContinuousVariable() {
        // Simulate continuous variable ratio scoring
        // Numerator observations: [10, 20, 30] -> SUM = 60
        // Denominator observations: [5, 10, 15] -> SUM = 30
        // Score = 60 / 30 = 2.0

        val numQuant = listOf(QuantityDef(10.0), QuantityDef(20.0), QuantityDef(30.0))
        val denQuant = listOf(QuantityDef(5.0), QuantityDef(10.0), QuantityDef(15.0))

        val numAgg =
            MeasureScoreCalculator.aggregateContinuousVariable(
                numQuant,
                ContinuousVariableObservationAggregateMethod.SUM,
            )
        val denAgg =
            MeasureScoreCalculator.aggregateContinuousVariable(
                denQuant,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        val score = MeasureScoreCalculator.calculateRatioScore(numAgg!!.value, denAgg!!.value)

        assertNotNull(score)
        assertEquals(2.0, score, 0.0001)
    }

    // ========== aggregateContinuousVariableBigDecimal Tests ==========

    @Test
    fun testAggregateContinuousVariableBigDecimal_Sum() {
        val values = listOf(BigDecimal("10.5"), BigDecimal("20.3"), BigDecimal("30.2"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertEquals(BigDecimal("61.0"), result)
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_Avg() {
        val values = listOf(BigDecimal("10.0"), BigDecimal("20.0"), BigDecimal("30.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("20.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_AvgWithPrecision() {
        // Test division precision with 1/3
        val values = listOf(ONE, ONE, ONE)

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        assertEquals(0, ONE.compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_AvgRepeatingDecimal() {
        // Test with repeating decimal: 10/3 = 3.333...
        val values = listOf(BigDecimal("10.0"), BigDecimal("10.0"), BigDecimal("10.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        // Should be 10.0 exactly
        assertEquals(0, BigDecimal("10.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_Min() {
        val values = listOf(BigDecimal("10.5"), BigDecimal("5.2"), BigDecimal("30.8"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MIN,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("5.2").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_Max() {
        val values = listOf(BigDecimal("10.5"), BigDecimal("20.3"), BigDecimal("5.2"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MAX,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("20.3").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_MedianOdd() {
        // Median of odd count: [10, 20, 30] -> 20
        val values = listOf(BigDecimal("10.0"), BigDecimal("30.0"), BigDecimal("20.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("20.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_MedianEven() {
        // Median of even count: [10, 20, 30, 40] -> (20 + 30) / 2 = 25
        val values =
            listOf(BigDecimal("10.0"), BigDecimal("40.0"), BigDecimal("20.0"), BigDecimal("30.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("25.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_MedianEvenWithPrecision() {
        // Median with precision: [1, 2] -> (1 + 2) / 2 = 1.5
        val values = listOf(BigDecimal("1.0"), BigDecimal("2.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("1.5").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_MedianWithRepeatingDecimal() {
        // Median of [1, 2, 3] with odd count
        val values = listOf(BigDecimal("1.0"), BigDecimal("3.0"), BigDecimal("2.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("2.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_Count() {
        val values = listOf(BigDecimal("10.0"), BigDecimal("20.0"), BigDecimal("30.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.COUNT,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("3.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_EmptyList() {
        val values = ArrayList<BigDecimal?>()

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, ZERO.compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_NullList() {
        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                null,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, ZERO.compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_WithNullValues() {
        // Should filter out null values
        val values = ArrayList<BigDecimal?>()
        values.add(BigDecimal("10.0"))
        values.add(null)
        values.add(BigDecimal("20.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("30.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_AllNullValues() {
        // All null values should return ZERO
        val values = ArrayList<BigDecimal?>()
        values.add(null)
        values.add(null)
        values.add(null)

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, ZERO.compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_SingleValue() {
        val values = listOf(BigDecimal("42.5"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("42.5").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_NoOpMethod() {
        val values = listOf(BigDecimal("10.0"))

        val exception =
            assertFailsWith<MeasureValidationException> {
                MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                    values,
                    ContinuousVariableObservationAggregateMethod.N_A,
                )
            }

        assertTrue("NO-OP" in exception.message!!)
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_LargeNumbers() {
        // Test with very large numbers that might lose precision with double
        val values =
            listOf(
                BigDecimal("999999999999999.1"),
                BigDecimal("999999999999999.2"),
                BigDecimal("999999999999999.3"),
            )

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("2999999999999997.6").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_VerySmallNumbers() {
        // Test with very small numbers
        val values =
            listOf(BigDecimal("0.0000001"), BigDecimal("0.0000002"), BigDecimal("0.0000003"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("0.0000006").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_NegativeNumbers() {
        val values = listOf(BigDecimal("-10.0"), BigDecimal("-20.0"), BigDecimal("-5.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MIN,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("-20.0").compareTo(result))
    }

    @Test
    fun testAggregateContinuousVariableBigDecimal_MixedPositiveNegative() {
        val values = listOf(BigDecimal("-10.0"), BigDecimal("20.0"), BigDecimal("-5.0"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, BigDecimal("5.0").compareTo(result))
    }

    // ========== Division Precision Tests ==========

    @Test
    fun testDivisionPrecision_RepeatingDecimal() {
        // Test that repeating decimals are handled correctly: 1/3 = 0.333...
        val values = listOf(ONE)

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values.map { MeasureScoreCalculator.divide(it, BigDecimal(3)) },
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        // Should be approximately 0.3333333333333333
        assertTrue(result.compareTo(BigDecimal("0.33333")) > 0)
        assertTrue(result.compareTo(BigDecimal("0.33334")) < 0)
    }

    @Test
    fun testDivisionPrecision_MedianEvenRounding() {
        // Test that median calculation with even count uses proper precision
        // [1.0, 2.0] median = 1.5, but let's test with values that require rounding
        val values = listOf(BigDecimal("1.0000000000000001"), BigDecimal("1.0000000000000003"))

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.MEDIAN,
            )

        assertNotNull(result)
        // Result should be the average with proper precision
        assertTrue(result.compareTo(ONE) > 0)
    }

    // ========== Integration Tests with val Precision ==========

    @Test
    fun testBigDecimalPrecisionVsDouble_AvgCalculation() {
        // Create scenario where double precision would be problematic
        val quantities =
            listOf(
                QuantityDef(1.0 / 3.0), // 0.333...
                QuantityDef(2.0 / 3.0), // 0.666...
                QuantityDef(1.0),
            )

        val result =
            MeasureScoreCalculator.aggregateContinuousVariable(
                quantities,
                ContinuousVariableObservationAggregateMethod.AVG,
            )

        assertNotNull(result)
        // Average should be approximately 0.666... (2/3)
        assertEquals(0.6666, result.value!!, 0.0001)
    }

    @Test
    fun testBigDecimalPrecisionVsDouble_SumCalculation() {
        // Test with many small values that could accumulate rounding errors
        val values = ArrayList<BigDecimal?>()
        repeat(1000) { values.add(BigDecimal("0.001")) }

        val result =
            MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                values,
                ContinuousVariableObservationAggregateMethod.SUM,
            )

        assertNotNull(result)
        assertEquals(0, ONE.compareTo(result))
    }
}
