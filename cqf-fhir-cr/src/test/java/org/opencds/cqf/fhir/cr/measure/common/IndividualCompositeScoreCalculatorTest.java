package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.IndividualCompositeScoreCalculator.ComponentMembership;

class IndividualCompositeScoreCalculatorTest {

    private static void assertScore(String expected, BigDecimal actual) {
        assertEquals(
                0, actual.compareTo(new BigDecimal(expected)), "expected %s but was %s".formatted(expected, actual));
    }

    /**
     * Membership designed so all three methods differ:
     * <pre>
     *   C1: denominator {s1,s2,s3}, numerator {s1}
     *   C2: denominator {s1,s2},    numerator {s1,s2}
     *   s1: applicable 2, met 2    s2: applicable 2, met 1    s3: applicable 1, met 0
     * </pre>
     */
    private static List<ComponentMembership> divergingMembership() {
        return List.of(
                ComponentMembership.of(Set.of("s1", "s2", "s3"), Set.of("s1")),
                ComponentMembership.of(Set.of("s1", "s2"), Set.of("s1", "s2")));
    }

    @Test
    void allOrNothingCountsSubjectsMeetingEveryApplicableComponent() {
        // Only s1 meets every applicable component -> 1/3.
        var result = IndividualCompositeScoreCalculator.allOrNothing(divergingMembership());
        assertScore("0.3333333333333333", result.score());
        assertEquals(3, result.denominator());
        assertEquals(0, result.denominatorExclusion());
        assertEquals(0, result.denominatorException());
        assertEquals(1, result.numerator());
    }

    @Test
    void opportunityAggregatesAcrossComponentMemberships() {
        // sum(met) / sum(applicable) = (2+1+0) / (2+2+1) = 3/5 = 0.6
        var result = IndividualCompositeScoreCalculator.opportunity(divergingMembership());
        assertScore("0.6", result.score());
        assertEquals(5, result.denominator());
        assertEquals(3, result.numerator());
    }

    @Test
    void linearAveragesPerSubjectFraction() {
        // (2/2 + 1/2 + 0/1) / 3 = 1.5/3 = 0.5
        var result = IndividualCompositeScoreCalculator.linear(divergingMembership());
        assertScore("0.5", result.score());
        assertEquals(3, result.measurePopulation());
        assertEquals(0, result.measurePopulationExclusion());
        assertEquals(3, result.measureObservation());
    }

    @Test
    void matchesSyntheticFixtureWhereAllSubjectsShareBothDenominators() {
        // Mirrors CompositeComponentA/B over the 4-patient group: both denominators are all 4 subjects.
        var components = List.of(
                ComponentMembership.of(Set.of("p1", "p2", "p3", "p4"), Set.of("p1", "p2")),
                ComponentMembership.of(Set.of("p1", "p2", "p3", "p4"), Set.of("p1", "p2", "p3")));
        assertScore(
                "0.5",
                IndividualCompositeScoreCalculator.allOrNothing(components).score());
        assertScore(
                "0.625",
                IndividualCompositeScoreCalculator.opportunity(components).score());
        assertScore(
                "0.625", IndividualCompositeScoreCalculator.linear(components).score());
    }

    /**
     * A denominator exclusion in one component. s3 is in C1's denominator but is excluded there, and
     * appears in no other denominator, so s3 is excluded from the composite entirely.
     * <pre>
     *   C1: denominator {s1,s2,s3}, denominatorExclusion {s3}, numerator {s1}
     *   C2: denominator {s1,s2},                              numerator {s1,s2}
     * </pre>
     */
    private static List<ComponentMembership> membershipWithExclusion() {
        return List.of(
                new ComponentMembership(Set.of("s1", "s2", "s3"), Set.of("s3"), Set.of(), Set.of("s1"), Set.of()),
                ComponentMembership.of(Set.of("s1", "s2"), Set.of("s1", "s2")));
    }

    @Test
    void allOrNothingSubtractsDenominatorExclusion() {
        // denominator 3, exclusion 1 (s3), numerator 1 (s1) -> 1 / (3 - 1) = 0.5
        var result = IndividualCompositeScoreCalculator.allOrNothing(membershipWithExclusion());
        assertEquals(3, result.denominator());
        assertEquals(1, result.denominatorExclusion());
        assertEquals(0, result.denominatorException());
        assertEquals(1, result.numerator());
        assertScore("0.5", result.score());
    }

    @Test
    void opportunitySubtractsExcludedOpportunities() {
        // denominator opportunities 5, exclusion 1 (s3 in C1), numerator 3 -> 3 / (5 - 1) = 0.75
        var result = IndividualCompositeScoreCalculator.opportunity(membershipWithExclusion());
        assertEquals(5, result.denominator());
        assertEquals(1, result.denominatorExclusion());
        assertEquals(3, result.numerator());
        assertScore("0.75", result.score());
    }

    @Test
    void linearDropsSubjectsExcludedFromEveryComponent() {
        // s3 excluded everywhere -> dropped; observations [s1=2/2, s2=1/2] -> avg 0.75
        var result = IndividualCompositeScoreCalculator.linear(membershipWithExclusion());
        assertEquals(3, result.measurePopulation());
        assertEquals(1, result.measurePopulationExclusion());
        assertEquals(2, result.measureObservation());
        assertScore("0.75", result.score());
    }

    @Test
    void subjectExcludedInOnlyOneOfTwoDenominatorsIsNotExcludedFromComposite() {
        // s1 is excluded in C1 but is a full member of C2, so it is NOT a composite exclusion. It meets
        // C2's numerator, and C1 no longer counts against it (not a denominator member there), so s1 is
        // in the all-or-nothing numerator. denominator 1, exclusion 0 -> 1 / 1 = 1.
        var components = List.of(
                new ComponentMembership(Set.of("s1"), Set.of("s1"), Set.of(), Set.of(), Set.of()),
                ComponentMembership.of(Set.of("s1"), Set.of("s1")));
        var result = IndividualCompositeScoreCalculator.allOrNothing(components);
        assertEquals(1, result.denominator());
        assertEquals(0, result.denominatorExclusion());
        assertEquals(1, result.numerator());
        assertScore("1", result.score());
    }

    @Test
    void rejectsEmptyDenominator() {
        var empty = List.of(ComponentMembership.of(Set.of(), Set.of()));
        assertThrows(IllegalArgumentException.class, () -> IndividualCompositeScoreCalculator.allOrNothing(empty));
        assertThrows(IllegalArgumentException.class, () -> IndividualCompositeScoreCalculator.opportunity(empty));
        assertThrows(IllegalArgumentException.class, () -> IndividualCompositeScoreCalculator.linear(empty));
    }
}
