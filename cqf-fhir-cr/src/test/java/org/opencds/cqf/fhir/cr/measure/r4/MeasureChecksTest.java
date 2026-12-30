package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Procedure;
import org.hl7.fhir.r4.model.Reference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

/**
 * What is wrong with a measure is known from the types that its CQL declares. If those leave it open,
 * only the subjects are left out whose results are wrong.
 */
class MeasureChecksTest {

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();
    private static final String CQFM = "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/";
    private static final List<String> SUBJECTS = List.of("Patient/both", "Patient/encounters", "Patient/none");

    /** The same for each model. Values are always of FHIR, whichever model declares their type. */
    private static final String CQL = """
            library Types
            using %s
            include FHIRHelpers version '4.0.1' called FHIRHelpers
            context Patient
            define "Encounters": [Encounter]
            define "First encounter": First([Encounter])
            define "No encounters": [Encounter] E where false
            define "No procedures": [Procedure] P where false
            define "Either": [Encounter] union [Procedure]
            define "Has encounter": exists [Encounter]
            define "Booleans": { true, false }
            define "Texts": { 'a', 'b' }
            define "Text": 'a'
            define "Null": null
            define "Empty": {}
            define "Gender": Patient.gender
            define "Encounter or text": if exists [Procedure] then First([Encounter]) else 'none'
            """;

    private static final String FHIR = "FHIR version '4.0.1'";
    private static final String QICORE = "QICore version '4.1.1'";

    enum Outcome {
        /** Without errors. */
        VALID,
        /** One error, for the measure, and nobody is counted. */
        REJECTED,
        /** An error for a subject. */
        SUBJECT_LEFT_OUT
    }

    @ParameterizedTest
    @CsvSource({
        "Encounter, Encounters, VALID, 3",
        "Encounter, First encounter, VALID, 2",
        "Encounter, No encounters, VALID, 0",
        "Encounter, Null, VALID, 0",
        "Encounter, Empty, VALID, 0",
        "Encounter, Has encounter, REJECTED, 0",
        "Encounter, Booleans, REJECTED, 0",
        "Encounter, Texts, REJECTED, 0",
        // Nobody has one, but it would be wrong if somebody did
        "Encounter, No procedures, REJECTED, 0",
        // Only wrong for the patient who also has a procedure
        "Encounter, Either, SUBJECT_LEFT_OUT, 1",
        "boolean, Has encounter, VALID, 2",
        "boolean, Null, VALID, 0",
        "boolean, Encounters, REJECTED, 0",
        "boolean, First encounter, REJECTED, 0",
        "boolean, Either, REJECTED, 0",
        "boolean, Texts, REJECTED, 0",
        "boolean, Missing, REJECTED, 0",
        "Encounter, Missing, REJECTED, 0",
    })
    void populationsConsistOfTheirBasis(String basis, String expression, Outcome outcome, int count) {
        check(evaluate(FHIR, measure(basis, expression)), outcome, count);
    }

    @Test
    void populationsNeedAnExpression() {
        check(evaluate(FHIR, measure("boolean", null)), Outcome.REJECTED, 0);
    }

    /** CQL names a profile, and a value says of which resource it is. */
    @ParameterizedTest
    @CsvSource({
        "Encounter, Encounters, VALID, 3",
        "Encounter, First encounter, VALID, 2",
        "Encounter, No encounters, VALID, 0",
        "Encounter, Has encounter, REJECTED, 0",
        "Encounter, Texts, REJECTED, 0",
        "Encounter, Either, SUBJECT_LEFT_OUT, 1",
        "Procedure, Encounters, SUBJECT_LEFT_OUT, 0",
        "boolean, Has encounter, VALID, 2",
        "boolean, Encounters, REJECTED, 0",
    })
    void typesOfQICoreAreProfiles(String basis, String expression, Outcome outcome, int count) {
        check(evaluate(QICORE, measure(basis, expression)), outcome, count);
    }

    @ParameterizedTest
    @CsvSource({
        "Encounter, Encounters, Encounters, VALID, 3",
        "Encounter, Encounters, No encounters, VALID, 3",
        "Encounter, Encounters, Null, VALID, 3",
        "Encounter, Encounters, Has encounter, REJECTED, 0",
        "Encounter, Encounters, No procedures, REJECTED, 0",
        "boolean, Has encounter, Has encounter, VALID, 2",
        "boolean, Has encounter, Encounters, REJECTED, 0",
    })
    void criteriaStratifiersSelectFromTheBasis(
            String basis, String expression, String stratifier, Outcome outcome, int count) {
        var measure = measure(basis, expression);
        measure.getGroupFirstRep().addStratifier().setCriteria(cql(stratifier)).setId("s");
        check(evaluate(FHIR, measure), outcome, count);
    }

