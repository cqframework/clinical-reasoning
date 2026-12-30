package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.cql

/** Which items the results of criteria stand for. */
class SubjectMembershipTest {

    private val results = ArrayList<CqlExpressionValue>()

    private fun items(returned: Any?): List<Any?> =
        SubjectMembership.criteriaItems(
                "Encounter",
                CqlExpressionValue.ofRaw("Criteria", cql(returned), null),
                CqlEvaluationResult(results),
            )
            .toList()

    @Test
    fun trueStandsForTheSubjectOfAnyType() {
        results += CqlExpressionValue.ofRaw("Patient", "the patient", null)
        results += CqlExpressionValue.ofRaw("Encounter", "the encounter", null)
        assertEquals(listOf<Any?>("the encounter"), items(true))
    }

    @Test
    fun falseAndNullStandForNothing() {
        assertEquals(emptyList(), items(false))
        assertEquals(emptyList(), items(null))
    }

    @Test
    fun otherValuesStandForThemselves() {
        assertEquals(listOf(cql("one")), items("one"))
        assertEquals(listOf(cql("one"), cql("one"), cql("two")), items(listOf("one", "one", "two")))
    }

    @Test
    fun trueNeedsTheSubjectsResource() {
        val error = assertFailsWith<IllegalStateException> { items(true) }
        assertEquals("No result for the subject context: Encounter", error.message)
    }
}
