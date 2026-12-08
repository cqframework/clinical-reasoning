package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.r4.Measure.Given;
import org.opencds.cqf.fhir.cr.measure.r4.Measure.When;

/**
 * Composite is now a recognized MeasureScoring type (enum value present) but its evaluation is not
 * yet implemented, so a composite measure fails fast with a clear "not yet implemented" message
 * rather than the old "not a valid Measure Scoring Type" rejection. This test locks in that
 * behavior until the composite implementation phases land.
 */
class MeasureScoringTypeCompositeTest {
    // req'd populations
    // exception works
    // exclusion works
    // has score
    // resource based
    // boolean based
    // group scoring def
    private static final Given given = Measure.given().repositoryFor("MeasureTest");

    @Test
    void compositeBoolean() {
        final When evaluate =
                given.when().measureId("CompositeBooleanAllPopulations").evaluate();
        try {
            evaluate.then();
            fail("Composite scoring is not yet implemented and should fail");
        } catch (InvalidRequestException e) {
            assertTrue(
                    e.getMessage()
                            .contains(
                                    "Composite measure scoring is not yet implemented for measure: http://example.com/Measure/CompositeBooleanAllPopulations."));
        }
    }
}
