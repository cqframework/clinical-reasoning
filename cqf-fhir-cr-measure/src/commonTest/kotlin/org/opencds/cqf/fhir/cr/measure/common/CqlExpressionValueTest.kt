package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.opencds.cqf.cql.engine.execution.EvaluationExpressionRef
import org.opencds.cqf.cql.engine.execution.EvaluationResult
import org.opencds.cqf.cql.engine.execution.ExpressionResult
import org.opencds.cqf.cql.engine.runtime.Value

class CqlExpressionValueTest {

    private fun wrap(value: Any?) = CqlExpressionValue.ofRaw(null, value, null)

    @Test
    fun noResultIsEmpty() {
        val value = CqlExpressionValue.of(null, null)
        assertSame(CqlExpressionValue.empty(), value)
        assertTrue(value.isNull)
        assertTrue(value.isEmpty)
        assertEquals(emptySet(), value.evaluatedResources)
    }

    @Test
    fun aResultHasItsValueAndResources() {
        val patient = fhir("Patient", "id" to "p1")
        val resources = mutableSetOf<Value?>(patient)
        for (value in
            listOf(
                CqlExpressionValue.of("name", ExpressionResult(patient, resources)),
                CqlExpressionValue.ofRaw("name", ExpressionResult(patient, resources), null),
                CqlExpressionValue.ofRaw("name", patient, resources),
            )) {
            assertEquals("name", value.expressionName)
            assertSame(patient, value.raw)
            assertSame(resources, value.evaluatedResources)
        }
        assertEquals(emptySet(), wrap(ExpressionResult(patient, null)).evaluatedResources)
        assertEquals(emptySet(), wrap(patient).evaluatedResources)
    }

    @Test
    fun onlyBooleansCanBeTrue() {
        assertTrue(wrap(cql(true)).isBoolean)
        assertTrue(wrap(cql(true)).isTrue)
        assertTrue(wrap(cql(false)).isBoolean)
        assertFalse(wrap(cql(false)).isTrue)
        assertFalse(wrap(cql("true")).isBoolean)
        assertFalse(wrap(null).isTrue)
    }

    @Test
    fun emptyIsNullOrAnEmptyList() {
        assertTrue(wrap(null).isEmpty)
        assertTrue(wrap(cql(emptyList<Any>())).isEmpty)
        assertFalse(wrap(cql(listOf(1))).isEmpty)
        assertFalse(wrap(cql(listOf(null))).isEmpty)
        assertFalse(wrap(cql(false)).isEmpty)
    }

    @Test
    fun everythingCanBeIterated() {
        val encounters = cql(listOf(encounter("1"), null))
        assertTrue(wrap(encounters).isIterable)
        assertSame(encounters, wrap(encounters).asIterable())
        assertEquals(listOf<Any>(encounter("1")), wrap(encounters).nonNullValues())
        assertFalse(wrap(cql(42)).isIterable)
        assertEquals(listOf(cql(42)), wrap(cql(42)).asIterable().toList())
        assertEquals(emptyList(), wrap(null).asIterable().toList())
        assertEquals(emptyList(), wrap(null).nonNullValues())
    }

    @Test
    fun asASetItKnowsWhichResourcesAreTheSame() {
        val set = wrap(cql(listOf(encounter("1"), encounter("1"), encounter("2")))).valueAsSet()
        assertEquals(2, set.size)
        assertTrue(encounter("2") in set)
        assertEquals(1, wrap(encounter("1")).valueAsSet().size)
        assertTrue(wrap(null).valueAsSet().isEmpty())
    }

    @Test
    fun trueIsTheSubject() {
        val patient = fhir("Patient", "id" to "p1")
        val results = EvaluationResult()
        results[EvaluationExpressionRef("Patient")] = ExpressionResult(patient, null)

        fun items(value: Any?) = wrap(cql(value)).resolveForPopulation("Patient", results).toList()

        assertEquals(listOf<Any?>(patient), items(true))
        assertEquals(emptyList(), items(false))
        assertEquals(emptyList(), items(null))
        assertEquals(listOf<Any?>(encounter("1")), items(encounter("1")))
        assertEquals(listOf<Any?>(encounter("1")), items(listOf(encounter("1"))))
        val error =
            assertFailsWith<CqlExpressionValueException> {
                wrap(cql(true)).resolveForPopulation("Practitioner", results)
            }
        assertTrue("Practitioner" in error.message!!)
    }

    /** They hold lists, but are not lists of results themselves. */
    @Test
    fun functionResultsAreNotTakenApart() {
        val observations = ObservationAccumulator(listOf(ObservationEntry("k", QuantityDef(1.0))))
        assertSame(observations, wrap(observations).asObservationAccumulator())
        assertNull(wrap(observations).asFunctionResultAccumulator())
        assertFalse(wrap(observations).isIterable)

        val values = FunctionResultAccumulator(listOf(FunctionResultEntry("k", cql("stratum"))))
        assertSame(values, wrap(values).asFunctionResultAccumulator())
        assertNull(wrap(values).asObservationAccumulator())
        assertFalse(wrap(values).isIterable)

        assertNull(wrap(null).asObservationAccumulator())
        assertNull(wrap(cql(listOf(1))).asFunctionResultAccumulator())
    }
}
