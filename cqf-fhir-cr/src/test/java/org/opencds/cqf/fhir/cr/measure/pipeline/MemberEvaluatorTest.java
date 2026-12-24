package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.pipeline.TestMeasure.encounter;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Identifier;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;

/** What rows members get from their CQL results, seen through the totals of those rows. */
class MemberEvaluatorTest {

    private static final Encounter A = encounter("a");
    private static final Encounter B = encounter("b");
    private static final Encounter C = encounter("c");

    private static int count(ScoredMeasure measure, MeasurePopulationType type) {
        return measure.groups().get(0).population(type).count();
    }

    @Nested
    class Membership {

        /** CQL evaluates criteria on their own. Which count together is decided here, always. */
        @Test
        void populationsAreRelatedAsTheScoringRequires() {
            var scored = new TestMeasure(MeasureScoring.PROPORTION, "Encounter")
                    .populations(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCLUSION, NUMERATOR)
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned(DENOMINATOR, List.of(A, B, C))
                    .returned(DENOMINATOREXCLUSION, List.of(B, C))
                    .returned(NUMERATOR, List.of(A, B, C))
                    .score();

            assertEquals(2, count(scored, DENOMINATOR), "C is not in the initial population");
            assertEquals(1, count(scored, DENOMINATOREXCLUSION));
            assertEquals(1, count(scored, NUMERATOR), "B is excluded");
            assertEquals(1.0, scored.groups().get(0).score());
        }

        @Test
        void membersCountOnceForABooleanBasisAndItemsOtherwise() {
            var perMember = new TestMeasure(MeasureScoring.COHORT, "boolean").populations(INITIALPOPULATION);
            perMember.member("1").in(INITIALPOPULATION);
            perMember.member("2").in(INITIALPOPULATION);
            perMember.member("3").in();
            assertEquals(2, count(perMember.score(MeasureEvalType.POPULATION), INITIALPOPULATION));

            var perItem = new TestMeasure(MeasureScoring.COHORT, "Encounter").populations(INITIALPOPULATION);
            // The same encounter for several members counts for each
            perItem.member("1").returned(INITIALPOPULATION, List.of(A, B));
            perItem.member("2").returned(INITIALPOPULATION, List.of(A));
            assertEquals(3, count(perItem.score(MeasureEvalType.POPULATION), INITIALPOPULATION));
        }

        @Test
        void onlySubjectListsNameTheMembers() {
            var measure = new TestMeasure(MeasureScoring.COHORT, "Encounter").populations(INITIALPOPULATION);
            measure.member("1").returned(INITIALPOPULATION, List.of(A));
            measure.member("2").returned(INITIALPOPULATION, List.of());

            var listed =
                    measure.score(MeasureEvalType.SUBJECTLIST).groups().get(0).population(INITIALPOPULATION);
            assertEquals(Set.of("Patient/1"), listed.subjects());
            assertEquals(List.of("Encounter/a"), listed.resources());
            var summary =
                    measure.score(MeasureEvalType.POPULATION).groups().get(0).population(INITIALPOPULATION);
            assertEquals(Set.of(), summary.subjects());
            assertEquals(List.of(), summary.resources());
        }

        @Test
        void aFailureOnlyConcernsItsMember() {
            var measure = new TestMeasure(MeasureScoring.COHORT, "boolean").populations(INITIALPOPULATION);
            measure.member("1").returned(INITIALPOPULATION, List.of(A));
            measure.member("2").in(INITIALPOPULATION);

            var scored = measure.score(MeasureEvalType.POPULATION);
            assertEquals(1, count(scored, INITIALPOPULATION));
            assertEquals(1, scored.errors().size());
            assertTrue(scored.errors().get(0).text().startsWith("Exception for subjectId: Patient/1, Message: "));
        }
    }

    @Nested
    class Observations {

        private static final MeasureScoring CV = MeasureScoring.CONTINUOUSVARIABLE;

        private Double total(List<Encounter> population, List<Encounter> exclusion, Map<?, Double> observed) {
            return new TestMeasure(CV, "Encounter")
                    .populations(INITIALPOPULATION, MEASUREPOPULATION, MEASUREPOPULATIONEXCLUSION)
                    .observation(MEASUREPOPULATION, ContinuousVariableObservationAggregateMethod.SUM)
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned(MEASUREPOPULATION, population)
                    .returned(MEASUREPOPULATIONEXCLUSION, exclusion)
                    .observed(MEASUREPOPULATION, observed)
                    .score()
                    .groups()
                    .get(0)
                    .score();
        }

