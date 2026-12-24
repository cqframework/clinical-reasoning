package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals
import org.opencds.cqf.cql.engine.runtime.Date
import org.opencds.cqf.cql.engine.runtime.Long as CqlLong
import org.opencds.cqf.cql.engine.runtime.Precision
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.localDateOf

class EvaluationResultFormatterTest {

    private fun format(value: Any?) = EvaluationResultFormatter.formatExpressionValue(cql(value))

    @Test
    fun scalarsAreShownWithoutCqlFormatting() {
        assertEquals("null", format(null))
        assertEquals("true", format(true))
        assertEquals("42", format(42))
        assertEquals("1234567890", format(CqlLong(1234567890L)))
        assertEquals("3.14159", format(decimal("3.14159")))
        assertEquals("test-string", format("test-string"))
        assertEquals("2024-03-15:00:00:00", format(Date(localDateOf(2024, 3, 15), Precision.DAY)))
    }

    @Test
    fun resourcesAreShownAsReferences() {
        assertEquals("Encounter/1", format(encounter("1")))
        assertEquals("Encounter/1", EvaluationResultFormatter.printValue(encounter("1")))
    }

    @Test
    fun listsHaveAllTheirElements() {
        assertEquals("[]", format(emptyList<Any>()))
        assertEquals("[1, 2, 3, 4, 5, 6]", format(listOf(1, 2, 3, 4, 5, 6)))
        assertEquals(
            "[Encounter/1, text, 42, null]",
            format(listOf(encounter("1"), "text", 42, null)),
        )
        assertEquals("{empty}", EvaluationResultFormatter.printValues(emptyList()))
        assertEquals(
            "Encounter/1, Encounter/2",
            EvaluationResultFormatter.printValues(listOf(encounter("1"), encounter("2"))),
        )
    }

    @Test
    fun resultsAreIndented() {
        assertEquals("null", EvaluationResultFormatter.format(null, 0))
        val nothing = CqlEvaluationResult(emptyList())
        assertEquals("(no expression results)", EvaluationResultFormatter.format(nothing, 0))

        val open = CqlExpressionValue.ofRaw("Open", cql(true), setOf<Value?>(encounter("1")))
        val results = CqlEvaluationResult(listOf(open))
        assertEquals(
            """
            |  Expression: "Open"
            |    Evaluated Resources:
            |      Encounter/1
            |    Value: true
            |"""
                .trimMargin(),
            EvaluationResultFormatter.format(results, 1),
        )
    }
}
