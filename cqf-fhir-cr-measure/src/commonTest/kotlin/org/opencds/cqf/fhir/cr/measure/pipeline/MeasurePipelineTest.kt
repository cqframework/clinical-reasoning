package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod.SUM
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.encounter
import org.opencds.cqf.fhir.cr.measure.common.fhir

private val A = encounter("a")
private val B = encounter("b")
private val C = encounter("c")

private fun count(measure: ScoredMeasure, type: MeasurePopulationType): Int =
    measure.groups[0].population(type)!!.count

// What rows members get from their CQL results, seen through the totals of those rows.

class MembershipTest {

    /** CQL evaluates criteria on their own. Which count together is decided here, always. */
    @Test
    fun populationsAreRelatedAsTheScoringRequires() {
        val scored =
            TestMeasure(MeasureScoring.PROPORTION, "Encounter")
                .populations(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCLUSION, NUMERATOR)
                .member("1")
                .returned(INITIALPOPULATION, A, B)
                .returned(DENOMINATOR, A, B, C)
                .returned(DENOMINATOREXCLUSION, B, C)
                .returned(NUMERATOR, A, B, C)
                .score()

        assertEquals(2, count(scored, DENOMINATOR), "C is not in the initial population")
        assertEquals(1, count(scored, DENOMINATOREXCLUSION))
        assertEquals(1, count(scored, NUMERATOR), "B is excluded")
        assertEquals(1.0, scored.groups[0].score)
    }

    /** Comparisons with other systems need what CQL returned, and not what counted. */
    @Test
    fun rawResultsCanBeObservedOnTheirWay() {
        val measure =
            TestMeasure(MeasureScoring.PROPORTION, "Encounter")
                .populations(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCLUSION, NUMERATOR)
        measure
            .member("1")
            .returned(INITIALPOPULATION, A)
            .returned(DENOMINATOR, A, B)
            .returned(DENOMINATOREXCLUSION, A)
            .returned(NUMERATOR, A, C)
        measure.member("2").returned(INITIALPOPULATION).returned(DENOMINATOR, C)

        val raw = LinkedHashMap<String?, Map<String, Int>>()
        val scored =
            measure.all(MeasureEvalType.POPULATION) { member ->
                raw[member.subjectId] =
                    member.measures.single().results!!.let { cql ->
                        listOf(DENOMINATOR, NUMERATOR).associate {
                            it.toCode() to cql[it.toCode()]?.nonNullValues().orEmpty().size
                        }
                    }
            }

        assertEquals(
            mapOf<String?, Map<String, Int>>(
                "Patient/1" to mapOf("denominator" to 2, "numerator" to 2),
                "Patient/2" to mapOf("denominator" to 1, "numerator" to 0),
            ),
            raw,
        )
        assertEquals(1, count(scored.single(), DENOMINATOR))
        assertEquals(0, count(scored.single(), NUMERATOR))
    }

    @Test
    fun membersCountOnceForABooleanBasisAndItemsOtherwise() {
        val perMember = TestMeasure(MeasureScoring.COHORT, "boolean").populations(INITIALPOPULATION)
        perMember.member("1").isIn(INITIALPOPULATION)
        perMember.member("2").isIn(INITIALPOPULATION)
        perMember.member("3").isIn()
        assertEquals(2, count(perMember.score(), INITIALPOPULATION))

        val perItem = TestMeasure(MeasureScoring.COHORT, "Encounter").populations(INITIALPOPULATION)
        // The same encounter for several members counts for each
        perItem.member("1").returned(INITIALPOPULATION, A, B)
        perItem.member("2").returned(INITIALPOPULATION, A)
        assertEquals(3, count(perItem.score(), INITIALPOPULATION))
    }

    @Test
    fun onlySubjectListsNameTheMembers() {
        val measure = TestMeasure(MeasureScoring.COHORT, "Encounter").populations(INITIALPOPULATION)
        measure.member("1").returned(INITIALPOPULATION, A)
        measure.member("2").returned(INITIALPOPULATION)

        val listed =
            measure.score(MeasureEvalType.SUBJECTLIST).groups[0].population(INITIALPOPULATION)!!
        assertEquals(setOf("Patient/1"), listed.subjects)
        assertEquals(listOf("Encounter/a"), listed.resources)
        val summary = measure.score().groups[0].population(INITIALPOPULATION)!!
        assertEquals(emptySet(), summary.subjects)
        assertEquals(emptyList(), summary.resources)
    }