        @Test
        void excludedItemsAreNotObserved() {
            // Separate instances, as a repository can return them
            var observed = Map.of(encounter("a"), 10.0, encounter("b"), 5.0);
            assertEquals(15.0, total(List.of(A, B), List.of(), observed));
            assertEquals(10.0, total(List.of(A, B), List.of(B), observed));
            assertNull(total(List.of(A, B), List.of(A, B), observed));
        }

        /** Membership comes first, so nothing is worked out for items that do not count. */
        @Test
        void functionsAreOnlyCalledForItemsThatCount() {
            var measure = new TestMeasure(CV, "Encounter")
                    .populations(INITIALPOPULATION, MEASUREPOPULATION, MEASUREPOPULATIONEXCLUSION)
                    .observation(MEASUREPOPULATION, ContinuousVariableObservationAggregateMethod.SUM)
                    .stratifier("Status");
            var scored = measure.member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned(MEASUREPOPULATION, List.of(A, B))
                    .returned(MEASUREPOPULATIONEXCLUSION, List.of(B, C))
                    .function("Status", A, "open", B, "closed")
                    .observed(MEASUREPOPULATION, Map.of(A, 10.0))
                    .score();

            assertEquals(List.of(), scored.errors());
            assertEquals(List.of("observe-measure-population a", "Status a", "Status b"), measure.called);
        }

        /** Counting the member without its observation would give a wrong score and look right. */
        @Test
        void aFailedFunctionLeavesTheMemberOutOfTheMeasure() {
            var measure = new TestMeasure(CV, "Encounter")
                    .populations(INITIALPOPULATION, MEASUREPOPULATION)
                    .observation(MEASUREPOPULATION, ContinuousVariableObservationAggregateMethod.SUM);
            measure.member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned(MEASUREPOPULATION, List.of(A, B))
                    .observed(MEASUREPOPULATION, Map.of(A, 10.0));
            measure.member("2")
                    .returned(INITIALPOPULATION, List.of(C))
                    .returned(MEASUREPOPULATION, List.of(C))
                    .observed(MEASUREPOPULATION, Map.of(C, 5.0));

            var scored = measure.score(MeasureEvalType.POPULATION);
            assertEquals(1, count(scored, INITIALPOPULATION));
            assertEquals(5.0, scored.groups().get(0).score());
            assertEquals(
                    List.of("Exception for subjectId: Patient/1, Message: observe-measure-population failed for b"),
                    scored.errors().stream().map(EvaluationError::text).toList());
        }

        @Test
        void aMemberWithAnItemOutsideThePopulationIsNotObserved() {
            assertNull(total(List.of(A, C), List.of(), Map.of(A, 10.0, C, 5.0)));
        }

        /** In a ratio both sides are about the member, so an exclusion takes all of its observations. */
        @Test
        void anExclusionDropsAllObservationsOfARatio() {
            var group = new TestMeasure(MeasureScoring.RATIO, "Encounter")
                    .populations(INITIALPOPULATION, DENOMINATOR, DENOMINATOREXCLUSION, NUMERATOR)
                    .observation(DENOMINATOR, ContinuousVariableObservationAggregateMethod.SUM)
                    .observation(NUMERATOR, ContinuousVariableObservationAggregateMethod.SUM)
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned(DENOMINATOR, List.of(A, B))
                    .returned(DENOMINATOREXCLUSION, List.of(B))
                    .returned(NUMERATOR, List.of(A))
                    .observed(DENOMINATOR, Map.of(A, 10.0, B, 5.0))
                    .observed(NUMERATOR, Map.of(A, 2.0))
                    .score()
                    .groups()
                    .get(0);
            assertNull(group.population("observe-denominator").observationTotal());
            assertEquals(2.0, group.population("observe-numerator").observationTotal());
        }

        @Test
        void ratiosNeedAnObservationForEachSide() {
            var scored = new TestMeasure(MeasureScoring.RATIO, "boolean")
                    .populations(INITIALPOPULATION, DENOMINATOR, NUMERATOR)
                    .observation(NUMERATOR, ContinuousVariableObservationAggregateMethod.SUM)
                    .member("1")
                    .in(INITIALPOPULATION)
                    .score();
            assertTrue(scored.errors().get(0).text().contains("requires 2 Measure Observations defined, you have: 1"));
        }
    }

