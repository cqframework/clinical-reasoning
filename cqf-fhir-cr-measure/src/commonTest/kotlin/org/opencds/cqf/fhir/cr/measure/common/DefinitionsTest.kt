package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefinitionsTest {

    /** Two observations of the same value are still two. */
    @Test
    fun quantitiesAreOnlyEqualToThemselves() {
        val quantity = QuantityDef(42.5)
        val other = QuantityDef(42.5)
        assertEquals(quantity, quantity)
        assertNotEquals(quantity, other)
        assertEquals(2, setOf(quantity, other).size)
        assertTrue("42.5" in quantity.toString())
        assertNull(QuantityDef(null).value)
    }

    @Test
    fun aggregateMethodsAreFoundByText() {
        val expected =
            mapOf(
                "average" to ContinuousVariableObservationAggregateMethod.AVG,
                "count" to ContinuousVariableObservationAggregateMethod.COUNT,
                "maximum" to ContinuousVariableObservationAggregateMethod.MAX,
                "median" to ContinuousVariableObservationAggregateMethod.MEDIAN,
                "minimum" to ContinuousVariableObservationAggregateMethod.MIN,
                "sum" to ContinuousVariableObservationAggregateMethod.SUM,
                null to ContinuousVariableObservationAggregateMethod.N_A,
                "unknown" to null,
            )
        for ((text, method) in expected) {
            assertEquals(method, ContinuousVariableObservationAggregateMethod.fromString(text))
        }
    }

    @Test
    fun measuresAreIdentifiedByIdUrlAndVersion() {
        fun measure(id: String, version: String?) =
            MeasureDef(id, "http://example.com", version, emptyList(), emptyList())

        assertEquals(measure("Measure/1", "1"), measure("Measure/1", "1"))
        assertNotEquals(measure("Measure/1", "1"), measure("Measure/2", "1"))
        assertNotEquals(measure("Measure/1", "1"), measure("Measure/1", null))
        assertEquals("1", measure("Measure/1", null).id)
        assertEquals("Measure/1", measure("Measure/1", null).idWithFhirResourceQualifier)
    }

    @Test
    fun supportingEvidenceNeedsAnExpressionAndName() {
        val missing =
            assertFailsWith<MeasureValidationException> {
                SupportingEvidenceDef(null, "http://example.com", null, "name", null, null)
            }
        assertEquals("expression must not be null", missing.message)
        val blank =
            assertFailsWith<MeasureValidationException> {
                SupportingEvidenceDef("Expression", "http://example.com", null, " ", null, null)
            }
        assertEquals("name must not be blank", blank.message)
    }
}