    @ParameterizedTest
    @CsvSource({
        "boolean, Has encounter, Gender, VALID, 2",
        "boolean, Has encounter, Text, VALID, 2",
        "boolean, Has encounter, Null, VALID, 2",
        "boolean, Has encounter, First encounter, REJECTED, 0",
        "boolean, Has encounter, No encounters, REJECTED, 0",
        "boolean, Has encounter, Either, REJECTED, 0",
        "Encounter, Encounters, Gender, VALID, 3",
        "Encounter, Encounters, Encounters, REJECTED, 0",
        // The stratifier has no value for one patient, who still counts in the population
        "boolean, Has encounter, Encounter or text, SUBJECT_LEFT_OUT, 2",
    })
    void otherStratifiersHaveScalarValues(
            String basis, String expression, String stratifier, Outcome outcome, int count) {
        var measure = measure(basis, expression);
        var values = measure.getGroupFirstRep().addStratifier();
        values.setId("s");
        values.addComponent()
                .setCriteria(cql(stratifier))
                .setCode(new CodeableConcept().setText("s"))
                .setId("c");
        var report = evaluate(FHIR, measure);
        check(report, outcome, count);
        if (outcome == Outcome.SUBJECT_LEFT_OUT) {
            assertEquals(
                    List.of(1),
                    report.report().getGroupFirstRep().getStratifierFirstRep().getStratum().stream()
                            .map(stratum -> stratum.getPopulationFirstRep().getCount())
                            .toList());
        }
    }

    @ParameterizedTest
    @CsvSource({"Gender, VALID, 2", "Missing, REJECTED, 0"})
    void supplementalDataHasToExist(String expression, Outcome outcome, int count) {
        var measure = measure("boolean", "Has encounter");
        measure.addSupplementalData()
                .addUsage(new CodeableConcept(new Coding(
                        "http://terminology.hl7.org/CodeSystem/measure-data-usage", "supplemental-data", null)))
                .setCriteria(cql(expression))
                .setId("sde");
        check(evaluate(FHIR, measure), outcome, count);
    }

    private static void check(ScoredReport<MeasureReport> report, Outcome outcome, int count) {
        var errors = report.measure().errors();
        var texts = errors.stream().map(EvaluationError::text).toList();
        switch (outcome) {
            case VALID -> assertEquals(List.of(), texts);
            case REJECTED -> {
                assertEquals(1, errors.size(), texts.toString());
                assertTrue(
                        texts.get(0).startsWith("Exception for measure: http://example.com/Measure/Types, Message: "),
                        texts.toString());
            }
            case SUBJECT_LEFT_OUT ->
                assertTrue(
                        !errors.isEmpty() && errors.stream().allMatch(error -> error.subjectId() != null),
                        texts.toString());
        }
        assertEquals(
                count,
                report.report().getGroupFirstRep().getPopulationFirstRep().getCount(),
                texts.toString());
    }

    private static ScoredReport<MeasureReport> evaluate(String model, Measure measure) {
        var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
        var library = new Library().setName("Types").setUrl("http://example.com/Library/Types");
        library.setId("Types");
        library.addContent()
                .setContentType("text/cql")
                .setData(CQL.formatted(model).getBytes(StandardCharsets.UTF_8));
        bundle.addEntry().setResource(library);
        bundle.addEntry().setResource(measure);
        for (var subject : SUBJECTS) {
            var patient = new Patient().setGender(org.hl7.fhir.r4.model.Enumerations.AdministrativeGender.FEMALE);
            patient.setId(subject);
            bundle.addEntry().setResource(patient);
        }
        for (var encounter : List.of("both-1", "both-2", "encounters-1")) {
            var subject = "Patient/" + encounter.substring(0, encounter.indexOf('-'));
            bundle.addEntry().setResource((Encounter) new Encounter()
                    .setStatus(Encounter.EncounterStatus.FINISHED)
                    .setSubject(new Reference(subject))
                    .setId("Encounter/" + encounter));
        }
        bundle.addEntry().setResource((Procedure) new Procedure()
                .setStatus(Procedure.ProcedureStatus.COMPLETED)
                .setSubject(new Reference("Patient/both"))
                .setId("Procedure/1"));
        var repository = new InMemoryFhirRepository(FHIR_CONTEXT, bundle);
        var service =
                new MeasureService<>(new R4MeasureVersion(), repository, MeasureEvaluationOptions.defaultOptions());
        var measures = List.of(measure);
        var plan = service.plan(measures, null, null, MeasureEvalType.POPULATION);
        return service.open(measures, plan, Engines.forRepository(repository)).first(SUBJECTS);
    }

    private static Measure measure(String basis, String expression) {
        var measure =
                new Measure().setUrl("http://example.com/Measure/Types").addLibrary("http://example.com/Library/Types");
        measure.setId("Measure/Types");
        measure.setScoring(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-scoring", "cohort", null)));
        measure.addExtension(CQFM + "cqfm-populationBasis", new CodeType(basis));
        measure.addGroup()
                .addPopulation()
                .setCode(new CodeableConcept(new Coding(
                        "http://terminology.hl7.org/CodeSystem/measure-population", "initial-population", null)))
                .setCriteria(cql(expression))
                .setId("initial-population");
        return measure;
    }

    private static Expression cql(String expression) {
        return new Expression().setLanguage("text/cql-identifier").setExpression(expression);
    }
}
