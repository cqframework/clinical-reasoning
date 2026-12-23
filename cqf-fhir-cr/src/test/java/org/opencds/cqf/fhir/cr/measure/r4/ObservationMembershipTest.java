package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ca.uhn.fhir.context.FhirContext;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Encounter.EncounterStatus;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportStatus;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cql.EvaluationSettings;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePeriodValidator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

/**
 * Which encounters contribute an observation to a continuous-variable or ratio measure. Each of the
 * two patients has a finished, a cancelled and a planned encounter, of 10, 20 and 40 minutes.
 */
@SuppressWarnings("squid:S2699")
class ObservationMembershipTest {

    private static final String BASE = "http://example.com/";
    private static final String CQFM = "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/";

    private static final String CQL = """
            library Observations

            using FHIR version '4.0.1'
            include FHIRHelpers version '4.0.1' called FHIRHelpers

            context Patient

            define "All": [Encounter]
            define "Finished": [Encounter] E where E.status = 'finished'
            define "Cancelled": [Encounter] E where E.status = 'cancelled'
            define "Not Planned": [Encounter] E where E.status != 'planned'

            define function "Minutes"(encounter Encounter):
              duration in minutes of encounter.period

            // Null, which is not a valid observation, for a cancelled encounter
            define function "Minutes Unless Cancelled"(encounter Encounter):
              if encounter.status = 'cancelled' then null else duration in minutes of encounter.period
            """;

    private InMemoryFhirRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryFhirRepository(FhirContext.forR4Cached());
        var library = new Library();
        library.setId("Observations");
        library.setUrl(BASE + "Library/Observations").setName("Observations");
        library.addContent().setContentType("text/cql").setData(CQL.getBytes(StandardCharsets.UTF_8));
        repository.update(library);