    @Test
    fun aFailureOnlyConcernsItsMember() {
        val measure = TestMeasure(MeasureScoring.COHORT, "boolean").populations(INITIALPOPULATION)
        measure.member("1").returned(INITIALPOPULATION, A)
        measure.member("2").isIn(INITIALPOPULATION)

        val scored = measure.score()
        assertEquals(1, count(scored, INITIALPOPULATION))
        val error = scored.errors.single().text()
        assertTrue(error.startsWith("Exception for subjectId: Patient/1, Message: "), error)
    }

    /**
     * A resource is not a stratum, and an identifier without a value cannot be told from others.
     */
    @Test
    fun whatFailsForOneMemberConcernsNothingElse() {
        val measure =
            TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .stratifier("Id")
                .sde("Data")
                .sde("Other data")
        measure
            .member("1")
            .isIn(INITIALPOPULATION)
            .returned("Id", encounter("1"))
            .returned("Data", fhir("Identifier"))
            .returned("Other data", "a")
            .and("2")
            .isIn(INITIALPOPULATION)
            .returned("Id", "x")
            .returned("Data", fhir("Identifier", "value" to "x"))
            .returned("Other data", "a")

        val scored = measure.score()
        assertEquals(listOf<String?>("Patient/1", "Patient/1"), scored.errors.map { it.subjectId })
        assertEquals(
            listOf(Stage.STRATIFICATION, Stage.SUPPLEMENTAL_DATA),
            scored.errors.map { it.stage },
        )
        assertEquals("found a null key for a value of type: Identifier", scored.errors[1].message)
        val group = scored.groups[0]
        assertEquals(2, group.populations[0].count)
        assertEquals(1, group.stratifiers[0].strata.size)
        assertEquals(1, scored.sdes[0].values[0].count)
        assertEquals(2, scored.sdes[1].values[0].count)

        val individuals = measure.all(MeasureEvalType.SUBJECT)
        assertEquals(2, individuals[0].errors.size)
        assertEquals(emptyList(), individuals[1].errors)
    }
}

class ObservationsTest {

    private fun total(
        population: List<Any>,
        exclusion: List<Any>,
        vararg observed: Pair<Any, Double>,
    ): Double? =
        TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "Encounter")
            .populations(INITIALPOPULATION, MEASUREPOPULATION, MEASUREPOPULATIONEXCLUSION)
            .observation(MEASUREPOPULATION, SUM)
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .returned(MEASUREPOPULATION, *population.toTypedArray())
            .returned(MEASUREPOPULATIONEXCLUSION, *exclusion.toTypedArray())
            .observed(MEASUREPOPULATION, *observed)
            .score()
            .groups[0]
            .score

    @Test
    fun excludedItemsAreNotObserved() {
        // Separate instances, as a repository can return them
        val observed = arrayOf<Pair<Any, Double>>(encounter("a") to 10.0, encounter("b") to 5.0)
        assertEquals(15.0, total(listOf(A, B), listOf(), *observed))
        assertEquals(10.0, total(listOf(A, B), listOf(B), *observed))
        assertNull(total(listOf(A, B), listOf(A, B), *observed))
    }

    /** Membership comes first, so nothing is worked out for items that do not count. */
    @Test
    fun functionsAreOnlyCalledForItemsThatCount() {
        val measure =
            TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "Encounter")
                .populations(INITIALPOPULATION, MEASUREPOPULATION, MEASUREPOPULATIONEXCLUSION)
                .observation(MEASUREPOPULATION, SUM)
                .stratifier("Status")
        val scored =
            measure
                .member("1")
                .returned(INITIALPOPULATION, A, B)
                .returned(MEASUREPOPULATION, A, B)
                .returned(MEASUREPOPULATIONEXCLUSION, B, C)
                .function("Status", A to "open", B to "closed")
                .observed(MEASUREPOPULATION, A to 10.0)
                .score()

        assertEquals(emptyList(), scored.errors)
        assertEquals(
            listOf(
                "observe-measure-population Encounter/a",
                "Status Encounter/a",
                "Status Encounter/b",
            ),
            measure.called,
        )
    }

    /** Counting the member without its observation would give a wrong score and look right. */
    @Test
    fun aFailedFunctionLeavesTheMemberOutOfTheMeasure() {
        val measure =
            TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "Encounter")
                .populations(INITIALPOPULATION, MEASUREPOPULATION)
                .observation(MEASUREPOPULATION, SUM)
        measure
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .returned(MEASUREPOPULATION, A, B)
            .observed(MEASUREPOPULATION, A to 10.0)
        measure
            .member("2")
            .returned(INITIALPOPULATION, C)
            .returned(MEASUREPOPULATION, C)
            .observed(MEASUREPOPULATION, C to 5.0)

        val scored = measure.score()
        assertEquals(1, count(scored, INITIALPOPULATION))
        assertEquals(5.0, scored.groups[0].score)
        assertEquals(
            listOf(
                "Exception for subjectId: Patient/1, Message: observe-measure-population failed for Encounter/b"
            ),
            scored.errors.map { it.text() },
        )
    }

    @Test
    fun aMemberWithAnItemOutsideThePopulationIsNotObserved() {
        assertNull(total(listOf(A, C), listOf(), A to 10.0, C to 5.0))
    }

    /**
     * In a ratio both sides are about the member, so an exclusion takes all of its observations.
     */
    @Test
    fun anExclusionDropsAllObservationsOfARatio() {
        val group =
            TestMeasure(MeasureScoring.RATIO, "Encounter")
                .populations(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCLUSION, NUMERATOR)
                .observation(DENOMINATOR, SUM)
                .observation(NUMERATOR, SUM)
                .member("1")
                .returned(INITIALPOPULATION, A, B)
                .returned(DENOMINATOR, A, B)
                .returned(DENOMINATOREXCLUSION, B)
                .returned(NUMERATOR, A)
                .observed(DENOMINATOR, A to 10.0, B to 5.0)
                .observed(NUMERATOR, A to 2.0)
                .score()
                .groups[0]
        assertNull(group.population("observe-denominator")!!.observationTotal)
        assertEquals(2.0, group.population("observe-numerator")!!.observationTotal)
    }

    @Test
    fun ratiosNeedAnObservationForEachSide() {
        val scored =
            TestMeasure(MeasureScoring.RATIO, "boolean")
                .populations(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .observation(NUMERATOR, SUM)
                .member("1")
                .isIn(INITIALPOPULATION)
                .score()
        val error = scored.errors[0].text()
        assertTrue("requires 2 Measure Observations defined, you have: 1" in error, error)
    }
}

