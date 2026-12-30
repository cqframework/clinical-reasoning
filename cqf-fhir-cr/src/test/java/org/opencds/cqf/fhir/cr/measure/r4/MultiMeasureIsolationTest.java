package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.util.List;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportStatus;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.r4.MultiMeasure.Given;

/**
 * Verifies multi-measure / multi-library isolation when one library has unresolvable dependencies
 * (here: a missing ValueSet) and the others are clean. The failing measure must surface its
 * underlying CqlException as a contained OperationOutcome with status=ERROR; the clean measures
 * must complete normally with COMPLETE status, no contained OperationOutcome, and their
 * function-based stratifier strata populated.
 */
@SuppressWarnings("squid:S2699")
class MultiMeasureIsolationTest {

    private static final Given GIVEN_REPO = MultiMeasure.given().repositoryFor("MeasureStratifierTest");

    /**
     * Three measures share an evaluation:
     * - A (clean): MultiMeasureCleanA, encounter basis, function-component stratifier.
     * - B (broken): MultiMeasureBrokenLibraryB — IP references a ValueSet not present in the IG;
     *   component stratifier expression is a CQL function taking an Encounter.
     * - C (clean): MultiMeasureCleanC, identical shape to A.
     *
     * <p>Asserts:
     * - A's MeasureReport is COMPLETE with no contained OperationOutcome and a populated stratifier.
     * - B's MeasureReport is ERROR with a contained OperationOutcome whose diagnostic contains
     *   "Unable to locate ValueSet" — i.e. B's failure must surface the engine-level message,
     *   not the masking "Expression result: Initial Population is missing" diagnostic.
     * - C's MeasureReport is COMPLETE with no contained OperationOutcome and a populated stratifier.
     *
     * <p>This guards both: (1) the diagnostic-shape fix for function-based stratifiers, and (2) the
     * multi-measure isolation property — a failure in one library must not poison sibling reports
     * or short-circuit their evaluation.
     */
    @Test
    void oneFailingLibraryDoesNotPoisonSiblings() {
        var when = GIVEN_REPO
                .when()
                .measureId("MultiMeasureCleanA")
                .measureId("MultiMeasureBrokenLibraryB")
                .measureId("MultiMeasureCleanC")
                .periodStart("2024-01-01")
                .periodEnd("2024-12-31")
                .reportType("population")
                .evaluate();

        var then = when.then().hasMeasureReportCount(3);

        // Measure A: clean — must complete without errors and populate stratifier strata.
        then.measureReport("http://example.com/Measure/MultiMeasureCleanA")
                .hasMeasureReportStatus(MeasureReportStatus.COMPLETE)
                .hasContainedResourceCount(0)
                .firstGroup()
                .population(MeasurePopulationType.INITIALPOPULATION)
                .up()
                .firstStratifier();

        // Measure B: broken — must surface the underlying CqlException via contained OperationOutcome.
        then.measureReport("http://example.com/Measure/MultiMeasureBrokenLibraryB")
                .hasMeasureReportStatus(MeasureReportStatus.ERROR)
                .hasContainedOperationOutcome()
                .hasContainedOperationOutcomeMsg("Unable to locate ValueSet");

        // Measure C: clean — must complete without errors and populate stratifier strata,
        // proving the loop did not short-circuit on Measure B.
        then.measureReport("http://example.com/Measure/MultiMeasureCleanC")
                .hasMeasureReportStatus(MeasureReportStatus.COMPLETE)
                .hasContainedResourceCount(0)
                .firstGroup()
                .population(MeasurePopulationType.INITIALPOPULATION)
                .up()
                .firstStratifier();
    }

    /** The broken measure uses the same library as C, and A has its own. */
    @Test
    void oneInvalidMeasureDoesNotPoisonSiblings() {
        var then = GIVEN_REPO
                .when()
                .measureId("MultiMeasureCleanA")
                .measureId("MultiMeasureBrokenStratifier")
                .measureId("MultiMeasureCleanC")
                .periodStart("2024-01-01")
                .periodEnd("2024-12-31")
                .reportType("population")
                .evaluate()
                .then()
                .hasMeasureReportCount(3);

        then.measureReport("http://example.com/Measure/MultiMeasureBrokenStratifier")
                .hasMeasureReportStatus(MeasureReportStatus.ERROR)
                .hasContainedOperationOutcomeMsg("No Such Function");
        for (var clean : List.of("MultiMeasureCleanA", "MultiMeasureCleanC")) {
            var report = then.measureReport("http://example.com/Measure/" + clean)
                    .hasMeasureReportStatus(MeasureReportStatus.COMPLETE)
                    .hasContainedResourceCount(0)
                    .report();
            assertTrue(report.getGroupFirstRep().getPopulationFirstRep().getCount() > 0, clean);
        }
    }

    /** What is wrong with a measure is found before any patient is evaluated, and so is reported once. */
    @Test
    void anInvalidMeasureHasOneErrorHoweverManyPatients() {
        GIVEN_REPO
                .when()
                .measureId("MultiMeasureBrokenStratifier")
                .periodStart("2024-01-01")
                .periodEnd("2024-12-31")
                .reportType("population")
                .evaluate()
                .then()
                .measureReport("http://example.com/Measure/MultiMeasureBrokenStratifier")
                .hasContainedResourceCount(1)
                .hasContainedOperationOutcomeMsg("Exception for measure");
    }

    @Test
    void noMeasuresIsAnInvalidRequest() {
        var when = GIVEN_REPO.when().reportType("population").evaluate();
        assertThrows(InvalidRequestException.class, when::then);
    }
}
