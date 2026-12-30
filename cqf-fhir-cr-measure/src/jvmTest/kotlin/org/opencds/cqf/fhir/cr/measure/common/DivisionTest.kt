package org.opencds.cqf.fhir.cr.measure.common

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class DivisionTest {

    /** There is no MathContext in common code. */
    @Test
    fun quotientsAreRoundedAsWithAMathContext() {
        val context = MathContext(17, RoundingMode.HALF_UP)
        val random = Random(1)
        fun number(): BigDecimal =
            BigDecimal(random.nextLong(-1_000_000_000_000, 1_000_000_000_000))
                .divideToIntegralValue(BigDecimal.TEN.pow(random.nextInt(12)))
                .scaleByPowerOfTen(random.nextInt(-20, 20))

        repeat(20_000) {
            val dividend = number()
            val divisor = number()
            if (divisor.signum() != 0) {
                assertEquals(
                    0,
                    dividend
                        .divide(divisor, context)
                        .compareTo(MeasureScoreCalculator.divide(dividend, divisor)),
                    "$dividend / $divisor",
                )
            }
        }
    }
}