class StratifiersTest {

    private val measure =
        TestMeasure(MeasureScoring.COHORT, "Encounter").populations(INITIALPOPULATION)

    /**
     * The count in the initial population for each stratum, whose values are in component order.
     */
    private fun strata(of: TestMeasure): Map<List<String>, Int> {
        val scored = of.score()
        assertEquals(emptyList(), scored.errors)
        return scored.groups[0].stratifiers[0].strata.associate { stratum ->
            stratum.values.sortedBy { it.component }.map { it.display!! } to
                stratum.populations[0].count
        }
    }

    @Test
    fun aMemberIsInOneStratumForABooleanBasis() {
        val perMember =
            TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .stratifier("Gender", "Age")
        perMember.member("1").isIn(INITIALPOPULATION).returned("Gender", "F").returned("Age", 35)
        perMember.member("2").isIn(INITIALPOPULATION).returned("Gender", "F").returned("Age", 35)
        perMember.member("3").isIn(INITIALPOPULATION).returned("Gender", "M").returned("Age", 35)
        assertEquals(mapOf(listOf("F", "35") to 2, listOf("M", "35") to 1), strata(perMember))
    }

    @Test
    fun componentsWithTheSameValueAreAllShown() {
        val perMember =
            TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .stratifier("One", "Two", "Three")
        perMember
            .member("1")
            .isIn(INITIALPOPULATION)
            .returned("One", "x")
            .returned("Two", "x")
            .returned("Three", "y")
        assertEquals(mapOf(listOf("x", "x", "y") to 1), strata(perMember))
    }

    @Test
    fun aFunctionDividesTheItems() {
        measure
            .stratifier("Status")
            .member("1")
            .returned(INITIALPOPULATION, A, B, C)
            .function("Status", A to "open", B to "open", C to "closed")
        assertEquals(mapOf(listOf("open") to 2, listOf("closed") to 1), strata(measure))
    }

    @Test
    fun itemsOutsideThePopulationDoNotCount() {
        measure
            .stratifier("Status")
            .member("1")
            .returned(INITIALPOPULATION, A)
            .function("Status", A to "open", B to "open")
        assertEquals(mapOf(listOf("open") to 1), strata(measure))
    }

    @Test
    fun anItemIsInAStratumForEachOfItsValues() {
        measure
            .stratifier("Line")
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .function("Line", A to listOf("MEP", "MMO"), B to listOf("MMO"))
        assertEquals(mapOf(listOf("MEP") to 1, listOf("MMO") to 2), strata(measure))
    }