        for (var patient : List.of("a", "b")) {
            repository.update((Patient) new Patient().setId("Patient/" + patient));
            encounter(patient, EncounterStatus.FINISHED, 10);
            encounter(patient, EncounterStatus.CANCELLED, 20);
            encounter(patient, EncounterStatus.PLANNED, 40);
        }
    }

    @Test
    void excludedItemsAreNotObserved() {
        continuousVariable("excluding", "All", "All", "Cancelled", "Minutes");

        assertObservations(evaluate("excluding").get("excluding"), 4, 100);
    }

    @Test
    void theObservationFunctionIsNotCalledForExcludedItems() {
        // The function's result is invalid for a cancelled encounter, so calling it would fail the subject
        continuousVariable("excluding", "All", "All", "Cancelled", "Minutes Unless Cancelled");

        assertObservations(evaluate("excluding").get("excluding"), 4, 100);
    }

    @Test
    void withoutAnExclusionEveryItemIsObserved() {
        continuousVariable("everything", "All", "All", null, "Minutes");

        assertObservations(evaluate("everything").get("everything"), 6, 140);
    }

    @Test
    void allOfASubjectsObservationsAreDroppedWhenAnItemIsOutsideTheInitialPopulation() {
        // The planned encounter is in the measure population criteria but not the initial population
        continuousVariable("outside", "Not Planned", "All", null, "Minutes");

        assertObservations(evaluate("outside").get("outside"), 0, null);
    }

    @Test
    void measuresSharingALibraryAndPopulationIdsKeepTheirOwnItems() {
        continuousVariable("excluding", "All", "All", "Cancelled", "Minutes");
        continuousVariable("everything", "All", "All", null, "Minutes");
        continuousVariable("outside", "Not Planned", "All", null, "Minutes");

        var reports = evaluate("excluding", "everything", "outside");

        assertObservations(reports.get("excluding"), 4, 100);
        assertObservations(reports.get("everything"), 6, 140);
        assertObservations(reports.get("outside"), 0, null);
    }

    @Test
    void groupsWithTheSamePopulationIdsKeepTheirOwnItems() {
        var measure = continuousVariable("groups", "All", "All", "Cancelled", "Minutes");
        var second = measure.getGroupFirstRep().copy();
        second.setId("group-2");
        second.getPopulation().removeIf(p -> "measure-population-exclusion".equals(p.getId()));
        measure.addGroup(second);
        repository.update(measure);

        var report = evaluate("groups").get("groups");

        assertObservations(report, 0, 4, 100);
        assertObservations(report, 1, 6, 140);
    }

    @Test
    void ratioDropsAllOfASubjectsObservationsWhenAnyItemIsExcluded() {
        ratio("ratio", "Cancelled");
        ratio("ratio-no-exclusion", null);

        var reports = evaluate("ratio", "ratio-no-exclusion");

        assertEquals(0, count(reports.get("ratio"), 0, "denominator-observation"));
        assertEquals(2, count(reports.get("ratio"), 0, "numerator-observation"));
        assertEquals(6, count(reports.get("ratio-no-exclusion"), 0, "denominator-observation"));
        assertEquals(2, count(reports.get("ratio-no-exclusion"), 0, "numerator-observation"));
    }

    private void assertObservations(MeasureReport report, int count, Integer sum) {
        assertObservations(report, 0, count, sum);
    }

    private void assertObservations(MeasureReport report, int group, int count, Integer sum) {
        assertEquals(MeasureReportStatus.COMPLETE, report.getStatus());
        assertEquals(count, count(report, group, "measure-observation"));
        var score = report.getGroup().get(group).getMeasureScore().getValue();
        assertEquals(sum, score == null ? null : (Integer) score.intValue());
    }

    private static int count(MeasureReport report, int group, String populationId) {
        return report.getGroup().get(group).getPopulation().stream()
                .filter(p -> populationId.equals(p.getId()))
                .findFirst()
                .orElseThrow()
                .getCount();
    }

    private Map<String, MeasureReport> evaluate(String... measureIds) {
        var options = MeasureEvaluationOptions.defaultOptions();
        options.setEvaluationSettings(EvaluationSettings.getDefault());
        options.setEnsureSearchParameters(false);
        var service = new R4MultiMeasureService(repository, options, "http://localhost", new MeasurePeriodValidator());
        var references = List.of(measureIds).stream()
                .<MeasureReference>map(id -> new MeasureReference.ById(new IdType("Measure", id)))
                .toList();
        var start = ZonedDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        var result = service.evaluate(
                references, start, start.plusMonths(11), "population", null, new Parameters(), null, null);

        var reports = new TreeMap<String, MeasureReport>();
        for (var entry : ((Bundle) result.getParameterFirstRep().getResource()).getEntry()) {
            var report = (MeasureReport) entry.getResource();
            reports.put(report.getMeasure().substring((BASE + "Measure/").length()), report);
        }
        return reports;
    }

    private Measure continuousVariable(
            String id, String initialPopulation, String measurePopulation, String exclusion, String function) {
        var measure = measure(id, "continuous-variable");
        var group = measure.addGroup();
        group.setId("group-1");
        group.addPopulation(population("initial-population", "initial-population", initialPopulation));
        group.addPopulation(population("measure-population", "measure-population", measurePopulation));
        if (exclusion != null) {
            group.addPopulation(population("measure-population-exclusion", "measure-population-exclusion", exclusion));
        }
        group.addPopulation(observation("measure-observation", "measure-population", function));
        repository.update(measure);
        return measure;
    }

    private void ratio(String id, String denominatorExclusion) {
        var measure = measure(id, "ratio");
        var group = measure.addGroup();
        group.setId("group-1");
        group.addPopulation(population("initial-population", "initial-population", "All"));
        group.addPopulation(population("denominator", "denominator", "All"));
        if (denominatorExclusion != null) {
            group.addPopulation(population("denominator-exclusion", "denominator-exclusion", denominatorExclusion));
        }
        group.addPopulation(population("numerator", "numerator", "Finished"));
        group.addPopulation(observation("denominator-observation", "denominator", "Minutes"));
        group.addPopulation(observation("numerator-observation", "numerator", "Minutes"));
        repository.update(measure);
    }

    private static Measure measure(String id, String scoring) {
        var measure = new Measure();
        measure.setId(id);
        measure.setUrl(BASE + "Measure/" + id);
        measure.addLibrary(BASE + "Library/Observations");
        measure.addExtension(CQFM + "cqfm-populationBasis", new CodeType("Encounter"));
        measure.setScoring(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-scoring", scoring, null)));
        return measure;
    }

    private static MeasureGroupPopulationComponent population(String id, String code, String expression) {
        var population = new MeasureGroupPopulationComponent();
        population.setId(id);
        population.setCode(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-population", code, null)));
        population.setCriteria(
                new Expression().setLanguage("text/cql-identifier").setExpression(expression));
        return population;
    }

    private static MeasureGroupPopulationComponent observation(String id, String observed, String function) {
        var observation = population(id, "measure-observation", function);
        observation.addExtension(CQFM + "cqfm-criteriaReference", new StringType(observed));
        observation.addExtension(CQFM + "cqfm-aggregateMethod", new CodeType("sum"));
        return observation;
    }

    private void encounter(String patient, EncounterStatus status, int minutes) {
        var encounter = new Encounter();
        encounter.setId("Encounter/" + patient + "-" + status.toCode());
        encounter.setStatus(status);
        encounter.setSubject(new Reference("Patient/" + patient));
        encounter.setPeriod(new Period()
                .setStartElement(new DateTimeType("2024-03-01T10:00:00Z"))
                .setEndElement(new DateTimeType("2024-03-01T10:%02d:00Z".formatted(minutes))));
        repository.update(encounter);
    }
}
