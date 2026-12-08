package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.CompositeScoreCalculator.WeightedComponent;

class CompositeScoreCalculatorTest {

    private static WeightedComponent component(String score, String low, String high, String weight, boolean increase) {
        return new WeightedComponent(
                new BigDecimal(score),
                low == null ? null : new BigDecimal(low),
                high == null ? null : new BigDecimal(high),
                new BigDecimal(weight),
                increase);
    }

    private static void assertScore(String expected, BigDecimal actual) {
        assertEquals(
                0, actual.compareTo(new BigDecimal(expected)), "expected %s but was %s".formatted(expected, actual));
    }

    @Test
    void weightedWithoutScoreRangesMatchesSyntheticFixture() {
        // Mirrors CompositeWeightedExample: two increase proportion components, no score ranges.
        var score = CompositeScoreCalculator.weighted(
                List.of(component("0.5", null, null, "0.4", true), component("0.75", null, null, "0.6", true)));
        // (0.4 * 0.5) + (0.6 * 0.75) = 0.65
        assertScore("0.65", score);
    }

    @Test
    void weightedWithScoreRangesAndDecreasePolarityMatchesIgDiabetesExample() {
        // FHIR CQM IG DiabetesCareWeightedComposite, matching the shipped summary MeasureReport example
        // (MeasureReport-DiabetesCareWeightedComposite-summary): all three components are decrease notation.
        //   HbA1c poor control proportion 0.4, range 0..1 (default), decrease, weight 0.4 -> adjusted 0.6
        //   ED visits 50 per 1,000 patient-months, range 0..100, decrease, weight 0.3 -> adjusted 0.5
        //   Days to follow-up 9 (median), range 0..30, decrease, weight 0.3 -> adjusted 0.7
        //   composite = ((0.4*0.6) + (0.3*0.5) + (0.3*0.7)) / (0.4+0.3+0.3) = 0.6
        var score = CompositeScoreCalculator.weighted(List.of(
                component("0.4", null, null, "0.4", false),
                component("50", "0", "100", "0.3", false),
                component("9", "0", "30", "0.3", false)));
        assertScore("0.6", score);
    }

    @Test
    void normalizedScoreIsClampedToUnitInterval() {
        // Score above the range high clamps to 1 (increase -> adjusted 1); below low clamps to 0.
        var high = CompositeScoreCalculator.weighted(List.of(component("150", "0", "100", "1", true)));
        assertScore("1", high);

        var low = CompositeScoreCalculator.weighted(List.of(component("-10", "0", "100", "1", true)));
        assertScore("0", low);
    }

    @Test
    void unequalWeightsAreNotASimpleAverage() {
        // Proves weights are actually applied: components 0 and 1 with weights 0.25 and 0.75 -> 0.75.
        var score = CompositeScoreCalculator.weighted(
                List.of(component("0", null, null, "0.25", true), component("1", null, null, "0.75", true)));
        assertScore("0.75", score);
    }

    @Test
    void rejectsEmptyComponents() {
        assertThrows(IllegalArgumentException.class, () -> CompositeScoreCalculator.weighted(List.of()));
    }

    @Test
    void rejectsDegenerateScoreRange() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CompositeScoreCalculator.weighted(List.of(component("5", "10", "10", "1", true))));
    }

    @Test
    void rejectsZeroTotalWeight() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CompositeScoreCalculator.weighted(List.of(component("0.5", null, null, "0", true))));
    }
}