    @Test
    fun aSingleValueHoldsForEveryItem() {
        measure
            .stratifier("Gender")
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .returned("Gender", "F")
        measure.member("2").returned(INITIALPOPULATION, C).returned("Gender", "M")
        assertEquals(mapOf(listOf("F") to 2, listOf("M") to 1), strata(measure))
    }

    @Test
    fun aSingleValueIsCombinedWithTheValuesOfEachItem() {
        measure
            .stratifier("Status", "Gender", "Line")
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .function("Status", A to "open", B to "closed")
            .returned("Gender", "F")
            .function("Line", A to listOf("MEP", "MMO"), B to "MCD")
        assertEquals(
            mapOf(
                listOf("open", "F", "MEP") to 1,
                listOf("open", "F", "MMO") to 1,
                listOf("closed", "F", "MCD") to 1,
            ),
            strata(measure),
        )
    }

    /** Reports show strata in this order. */
    @Test
    fun strataAreInTheOrderOfTheFirstComponent() {
        fun strataOf(vararg components: String): List<List<String>> {
            val measure =
                TestMeasure(MeasureScoring.COHORT, "Encounter")
                    .populations(INITIALPOPULATION)
                    .stratifier(*components)
            measure
                .member("1")
                .returned(INITIALPOPULATION, A, B)
                .function("Status", A to "open", B to "closed")
                .returned("Gender", "F")
                .function("Line", A to listOf("MEP", "MMO"), B to "MCD")
            return strata(measure).keys.toList()
        }
        assertEquals(
            listOf(
                listOf("open", "F", "MEP"),
                listOf("open", "F", "MMO"),
                listOf("closed", "F", "MCD"),
            ),
            strataOf("Status", "Gender", "Line"),
        )
        // If the first has one value for the subject, items that another divides come last
        assertEquals(
            listOf(
                listOf("F", "closed", "MCD"),
                listOf("F", "open", "MEP"),
                listOf("F", "open", "MMO"),
            ),
            strataOf("Gender", "Status", "Line"),
        )
    }

    @Test
    fun eachValueOfAListHoldsForEveryItem() {
        measure
            .stratifier("Ages")
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .returned("Ages", listOf("young", null))
        assertEquals(mapOf(listOf("young") to 2, listOf("null") to 2), strata(measure))
    }

    @Test
    fun aListOfItemsIsNotAValue() {
        measure
            .stratifier("Some")
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .returned("Some", listOf(A, C))
        val error = measure.score().errors[0].text()
        assertTrue("Expected a scalar or scalar-returning function" in error, error)
    }

    @Test
    fun itemsWithoutAValueAreInAStratumForThat() {
        measure.stratifier("Nothing").member("1").returned(INITIALPOPULATION, A)
        assertEquals(mapOf(listOf("null") to 1), strata(measure))
    }

    @Test
    fun criteriaSelectItems() {
        measure
            .criteriaStratifier("Some")
            .member("1")
            .returned(INITIALPOPULATION, A, B)
            .returned("Some", listOf(encounter("a"), C))
        // The same item is in the stratum through two members, and there it counts once
        measure.member("2").returned(INITIALPOPULATION, A).returned("Some", listOf(A))
        assertEquals(mapOf(emptyList<String>() to 1), strata(measure))
    }

    @Test
    fun criteriaCanSelectNothing() {
        measure
            .criteriaStratifier("Some")
            .member("1")
            .returned(INITIALPOPULATION, A)
            .returned("Some", null)
        assertEquals(mapOf(emptyList<String>() to 0), strata(measure))
    }
}

class SupplementalDataTest {

    private val measure =
        TestMeasure(MeasureScoring.COHORT, "boolean").populations(INITIALPOPULATION).sde("Data")

    private fun values(): Map<String?, Long> =
        measure.score().sdes[0].values.associate { it.display to it.count }

    @Test
    fun equalValuesAreCountedTogether() {
        measure.member("1").isIn().returned("Data", "F")
        measure.member("2").isIn().returned("Data", "F")
        measure.member("3").isIn().returned("Data", listOf("M", null))
        measure.member("4").isIn().returned("Data", null)
        assertEquals(mapOf<String?, Long>("F" to 2, "M" to 1), values())
    }

    @Test
    fun aResourceIsTheSameHoweverOftenItWasRead() {
        measure.member("1").isIn().returned("Data", listOf(encounter("a"), encounter("a")))
        measure.member("2").isIn().returned("Data", listOf(encounter("a"), encounter("b")))
        assertEquals(mapOf<String?, Long>("Encounter/a" to 3, "Encounter/b" to 1), values())
        val resource = measure.score().sdes[0].values[0].resource!!
        assertNotNull(resource.json, "no criteria used it, so the report has to contain it")
    }
}
