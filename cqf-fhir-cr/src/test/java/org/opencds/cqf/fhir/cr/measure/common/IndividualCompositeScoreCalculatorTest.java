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
                new ComponentMembership(Set.of("s1", "s2", "s3"), Set.of("s1")),
                new ComponentMembership(Set.of("s1", "s2"), Set.of("s1", "s2")));
    }

    @Test
    void allOrNothingCountsSubjectsMeetingEveryApplicableComponent() {
        // Only s1 meets every applicable component -> 1/3.
        assertScore("0.3333333333333333", IndividualCompositeScoreCalculator.allOrNothing(divergingMembership()));
    }

    @Test
    void opportunityAggregatesAcrossComponentMemberships() {
        // sum(met) / sum(applicable) = (2+1+0) / (2+2+1) = 3/5 = 0.6
        assertScore("0.6", IndividualCompositeScoreCalculator.opportunity(divergingMembership()));
    }

    @Test
    void linearAveragesPerSubjectFraction() {
        // (2/2 + 1/2 + 0/1) / 3 = 1.5/3 = 0.5
        assertScore("0.5", IndividualCompositeScoreCalculator.linear(divergingMembership()));
    }

    @Test
    void matchesSyntheticFixtureWhereAllSubjectsShareBothDenominators() {
        // Mirrors CompositeComponentA/B over the 4-patient group: both denominators are all 4 subjects.
        var components = List.of(
                new ComponentMembership(Set.of("p1", "p2", "p3", "p4"), Set.of("p1", "p2")),
                new ComponentMembership(Set.of("p1", "p2", "p3", "p4"), Set.of("p1", "p2", "p3")));
        assertScore("0.5", IndividualCompositeScoreCalculator.allOrNothing(components));
        assertScore("0.625", IndividualCompositeScoreCalculator.opportunity(components));
        assertScore("0.625", IndividualCompositeScoreCalculator.linear(components));
    }

    @Test
    void rejectsEmptyDenominator() {
        var empty = List.of(new ComponentMembership(Set.of(), Set.of()));
        assertThrows(IllegalArgumentException.class, () -> IndividualCompositeScoreCalculator.allOrNothing(empty));
        assertThrows(IllegalArgumentException.class, () -> IndividualCompositeScoreCalculator.opportunity(empty));
        assertThrows(IllegalArgumentException.class, () -> IndividualCompositeScoreCalculator.linear(empty));
    }
}
