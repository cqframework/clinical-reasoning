package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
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
 * components (weights 0.4 and 0.6). Its expected composite score is
 * {@code (0.4 * 0.5) + (0.6 * 0.75) = 0.65}. Until the weighted-scoring phase lands it fails fast
 * with a clear "not yet implemented" message; this test locks in that behavior and will be updated
 * to assert the 0.65 score once the implementation is in place.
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
    void weightedCompositeNotYetImplemented() {
        var evaluate = given.when()
                .measureId("CompositeWeightedExample")
                .reportType("population")
                .subject(GROUP)
                .periodStart(PERIOD_START)
                .periodEnd(PERIOD_END)
                .evaluate();
        try {
            evaluate.then();
            fail("Composite scoring is not yet implemented and should fail");
        } catch (InvalidRequestException e) {
            assertTrue(
                    e.getMessage()
                            .contains(
                                    "Composite measure scoring is not yet implemented for measure: http://example.com/Measure/CompositeWeightedExample."));
        }
    }
}
