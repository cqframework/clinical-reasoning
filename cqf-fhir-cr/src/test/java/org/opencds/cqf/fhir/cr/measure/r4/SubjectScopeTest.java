package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Condition;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

/**
 * What a subject can be, and what its CQL can be about. The pipeline takes a reference to a resource of
 * any type, and CQL decides whether it asks about that or about everybody.
 */
class SubjectScopeTest {

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();
    private static final String CQFM = "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/";
    private static final String HEADER = """
            library Scope
            using FHIR version '4.0.1'
            include FHIRHelpers version '4.0.1' called FHIRHelpers
            """;

    /** Encounters are the subjects here, and not the items of a patient. */
    @Test
    void subjectsCanBeOfAnyType() {
        var measure = measure("boolean", "proportion");
        measure.addGroup()
                .addPopulation(population("initial-population", "Finished"))
                .addPopulation(population("denominator", "Finished"))
                .addPopulation(population("numerator", "Observed"));
        var cql = HEADER + """
                context Encounter
                define "Finished": Encounter.status = 'finished'
                define "Observed": exists [Observation]
                """;

        var subjects = List.of("Encounter/0", "Encounter/1", "Encounter/2");
        assertEquals(
                Map.of("initial-population", 2, "denominator", 2, "numerator", 1),
                counts(evaluate(measure, cql, subjects, MeasureEvalType.POPULATION), 0));
        assertEquals(
                "Encounter/1",
                evaluate(measure, cql, List.of("Encounter/1"), MeasureEvalType.SUBJECT)
                        .getSubject()
                        .getReference());
    }

    @Test
    void aSubjectNeedsAType() {
        var measure = measure("boolean", "cohort");
        measure.addGroup().addPopulation(population("initial-population", "Everybody"));
        var cql = HEADER + """
                context Patient
                define "Everybody": true
                """;
        var subjects = List.of("0");
        var error = assertThrows(
                InvalidRequestException.class, () -> evaluate(measure, cql, subjects, MeasureEvalType.POPULATION));
        assertEquals(
                "Unable to determine Subject type for id: 0. SubjectIds must be in the format {subjectType}/{subjectId} (e.g. Patient/123)",
                error.getMessage());
    }

    /** Whoever divides a population must make sure that such an expression still sees all of it. */
    @Test
    void anExpressionCanBeAboutTheWholePopulation() {
        var measure = measure("boolean", "cohort");
        measure.addGroup().addPopulation(population("initial-population", "Above Average"));
        var cql = HEADER + """
                context Unfiltered
                define "All Conditions": Count([Condition])
                define "All Patients": Count([Patient])
                context Patient
                define "Above Average": Count([Condition]) * "All Patients" > "All Conditions"
                """;

        assertEquals(
                Map.of("initial-population", 1),
                counts(evaluate(measure, cql, List.of("Patient/0", "Patient/1"), MeasureEvalType.POPULATION), 0));
    }

    /** What functions return belongs to a group, and is not found again by the ids in it. */
    @Test
    void groupsWithTheSameIdsHaveObservationsOfTheirOwn() {
        var measure = measure("Encounter", "continuous-variable");
        for (var encounters : List.of("All", "Finished")) {
            var observation = population("measure-observation", "Observe");
            observation.addExtension(CQFM + "cqfm-criteriaReference", new StringType("measure-population"));
            observation.addExtension(CQFM + "cqfm-aggregateMethod", new CodeType("count"));
            measure.addGroup()
                    .addPopulation(population("initial-population", encounters))
                    .addPopulation(population("measure-population", encounters))
                    .addPopulation(observation);
        }
        var cql = HEADER + """
                context Patient
                define "All": [Encounter]
                define "Finished": [Encounter] E where E.status = 'finished'
                define function "Observe"(encounter Encounter): 1
                """;

        var report = evaluate(measure, cql, List.of("Patient/0"), MeasureEvalType.POPULATION);
        assertEquals(3, report.getGroup().get(0).getMeasureScore().getValue().intValue());
        assertNotNull(report.getGroup().get(1).getMeasureScore().getValue(), "the second group has no score");
        assertEquals(2, report.getGroup().get(1).getMeasureScore().getValue().intValue());
    }

    private static MeasureReport evaluate(Measure measure, String cql, List<String> subjects, MeasureEvalType type) {
        var repository = new InMemoryFhirRepository(FHIR_CONTEXT, everything(measure, cql));
        var service =
                new MeasureService<>(new R4MeasureVersion(), repository, MeasureEvaluationOptions.defaultOptions());
        var engine = Engines.forRepository(repository);
        var measures = List.of(measure);
        var plan = service.plan(measures, null, null, type);
        var report = service.open(measures, plan, engine).first(subjects).report();
        assertEquals(List.of(), report.getContained(), "errors");
        return report;
    }

    private static Map<String, Integer> counts(MeasureReport report, int group) {
        return report.getGroup().get(group).getPopulation().stream()
                .collect(Collectors.toMap(
                        population -> population.getCode().getCodingFirstRep().getCode(),
                        MeasureReport.MeasureReportGroupPopulationComponent::getCount));
    }

    private static Bundle everything(Measure measure, String cql) {
        var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
        var library = new Library().setName("Scope").setUrl("http://example.com/Library/Scope");
        library.setId("Scope");
        library.addContent().setContentType("text/cql").setData(cql.getBytes(StandardCharsets.UTF_8));
        bundle.addEntry().setResource(library);
        bundle.addEntry().setResource(measure);
        for (int i = 0; i < 2; i++) {
            bundle.addEntry().setResource((Patient) new Patient().setId("Patient/" + i));
        }
        // Two of patient 0 and one of patient 1
        for (int i = 0; i < 3; i++) {
            var condition = new Condition().setSubject(new Reference("Patient/" + i / 2));
            condition.setId("Condition/" + i);
            bundle.addEntry().setResource(condition);
        }
        Function<Integer, Encounter.EncounterStatus> status =
                i -> i == 2 ? Encounter.EncounterStatus.PLANNED : Encounter.EncounterStatus.FINISHED;
        for (int i = 0; i < 3; i++) {
            var encounter = new Encounter().setStatus(status.apply(i)).setSubject(new Reference("Patient/0"));
            encounter.setId("Encounter/" + i);
            bundle.addEntry().setResource(encounter);
        }
        var observation =
                new Observation().setSubject(new Reference("Patient/0")).setEncounter(new Reference("Encounter/1"));
        observation.setId("Observation/0");
        bundle.addEntry().setResource(observation);
        return bundle;
    }

    private static Measure measure(String basis, String scoring) {
        var measure =
                new Measure().setUrl("http://example.com/Measure/Scope").addLibrary("http://example.com/Library/Scope");
        measure.setId("Measure/Scope");
        measure.setScoring(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-scoring", scoring, null)));
        measure.addExtension(CQFM + "cqfm-populationBasis", new CodeType(basis));
        return measure;
    }

    private static MeasureGroupPopulationComponent population(String code, String expression) {
        var population = new MeasureGroupPopulationComponent();
        population.setId(code);
        population.setCode(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-population", code, null)));
        population.setCriteria(
                new Expression().setLanguage("text/cql-identifier").setExpression(expression));
        return population;
    }
}
