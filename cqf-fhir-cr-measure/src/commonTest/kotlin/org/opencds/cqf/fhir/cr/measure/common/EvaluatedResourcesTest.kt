package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Value

class EvaluatedResourcesTest {

    @Test
    fun resourcesOfAllCallsAreKeptOnceInTheOrderTheyWereRead() {
        val first = encounter("1")
        val second = encounter("2")
        val evaluated = EvaluatedResources()
        evaluated += linkedSetOf<Value?>(second, first)
        evaluated += linkedSetOf<Value?>(first, null, encounter("3"))
        evaluated += linkedSetOf<Value?>(null, second)
        assertEquals(
            listOf("Encounter/2", "Encounter/1", null, "Encounter/3"),
            evaluated.distinct.map { (it as? ClassInstance)?.reference },
        )
    }

    /** Without a cache for retrieves, each call reads its own copy. */
    @Test
    fun anotherInstanceOfAResourceIsTheSameResource() {
        val first = encounter("1")
        val evaluated = EvaluatedResources()
        evaluated += setOf<Value?>(first)
        evaluated += setOf<Value?>(encounter("1"))
        assertSame(first, evaluated.distinct.single())
    }
}
