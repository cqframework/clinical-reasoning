package org.opencds.cqf.fhir.cr.measure.r4;

import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.r4.Measure.Given;

/**
 * the purpose of this test is to validate the output and required fields for evaluating a Measure with population basis that is neither resourceType or boolean
 */
@SuppressWarnings("squid:S2699")
class DateBasisMembershipTest {
    private static final Given given = Measure.given().repositoryFor("MeasureTest");

    /** Every item is excluded, so there is nothing left to score. */
    @Test
    void datePopulation() {

        given.when()
                .measureId("ProportionDatePopulationBasis")
                .evaluate()
                .then()
                .firstGroup()
                .population(MeasurePopulationType.INITIALPOPULATION)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(10)
                .up()
                .population(MeasurePopulationType.DENOMINATOR)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(10)
                .up()
                .population(MeasurePopulationType.DENOMINATOREXCLUSION)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(10)
                .up()
                .population(MeasurePopulationType.NUMERATOR)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(0) // numerator will not display subjects in denominator exclusion
                .up()
                .hasMeasureScore(false)
                .up()
                .report();
    }

    /** The same without an exclusion: 10 of 10. */
    @Test
    void datePopulationHasScore() {

        given.when()
                .measureId("ProportionDatePopulationBasisNoExcl")
                .evaluate()
                .then()
                .firstGroup()
                .population(MeasurePopulationType.INITIALPOPULATION)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(10)
                .up()
                .population(MeasurePopulationType.DENOMINATOR)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(10)
                .up()
                .population(MeasurePopulationType.NUMERATOR)
                // Same interval for all 10 generated patients, should be a count of 10
                .hasCount(10)
                .up()
                .hasMeasureScore(true)
                .hasScore("1.0")
                .up()
                .report();
    }
}
