package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;

class MeasureScorerTest {

    private static TestMeasure proportion() {
        return new TestMeasure(MeasureScoring.PROPORTION, "boolean")
                .populations(
                        INITIALPOPULATION,
                        DENOMINATOR,
                        DENOMINATOREXCLUSION,
                        DENOMINATOREXCEPTION,
                        NUMERATOR,
                        NUMERATOREXCLUSION);
    }

    /** Four members: one in the numerator, one only in the denominator, one excluded and one excepted. */
    private static ScoredMeasure.Group score(TestMeasure measure) {
        return measure.member("1")
                .in(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .and("2")
                .in(INITIALPOPULATION, DENOMINATOR)
                .and("3")
                .in(INITIALPOPULATION, DENOMINATOR, NUMERATOR, DENOMINATOREXCLUSION)
                .and("4")
                .in(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCEPTION)
                .score()
                .groups()
                .get(0);
    }

    @Test
    void proportionLeavesOutExclusionsAndExceptions() {
        var group = score(proportion());

        assertEquals(4, group.population(DENOMINATOR).count());
        assertEquals(1, group.population(DENOMINATOREXCLUSION).count());
        assertEquals(1, group.population(DENOMINATOREXCEPTION).count());
        assertEquals(1, group.population(NUMERATOR).count());
        assertEquals(0.5, group.score());
    }

    @Test
    void proportionLeavesOutTheNumeratorExclusion() {
        var group = proportion()
                .member("1")
                .in(INITIALPOPULATION, DENOMINATOR, NUMERATOR, NUMERATOREXCLUSION)
                .and("2")
                .in(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .score()
                .groups()
                .get(0);
        assertEquals(0.5, group.score());
    }

    @Test
    void decreaseNotationTurnsTheScoreAround() {
        var measure = proportion().improvesWhen("decrease");
        var group = measure.member("1")
                .in(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .and("2")
                .in(INITIALPOPULATION, DENOMINATOR)
                .and("3")
                .in(INITIALPOPULATION, DENOMINATOR)
                .and("4")
                .in(INITIALPOPULATION, DENOMINATOR)
                .score()
                .groups()
                .get(0);
        assertEquals(0.75, group.score());
    }

    @Test
    void thereIsNoScoreWithoutADenominator() {
        assertNull(proportion()
                .member("1")
                .in(INITIALPOPULATION)
                .score()
                .groups()
                .get(0)
                .score());
    }

    /** A cohort's score comes from its counts. The members' own scores are 1, 0, none and none. */
    @Test
    void individualsAreScoredByTheirOwnMembership() {
        var measure = proportion();
        score(measure);
        var scores = measure.all(MeasureEvalType.SUBJECT).stream()
                .map(scored -> String.valueOf(scored.groups().get(0).score()))
                .toList();
        assertEquals(java.util.List.of("1.0", "0.0", "null", "null"), scores);
    }

    @Test
    void cohortHasNoScore() {
        var group = new TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .member("1")
                .in(INITIALPOPULATION)
                .score()
                .groups()
                .get(0);
        assertEquals(1, group.population(INITIALPOPULATION).count());
        assertNull(group.score());
    }

    @Test
    void scoringIsRequired() {
        var measure = new TestMeasure(null, "boolean").populations(INITIALPOPULATION);
        var error = assertThrows(InvalidRequestException.class, () -> measure.score(MeasureEvalType.POPULATION));
        assertTrue(error.getMessage().contains("does not have a scoring methodology"));
    }

    @ParameterizedTest
    @CsvSource({"SUM,60", "AVG,20", "MIN,10", "MAX,35", "MEDIAN,15", "COUNT,3"})
    void continuousVariableIsTheAggregateOfTheObservations(
            ContinuousVariableObservationAggregateMethod method, double expected) {
        var measure = new TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "boolean")
                .populations(INITIALPOPULATION, MEASUREPOPULATION)
                .observation(MEASUREPOPULATION, method);
        observe(measure, "1", 10);
        observe(measure, "2", 15);
        observe(measure, "3", 35);

        var group = measure.score(MeasureEvalType.POPULATION).groups().get(0);
        assertEquals(expected, group.score());
        var observation = group.population("observe-measure-population");
        assertEquals(expected, observation.observationTotal());
        assertEquals(3, observation.observationCount());
    }

    private static TestMeasure.Member observe(TestMeasure measure, String id, double value) {
        var member = measure.member(id).in(INITIALPOPULATION, MEASUREPOPULATION);
        return member.observed(MEASUREPOPULATION, Map.of(TestMeasure.WHOLE_MEMBER, value));
    }

    private static TestMeasure observedRatio(ContinuousVariableObservationAggregateMethod method) {
        return new TestMeasure(MeasureScoring.RATIO, "boolean")
                .populations(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                .observation(DENOMINATOR, method)
                .observation(NUMERATOR, method);
    }

    @Test
    void observedRatioDividesTheAggregates() {
        var measure = observedRatio(ContinuousVariableObservationAggregateMethod.AVG);
        for (var id : new String[] {"1", "2"}) {
            var member = measure.member(id).in(INITIALPOPULATION, DENOMINATOR, NUMERATOR);
            member.observed(NUMERATOR, Map.of(TestMeasure.WHOLE_MEMBER, id.equals("1") ? 10.0 : 20.0))
                    .observed(DENOMINATOR, Map.of(TestMeasure.WHOLE_MEMBER, 30.0));
        }
        var group = measure.score(MeasureEvalType.POPULATION).groups().get(0);
        assertEquals(15.0, group.population("observe-numerator").observationTotal());
        assertEquals(30.0, group.population("observe-denominator").observationTotal());
        assertEquals(0.5, group.score());
    }

    /** Reports of parts can be combined later, for which one side's aggregate is still needed. */
    @Test
    void observedRatioKeepsOneSideWithoutTheOther() {
        var measure = observedRatio(ContinuousVariableObservationAggregateMethod.SUM);
        var member = measure.member("1").in(INITIALPOPULATION, DENOMINATOR);
        member.observed(DENOMINATOR, Map.of(TestMeasure.WHOLE_MEMBER, 30.0));

        var group = measure.score(MeasureEvalType.POPULATION).groups().get(0);
        assertNull(group.score());
        assertNull(group.population("observe-numerator").observationTotal());
        assertEquals(30.0, group.population("observe-denominator").observationTotal());
    }

    @Test
    void strataHaveTheirOwnScores() {
        var measure = proportion().stratifier("Gender");
        measure.member("1").in(INITIALPOPULATION, DENOMINATOR, NUMERATOR).returned("Gender", "female");
        measure.member("2").in(INITIALPOPULATION, DENOMINATOR).returned("Gender", "female");
        measure.member("3").in(INITIALPOPULATION, DENOMINATOR, NUMERATOR).returned("Gender", "male");

        assertEquals(Map.of("female", 0.5, "male", 1.0), stratumScores(measure));
    }

    @Test
    void strataOfContinuousVariablesAggregateTheirOwnObservations() {
        var measure = new TestMeasure(MeasureScoring.CONTINUOUSVARIABLE, "boolean")
                .populations(INITIALPOPULATION, MEASUREPOPULATION)
                .observation(MEASUREPOPULATION, ContinuousVariableObservationAggregateMethod.SUM)
                .stratifier("Gender");
        observe(measure, "1", 10).returned("Gender", "female");
        observe(measure, "2", 15).returned("Gender", "female");
        observe(measure, "3", 35).returned("Gender", "male");

        assertEquals(Map.of("female", 25.0, "male", 35.0), stratumScores(measure));
    }

    private static Map<String, Double> stratumScores(TestMeasure measure) {
        return measure.score(MeasureEvalType.POPULATION).groups().get(0).stratifiers().get(0).strata().stream()
                .collect(Collectors.toMap(
                        stratum -> stratum.values().iterator().next().display(), ScoredMeasure.Stratum::score));
    }
}
