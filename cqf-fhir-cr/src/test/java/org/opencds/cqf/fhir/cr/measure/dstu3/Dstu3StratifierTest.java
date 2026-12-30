package org.opencds.cqf.fhir.cr.measure.dstu3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hl7.fhir.dstu3.model.MeasureReport;
import org.hl7.fhir.dstu3.model.MeasureReport.MeasureReportGroupStratifierComponent;
import org.hl7.fhir.dstu3.model.MeasureReport.StratifierGroupComponent;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.dstu3.Measure.Given;

/** Two female patients and a male one, with two finished encounters and a planned one between them. */
class Dstu3StratifierTest {

    private static final Given GIVEN = Measure.given().repositoryFor("Stratifiers");

    @Test
    void patientsAreDividedByAValue() {
        var strata = strata(report("ByPatient", "population"));
        assertEquals(Map.of("female", List.of(2, 2, 2), "male", List.of(1, 1, 0)), counts(strata));
        for (var stratum : strata.getStratum()) {
            assertEquals("female".equals(stratum.getValue()) ? 1.0 : 0.0, score(stratum));
        }
    }

    @Test
    void itemsAreDividedByAFunction() {
        var strata = strata(report("ByEncounter", "population"));
        assertEquals(Map.of("finished", List.of(2, 2, 2), "planned", List.of(1, 1, 0)), counts(strata));
    }

    @Test
    void anIndividualReportHasItsOwnStratumOnly() {
        var report = GIVEN.when()
                .measureId("ByPatient")
                .subject("Patient/male-1")
                .reportType("patient")
                .evaluate()
                .then()
                .measureReport();
        assertEquals(Map.of("male", List.of(1, 1, 0)), counts(strata(report)));
    }

    @Test
    void aPatientListHasThePatientsOfEachStratum() {
        var report = report("ByPatient", "patient-list");
        for (var stratum : strata(report).getStratum()) {
            var population = stratum.getPopulationFirstRep();
            assertTrue(population.hasPatients(), stratum.getValue());
            assertTrue(report.getContained().stream()
                    .anyMatch(list -> ("#" + list.getIdElement().getIdPart())
                                    .equals(population.getPatients().getReference())
                            || list.getId().equals(population.getPatients().getReference())));
        }
    }

    private static MeasureReport report(String measureId, String type) {
        return GIVEN.when()
                .measureId(measureId)
                .reportType(type)
                .evaluate()
                .then()
                .measureReport();
    }

    private static MeasureReportGroupStratifierComponent strata(MeasureReport report) {
        return report.getGroupFirstRep().getStratifierFirstRep();
    }

    private static double score(StratifierGroupComponent stratum) {
        return stratum.getMeasureScoreElement().getValue().doubleValue();
    }

    /** The initial population, denominator and numerator of each stratum. */
    private static Map<String, List<Integer>> counts(MeasureReportGroupStratifierComponent stratifier) {
        return stratifier.getStratum().stream()
                .collect(Collectors.toMap(
                        StratifierGroupComponent::getValue,
                        stratum -> stratum.getPopulation().stream()
                                .map(population -> population.getCount())
                                .toList()));
    }
}
