package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.hl7.fhir.r4.model.MeasureReport;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.r4.Measure.Given;

/**
 * Baseline test bed for composite-measure evaluation.
 *
 * <p>The two synthetic component measures ({@code CompositeComponentA}, {@code CompositeComponentB})
 * are plain boolean-basis proportion measures with deterministic, known scores over the four-patient
 * {@code group-composite-1}: component A scores 0.5 (2/4) and component B scores 0.75 (3/4). They
 * carry no proprietary terminology, so they can ship with the repository and give the composite
 * scoring phases a stable, license-clean foundation to build on.
 *
 * <p>{@code CompositeWeightedExample} is a weighted (component-based) composite over those two
 * components (weights 0.4 and 0.6), evaluated end to end through {@code $evaluate-measure}. Its
 * composite score is {@code (0.4 * 0.5) + (0.6 * 0.75) = 0.65}.
 */
class CompositeComponentEvaluationTest {

    private static final Given given = Measure.given().repositoryFor("CompositeComponentEvaluation");

    private static final String PERIOD_START = "2024-01-01";
    private static final String PERIOD_END = "2024-12-31";
    private static final String GROUP = "Group/group-composite-1";

    @Test
    void componentAScoresOneHalf() {
        given.when()
                .measureId("CompositeComponentA")
                .reportType("population")
                .subject(GROUP)
                .periodStart(PERIOD_START)
                .periodEnd(PERIOD_END)
                .evaluate()
                .then()
                .firstGroup()
                .population(MeasurePopulationType.INITIALPOPULATION)
                .hasCount(4)
                .up()
                .population(MeasurePopulationType.DENOMINATOR)
                .hasCount(4)
                .up()
                .population(MeasurePopulationType.NUMERATOR)
                .hasCount(2)
                .up()
                .hasScore("0.5")
                .up()
                .report();
    }

    @Test
    void componentBScoresThreeQuarters() {
        given.when()
                .measureId("CompositeComponentB")
                .reportType("population")
                .subject(GROUP)
                .periodStart(PERIOD_START)
                .periodEnd(PERIOD_END)
                .evaluate()
                .then()
                .firstGroup()
                .population(MeasurePopulationType.INITIALPOPULATION)
                .hasCount(4)
                .up()
                .population(MeasurePopulationType.DENOMINATOR)
                .hasCount(4)
                .up()
                .population(MeasurePopulationType.NUMERATOR)
                .hasCount(3)
                .up()
                .hasScore("0.75")
                .up()
                .report();
    }

    @Test
    void weightedCompositeScores() {
        var report = given.when()
                .measureId("CompositeWeightedExample")
                .reportType("population")
                .subject(GROUP)
                .periodStart(PERIOD_START)
                .periodEnd(PERIOD_END)
                .evaluate()
                .then()
                .measureReport();

        assertEquals(1, report.getGroup().size());
        var group = report.getGroupFirstRep();
        assertTrue(group.hasMeasureScore(), "composite group should have a measure score");
        // (0.4 * 0.5) + (0.6 * 0.75) = 0.65; compareTo is scale-insensitive.
        assertEquals(0, group.getMeasureScore().getValue().compareTo(new BigDecimal("0.65")));
    }

    @Test
    void allOrNothingCompositeScores() {
        // Only the two subjects in the numerator of BOTH components count: 2/4 = 0.5.
        var group = evaluateCompositeGroup("CompositeAllOrNothingExample");
        assertScore(group, "0.5");
        assertEquals(4, populationCount(group, MeasurePopulationType.DENOMINATOR));
        assertEquals(2, populationCount(group, MeasurePopulationType.NUMERATOR));
    }

    @Test
    void opportunityCompositeScores() {
        // sum(numerators)/sum(denominators) = (2 + 3) / (4 + 4) = 0.625.
        var group = evaluateCompositeGroup("CompositeOpportunityExample");
        assertScore(group, "0.625");
        assertEquals(8, populationCount(group, MeasurePopulationType.DENOMINATOR));
        assertEquals(5, populationCount(group, MeasurePopulationType.NUMERATOR));
    }

    @Test
    void linearCompositeScores() {
        // Average per-subject fraction = (1 + 1 + 0.5 + 0) / 4 = 0.625. Linear is scored as a
        // continuous-variable measure, so the population is measure-population, not denominator.
        var group = evaluateCompositeGroup("CompositeLinearExample");
        assertScore(group, "0.625");
        assertEquals(4, populationCount(group, MeasurePopulationType.MEASUREPOPULATION));
        assertEquals(4, populationCount(group, MeasurePopulationType.MEASUREOBSERVATION));
    }

    @Test
    void groupIdSelectsDifferentGroupsOfTheSameComponent() {
        // All-or-nothing over the SAME multi-group component referenced twice (mg-1 = age>=60 numerator,
        // mg-2 = age>=30 numerator). The component is resolved/evaluated once; each reference reads its
        // own group. Subjects meeting both numerators are {1950, 1960} -> 2/4 = 0.5.
        var group = evaluateCompositeGroup("CompositeGroupIdExample");
        assertScore(group, "0.5");
        assertEquals(4, populationCount(group, MeasurePopulationType.DENOMINATOR));
        assertEquals(2, populationCount(group, MeasurePopulationType.NUMERATOR));
    }

    @Test
    void opportunityCompositeHonorsComponentDenominatorExclusion() {
        // Component Excl excludes the 2010 patient from its denominator. Denominator opportunities
        // 4 + 4 = 8, denominator-exclusion 1, numerator opportunities 2 + 3 = 5, so 5 / (8 - 1).
        // Without exclusion handling this would be 5/8 = 0.625.
        var group = evaluateCompositeGroup("CompositeExclusionOpportunityExample");
        assertScore(group, "0.7142857142857143");
        assertEquals(8, populationCount(group, MeasurePopulationType.DENOMINATOR));
        assertEquals(1, populationCount(group, MeasurePopulationType.DENOMINATOREXCLUSION));
        assertEquals(5, populationCount(group, MeasurePopulationType.NUMERATOR));
    }

    private MeasureReport.MeasureReportGroupComponent evaluateCompositeGroup(String measureId) {
        var report = given.when()
                .measureId(measureId)
                .reportType("population")
                .subject(GROUP)
                .periodStart(PERIOD_START)
                .periodEnd(PERIOD_END)
                .evaluate()
                .then()
                .measureReport();
        assertEquals(1, report.getGroup().size());
        return report.getGroupFirstRep();
    }

    private static void assertScore(MeasureReport.MeasureReportGroupComponent group, String expected) {
        assertTrue(group.hasMeasureScore(), "composite group should have a measure score");
        assertEquals(0, group.getMeasureScore().getValue().compareTo(new BigDecimal(expected)));
    }

    private static int populationCount(MeasureReport.MeasureReportGroupComponent group, MeasurePopulationType type) {
        return group.getPopulation().stream()
                .filter(p ->
                        p.hasCode() && p.getCode().getCodingFirstRep().getCode().equals(type.toCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No population of type " + type.toCode()))
                .getCount();
    }
}
