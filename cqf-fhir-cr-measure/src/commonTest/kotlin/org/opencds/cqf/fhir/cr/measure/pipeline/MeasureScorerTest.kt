package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring

class MeasureScorerTest {

    private fun proportion() =
        TestMeasure(MeasureScoring.PROPORTION, "boolean")
            .populations(
                INITIALPOPULATION,
                DENOMINATOR,
                DENOMINATOREXCLUSION,
                DENOMINATOREXCEPTION,
                NUMERATOR,
                NUMERATOREXCLUSION,
            )

    /**
     * Four members: one in the numerator, one only in the denominator, one excluded and one
     * excepted.
     */
    private fun score(measure: TestMeasure): ScoredMeasure.Group =
        measure
            .member("1")
            .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
            .and("2")
            .isIn(INITIALPOPULATION, DENOMINATOR)
            .and("3")
            .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR, DENOMINATOREXCLUSION)
            .and("4")
            .isIn(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCEPTION)
            .score()
            .groups[0]

    @Test
    fun proportionLeavesOutExclusionsAndExceptions() {
        val group = score(proportion())

        assertEquals(4, group.population(DENOMINATOR)!!.count)
        assertEquals(1, group.population(DENOMINATOREXCLUSION)!!.count)
        assertEquals(1, group.population(DENOMINATOREXCEPTION)!!.count)
        assertEquals(1, group.population(NUMERATOR)!!.count)
        assertEquals(0.5, group.score)
    }

    @Test
    fun proportionLeavesOutTheNumeratorExclusion() {
        val group =
            proportion()
                .member("1")
                .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR, NUMERATOREXCLUSION)
                .and("2")
                .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .score()
                .groups[0]
        assertEquals(0.5, group.score)
    }

    @Test
    fun decreaseNotationTurnsTheScoreAround() {
        val group =
            proportion()
                .improvesWhen("decrease")
                .member("1")
                .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .and("2")
                .isIn(INITIALPOPULATION, DENOMINATOR)
                .and("3")
                .isIn(INITIALPOPULATION, DENOMINATOR)
                .and("4")
                .isIn(INITIALPOPULATION, DENOMINATOR)
                .score()
                .groups[0]
        assertEquals(0.75, group.score)
    }

    /** Unlike their group's score, which leaves out exclusions and follows the notation. */
    @Test
    fun strataAreScoredByNumeratorAndDenominatorOnly() {
        for ((notation, expected) in mapOf("increase" to 2 / 3.0, "decrease" to 1 - 2 / 3.0)) {
            val measure = proportion().improvesWhen(notation).stratifier("Gender")
            for (id in listOf("1", "2")) {
                measure
                    .member(id)
                    .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                    .returned("Gender", "F")
            }
            measure.member("3").isIn(INITIALPOPULATION, DENOMINATOR).returned("Gender", "F")
            measure
                .member("4")
                .isIn(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCLUSION)
                .returned("Gender", "F")
            measure
                .member("5")
                .isIn(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCEPTION)
                .returned("Gender", "F")

            val group = measure.score().groups[0]
            assertEquals(expected, group.score!!, 1e-9, notation)
            assertEquals(2 / 5.0, group.stratifiers[0].strata.single().score, notation)
        }
    }

    @Test
    fun aRatioOfCountsDoesNotFollowTheNotation() {
        val group =
            TestMeasure(MeasureScoring.RATIO, "boolean")
                .populations(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .improvesWhen("decrease")
                .member("1")
                .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .and("2")
                .isIn(INITIALPOPULATION, DENOMINATOR)
                .and("3")
                .isIn(INITIALPOPULATION, DENOMINATOR)
                .and("4")
                .isIn(INITIALPOPULATION, DENOMINATOR)
                .score()
                .groups[0]
        assertEquals(0.25, group.score)
    }

    @Test
    fun thereIsNoScoreWithoutADenominator() {
        assertNull(proportion().member("1").isIn(INITIALPOPULATION).score().groups[0].score)
    }

    /** A cohort's score comes from its counts. The members' own scores are 1, 0, none and none. */
    @Test
    fun individualsAreScoredByTheirOwnMembership() {
        val measure = proportion()
        score(measure)
        val scores = measure.all(MeasureEvalType.SUBJECT).map { it.groups[0].score }
        assertEquals(listOf(1.0, 0.0, null, null), scores)
    }

    @Test
    fun cohortHasNoScore() {
        val group =
            TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .member("1")
                .isIn(INITIALPOPULATION)
                .score()
                .groups[0]
        assertEquals(1, group.population(INITIALPOPULATION)!!.count)
        assertNull(group.score)
    }

    /** Otherwise it would only fail once everybody has been evaluated, with all other measures. */
    @Test
    fun observationsNeedAnAggregateMethodBeforeAnyoneIsEvaluated() {
        for (scoring in listOf(MeasureScoring.CONTINUOUSVARIABLE, MeasureScoring.RATIO)) {
            val sides =
                if (scoring == MeasureScoring.RATIO) listOf(DENOMINATOR, NUMERATOR)
                else listOf(MEASUREPOPULATION)
            val measure =
                TestMeasure(scoring, "boolean")
                    .populations(INITIALPOPULATION, *sides.toTypedArray())
            sides.forEach {
                measure.observation(it, ContinuousVariableObservationAggregateMethod.N_A)
            }
            val member = measure.member("1").isIn(INITIALPOPULATION, *sides.toTypedArray())
            sides.forEach { member.observed(it, null to 10.0) }

            val scored = measure.score()
            val error = scored.errors.single()
            assertEquals(EvaluationError.Stage.BIND, error.stage)
            assertTrue("has no aggregate method" in error.message, error.message)
            assertEquals(0, scored.groups[0].population(INITIALPOPULATION)!!.count)
            assertEquals(emptyList(), measure.called)
        }
    }

    @Test
    fun continuousVariableIsTheAggregateOfTheObservations() {
        val expected =
            mapOf(
                ContinuousVariableObservationAggregateMethod.SUM to 60.0,
                ContinuousVariableObservationAggregateMethod.AVG to 20.0,
                ContinuousVariableObservationAggregateMethod.MIN to 10.0,
                ContinuousVariableObservationAggregateMethod.MAX to 35.0,
                ContinuousVariableObservationAggregateMethod.MEDIAN to 15.0,
                ContinuousVariableObservationAggregateMethod.COUNT to 3.0,
            )
        for ((method, total) in expected) {
            val measure =
                TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "boolean")
                    .populations(INITIALPOPULATION, MEASUREPOPULATION)
                    .observation(MEASUREPOPULATION, method)
            observe(measure, "1", 10.0)
            observe(measure, "2", 15.0)
            observe(measure, "3", 35.0)

            val group = measure.score().groups[0]
            assertEquals(total, group.score, "$method")
            val observation = group.population("observe-measure-population")!!
            assertEquals(total, observation.observationTotal, "$method")
            assertEquals(3, observation.observationCount)
        }
    }

    private fun observe(measure: TestMeasure, id: String, value: Double): TestMeasure.Member {
        val member = measure.member(id).isIn(INITIALPOPULATION, MEASUREPOPULATION)
        return member.observed(MEASUREPOPULATION, null to value)
    }

    private fun observedRatio(method: ContinuousVariableObservationAggregateMethod) =
        TestMeasure(MeasureScoring.RATIO, "boolean")
            .populations(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
            .observation(DENOMINATOR, method)
            .observation(NUMERATOR, method)

    @Test
    fun observedRatioDividesTheAggregates() {
        val measure = observedRatio(ContinuousVariableObservationAggregateMethod.AVG)
        for ((id, value) in mapOf("1" to 10.0, "2" to 20.0)) {
            val member = measure.member(id).isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
            member.observed(NUMERATOR, null to value).observed(DENOMINATOR, null to 30.0)
        }
        val group = measure.score().groups[0]
        assertEquals(15.0, group.population("observe-numerator")!!.observationTotal)
        assertEquals(30.0, group.population("observe-denominator")!!.observationTotal)
        assertEquals(0.5, group.score)
    }

    /** Reports of parts can be combined later, for which one side's aggregate is still needed. */
    @Test
    fun observedRatioKeepsOneSideWithoutTheOther() {
        val measure = observedRatio(ContinuousVariableObservationAggregateMethod.SUM)
        val member = measure.member("1").isIn(INITIALPOPULATION, DENOMINATOR)
        member.observed(DENOMINATOR, null to 30.0)

        val group = measure.score().groups[0]
        assertNull(group.score)
        assertNull(group.population("observe-numerator")!!.observationTotal)
        assertEquals(30.0, group.population("observe-denominator")!!.observationTotal)
    }

    @Test
    fun strataHaveTheirOwnScores() {
        val measure = proportion().stratifier("Gender")
        measure
            .member("1")
            .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
            .returned("Gender", "female")
        measure.member("2").isIn(INITIALPOPULATION, DENOMINATOR).returned("Gender", "female")
        measure
            .member("3")
            .isIn(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
            .returned("Gender", "male")

        assertEquals(mapOf<String?, Double?>("female" to 0.5, "male" to 1.0), scores(measure))
    }

    @Test
    fun strataOfContinuousVariablesAggregateTheirOwnObservations() {
        val measure =
            TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "boolean")
                .populations(INITIALPOPULATION, MEASUREPOPULATION)
                .observation(MEASUREPOPULATION, ContinuousVariableObservationAggregateMethod.SUM)
                .stratifier("Gender")
        observe(measure, "1", 10.0).returned("Gender", "female")
        observe(measure, "2", 15.0).returned("Gender", "female")
        observe(measure, "3", 35.0).returned("Gender", "male")

        assertEquals(mapOf<String?, Double?>("female" to 25.0, "male" to 35.0), scores(measure))
    }

    private fun scores(measure: TestMeasure): Map<String?, Double?> =
        measure.score().groups[0].stratifiers[0].strata.associate {
            it.values.single().display to it.score
        }
}