    @Nested
    class Stratifiers {

        private final TestMeasure measure =
                new TestMeasure(MeasureScoring.COHORT, "Encounter").populations(INITIALPOPULATION);

        /** The count in the initial population for each stratum, whose values are in component order. */
        private Map<List<String>, Integer> strata(TestMeasure of) {
            var counts = new LinkedHashMap<List<String>, Integer>();
            var scored = of.score(MeasureEvalType.POPULATION);
            assertEquals(List.of(), scored.errors());
            for (var stratum : scored.groups().get(0).stratifiers().get(0).strata()) {
                var values = new TreeMap<Integer, String>();
                stratum.values().forEach(value -> values.put(value.component(), value.display()));
                counts.put(
                        List.copyOf(values.values()),
                        stratum.populations().get(0).count());
            }
            return counts;
        }

        @Test
        void aMemberIsInOneStratumForABooleanBasis() {
            var perMember = new TestMeasure(MeasureScoring.COHORT, "boolean")
                    .populations(INITIALPOPULATION)
                    .stratifier("Gender", "Age");
            perMember.member("1").in(INITIALPOPULATION).returned("Gender", "F").returned("Age", 35);
            perMember.member("2").in(INITIALPOPULATION).returned("Gender", "F").returned("Age", 35);
            perMember.member("3").in(INITIALPOPULATION).returned("Gender", "M").returned("Age", 35);
            assertEquals(Map.of(List.of("F", "35"), 2, List.of("M", "35"), 1), strata(perMember));
        }

        @Test
        void componentsWithTheSameValueAreAllShown() {
            var perMember = new TestMeasure(MeasureScoring.COHORT, "boolean")
                    .populations(INITIALPOPULATION)
                    .stratifier("One", "Two", "Three");
            perMember
                    .member("1")
                    .in(INITIALPOPULATION)
                    .returned("One", "x")
                    .returned("Two", "x")
                    .returned("Three", "y");
            assertEquals(Map.of(List.of("x", "x", "y"), 1), strata(perMember));
        }

