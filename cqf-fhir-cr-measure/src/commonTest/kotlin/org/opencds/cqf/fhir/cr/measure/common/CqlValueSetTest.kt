package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Date
import org.opencds.cqf.cql.engine.runtime.Precision
import org.opencds.cqf.cql.engine.util.localDateOf

class CqlValueSetTest {

    private fun date(year: Int, precision: Precision = Precision.DAY) =
        Date(localDateOf(year, 1, 1), precision)

    private fun <T> setOfValues(vararg values: T): CqlValueSet<T> = CqlValueSet(values.asList())

    /**
     * The set holds elements under a single identity, so nothing it accepted can be absent from it.
     * These are the value shapes the measure pipeline puts in these sets.
     */
    @Test
    fun addAndContainsAgreeForEveryKindOfValue() {
        for (value in listOf(encounter("1"), date(2024), decimal("1.0"), cql("text"), "plain")) {
            val set = CqlValueSet<Any?>()
            assertTrue(set.add(value), "$value")
            assertTrue(value in set, "$value")
            assertFalse(set.add(value), "$value")
            assertEquals(1, set.size)
        }
    }

    /**
     * The same resource retrieved twice is one element even when the two copies differ in content.
     * Structural comparison calls those two resources distinct, and CQL `=` calls the comparison
     * uncertain.
     */
    @Test
    fun resourcesAreIdentifiedByTypeAndId() {
        val set = setOfValues(encounter("1"))
        assertFalse(set.add(fhir("Encounter", "id" to "1", "language" to "en")))
        assertTrue(set.add(encounter("2")))
        assertTrue(set.add(fhir("Patient", "id" to "1")))
        assertEquals(3, set.size)
    }

    /** Elements with an id, such as those of a contact, are not resources. */
    @Test
    fun onlyResourcesAreIdentifiedByTheirId() {
        val home = fhir("ContactPoint", "id" to "1", "value" to "home")
        val work = fhir("ContactPoint", "id" to "1", "value" to "work")
        assertEquals(2, setOfValues(home, work).size)
    }

    /** CQL says 1.0 = 1.00, while `equals` of the values depends on the scale. */
    @Test
    fun otherValuesAreComparedAsInCql() {
        val set = setOfValues(decimal("1.0"))
        assertTrue(decimal("1.00") in set)
        assertFalse(set.add(decimal("1.00")))
        assertTrue(set.add(decimal("1.01")))
    }

    /** A comparison that is uncertain doesn't make values equal. */
    @Test
    fun datesOfDifferentPrecisionAreNotEqual() {
        val set = setOfValues(date(2024), date(2025))
        set.retainAll(listOf(date(2024, Precision.MONTH), date(2025)))
        assertEquals(listOf(date(2025)), set.toList())
        assertFalse(set.remove(date(2025, Precision.YEAR)))
    }

    /** A plain list compares by `equals`, so the comparison has to be the set's. */
    @Test
    fun otherCollectionsAreComparedAsTheSetDoes() {
        val set = setOfValues(encounter("1"), encounter("2"), encounter("3"))
        assertTrue(set.removeAll(listOf(encounter("2"), encounter("4"))))
        assertEquals(listOf("Encounter/1", "Encounter/3"), set.map { it.reference })
        assertTrue(set.retainAll(listOf(encounter("3"))))
        assertEquals(listOf("Encounter/3"), set.map { it.reference })
        assertFalse(set.retainAll(listOf(encounter("3"))))
    }

    @Test
    fun theFirstOfEqualElementsIsKeptInOrder() {
        val first = encounter("1")
        val set = CqlValueSet<ClassInstance>()
        set += listOf(encounter("2"), first, encounter("1"))
        assertEquals(listOf("Encounter/2", "Encounter/1"), set.map { it.reference })
        assertTrue(set.last() === first)
    }

    @Test
    fun nullIsAnElementLikeOthers() {
        assertFalse(null in CqlValueSet<Any?>())
        assertTrue(null in setOfValues<Any?>(null, null))
    }

    @Test
    fun wrappersAreComparedByWhatTheyWrap() {
        fun wrap(value: Any?) = CqlExpressionValue.ofRaw("Encounters", value, null)

        val set = CqlExpressionValueSet()
        assertTrue(set.add(wrap(encounter("1"))))
        assertFalse(set.add(wrap(encounter("1"))))
        assertTrue(set.add(wrap("text")))
        assertTrue(wrap("text") in set)
        assertTrue(set.containsValue(encounter("1")))
        assertTrue(set.containsValue("text"))
        assertFalse(set.containsValue(encounter("2")))
        assertTrue(set.remove(wrap(encounter("1"))))
        assertFalse(set.containsValue(encounter("1")))
        assertTrue(set.retainAll(CqlExpressionValueSet()))
        assertTrue(set.isEmpty())
    }
}
