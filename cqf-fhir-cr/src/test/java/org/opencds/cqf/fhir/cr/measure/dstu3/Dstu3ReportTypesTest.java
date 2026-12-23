package org.opencds.cqf.fhir.cr.measure.dstu3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.hl7.fhir.dstu3.model.ListResource;
import org.hl7.fhir.dstu3.model.MeasureReport;
import org.hl7.fhir.dstu3.model.MeasureReport.MeasureReportType;
import org.junit.jupiter.api.Test;

/** Every kind of DSTU3 report comes out of the same pipeline as those for R4. */
class Dstu3ReportTypesTest {

    private static final Measure.Given GIVEN = Measure.given().repositoryFor("EXM105FHIR3Measure");

    /** @param subject null for all patients */
    private static MeasureReport report(String reportType, @Nullable String subject) {
        return GIVEN.when()
                .measureId("measure-EXM105-FHIR3-8.0.000")
                .periodStart("2019-01-01")
                .periodEnd("2020-01-01")
                .subject(subject)
                .reportType(reportType)
                .evaluate()
                .then()
                .measureReport();
    }

    private static Map<String, Integer> counts(MeasureReport report) {
        var counts = new TreeMap<String, Integer>();
        report.getGroupFirstRep()
                .getPopulation()
                .forEach(population ->
                        counts.put(population.getCode().getCodingFirstRep().getCode(), population.getCount()));
        return counts;
    }

    @Test
    void aSummaryIsTheSumOfTheIndividuals() {
        var summary = report("population", null);
        assertEquals(MeasureReportType.SUMMARY, summary.getType());
        assertFalse(summary.hasPatient());

        var sum = new TreeMap<String, Integer>();
        for (var patient :
                List.of("Patient/denom-EXM105-FHIR3", "Patient/denomex-EXM105-FHIR3", "Patient/numer-EXM105-FHIR3")) {
            var individual = report("patient", patient);
            assertEquals(MeasureReportType.INDIVIDUAL, individual.getType());
            assertEquals(patient, individual.getPatient().getReference());
            counts(individual).forEach((population, count) -> sum.merge(population, count, Integer::sum));
        }
        assertEquals(sum, counts(summary));
        assertTrue(sum.get("denominator") > 0, "nothing was counted");
    }

    @Test
    void aPatientListNamesThePatients() {
        var report = report("patient-list", null);
        assertEquals(MeasureReportType.PATIENTLIST, report.getType());
        for (var population : report.getGroupFirstRep().getPopulation()) {
            if (population.getCount() == 0) {
                assertFalse(population.hasPatients());
                continue;
            }
            var id = population.getPatients().getReference().substring(1);
            var list = report.getContained().stream()
                    .filter(contained -> id.equals(contained.getIdElement().getIdPart()))
                    .map(ListResource.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertEquals(population.getCount(), list.getEntry().size());
        }
    }
}