        @Test
        void aFunctionDividesTheItems() {
            measure.stratifier("Status")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B, C))
                    .function("Status", A, "open", B, "open", C, "closed");
            assertEquals(Map.of(List.of("open"), 2, List.of("closed"), 1), strata(measure));
        }

        @Test
        void itemsOutsideThePopulationDoNotCount() {
            measure.stratifier("Status")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A))
                    .function("Status", A, "open", B, "open");
            assertEquals(Map.of(List.of("open"), 1), strata(measure));
        }

        @Test
        void anItemIsInAStratumForEachOfItsValues() {
            measure.stratifier("Line")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .function("Line", A, List.of("MEP", "MMO"), B, List.of("MMO"));
            assertEquals(Map.of(List.of("MEP"), 1, List.of("MMO"), 2), strata(measure));
        }

        @Test
        void aSingleValueHoldsForEveryItem() {
            measure.stratifier("Gender")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned("Gender", "F");
            measure.member("2").returned(INITIALPOPULATION, List.of(C)).returned("Gender", "M");
            assertEquals(Map.of(List.of("F"), 2, List.of("M"), 1), strata(measure));
        }

        @Test
        void aSingleValueIsCombinedWithTheValuesOfEachItem() {
            measure.stratifier("Status", "Gender", "Line")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .function("Status", A, "open", B, "closed")
                    .returned("Gender", "F")
                    .function("Line", A, List.of("MEP", "MMO"), B, "MCD");
            assertEquals(
                    Map.of(
                            List.of("open", "F", "MEP"), 1,
                            List.of("open", "F", "MMO"), 1,
                            List.of("closed", "F", "MCD"), 1),
                    strata(measure));
        }

        @Test
        void eachValueOfAListHoldsForEveryItem() {
            measure.stratifier("Ages")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned("Ages", Arrays.asList("young", null));
            assertEquals(Map.of(List.of("young"), 2, List.of("null"), 2), strata(measure));
        }

        @Test
        void aListOfItemsIsNotAValue() {
            measure.stratifier("Some")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned("Some", List.of(A, C));
            var errors = measure.score(MeasureEvalType.POPULATION).errors();
            assertTrue(
                    errors.get(0).text().contains("Expected a scalar or scalar-returning function"), errors.toString());
        }

        @Test
        void itemsWithoutAValueAreInAStratumForThat() {
            measure.stratifier("Nothing").member("1").returned(INITIALPOPULATION, List.of(A));
            assertEquals(Map.of(List.of("null"), 1), strata(measure));
        }

        @Test
        void criteriaSelectItems() {
            measure.criteriaStratifier("Some")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A, B))
                    .returned("Some", List.of(encounter("a"), C));
            // The same item is in the stratum through two members, and there it counts once
            measure.member("2").returned(INITIALPOPULATION, List.of(A)).returned("Some", List.of(A));
            assertEquals(Map.of(List.of(), 1), strata(measure));
        }

        @Test
        void criteriaCanSelectNothing() {
            measure.criteriaStratifier("Some")
                    .member("1")
                    .returned(INITIALPOPULATION, List.of(A))
                    .returned("Some", null);
            assertEquals(Map.of(List.of(), 0), strata(measure));
        }
    }

    @Nested
    class SupplementalData {

        private final TestMeasure measure = new TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .sde("Data");

        private Map<String, Long> values() {
            var counts = new TreeMap<String, Long>();
            measure.score(MeasureEvalType.POPULATION)
                    .sdes()
                    .get(0)
                    .values()
                    .forEach(value -> counts.put(value.display(), value.count()));
            return counts;
        }

        @Test
        void equalValuesAreCountedTogether() {
            measure.member("1").in().returned("Data", "F");
            measure.member("2").in().returned("Data", "F");
            measure.member("3").in().returned("Data", Arrays.asList("M", null));
            measure.member("4").in().returned("Data", null);
            assertEquals(Map.of("F", 2L, "M", 1L), values());
        }

        @Test
        void aResourceIsTheSameHoweverOftenItWasRead() {
            measure.member("1").in().returned("Data", List.of(encounter("a"), encounter("a")));
            measure.member("2").in().returned("Data", List.of(encounter("a"), encounter("b")));
            assertEquals(Map.of("Encounter/a", 3L, "Encounter/b", 1L), values());
            var resource = measure.score(MeasureEvalType.POPULATION)
                    .sdes()
                    .get(0)
                    .values()
                    .get(0)
                    .resource();
            assertNotNull(resource.json(), "no criteria used it, so the report has to contain it");
        }

        @Test
        void aMissingExpressionIsAnError() {
            measure.member("1").in(INITIALPOPULATION);
            var scored = measure.score(MeasureEvalType.POPULATION);
            assertEquals(1, scored.errors().size());
            assertEquals(0, count(scored, INITIALPOPULATION));
        }
    }

    /** An identifier without a value cannot be told apart from others, in a stratum or as data. */
    @Test
    void whatFailsForOneMemberConcernsNothingElse() {
        var measure = new TestMeasure(MeasureScoring.COHORT, "boolean")
                .populations(INITIALPOPULATION)
                .stratifier("Id")
                .sde("Data")
                .sde("Other data");
        measure.member("1")
                .in(INITIALPOPULATION)
                .returned("Id", new Identifier())
                .returned("Data", new Identifier())
                .returned("Other data", "a")
                .and("2")
                .in(INITIALPOPULATION)
                .returned("Id", new Identifier().setValue("x"))
                .returned("Data", new Identifier().setValue("x"))
                .returned("Other data", "a");

        var scored = measure.score(MeasureEvalType.POPULATION);
        assertEquals(1, scored.errors().size(), scored.errors().toString());
        assertEquals("Patient/1", scored.errors().get(0).subjectId());
        assertEquals(Stage.STRATIFICATION, scored.errors().get(0).stage());
        var group = scored.groups().get(0);
        assertEquals(2, group.populations().get(0).count());
        assertEquals(1, group.stratifiers().get(0).strata().size());
        assertEquals(1, scored.sdes().get(0).values().get(0).count());
        assertEquals(2, scored.sdes().get(1).values().get(0).count());

        var individuals = measure.all(MeasureEvalType.SUBJECT);
        assertEquals(1, individuals.get(0).errors().size());
        assertEquals(List.of(), individuals.get(1).errors());
    }
}
