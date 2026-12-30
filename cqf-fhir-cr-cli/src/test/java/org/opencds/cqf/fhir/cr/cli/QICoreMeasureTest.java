package org.opencds.cqf.fhir.cr.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ca.uhn.fhir.context.FhirContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.EvaluationSettings;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.SEARCH_FILTER_MODE;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.TERMINOLOGY_FILTER_MODE;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;
import org.opencds.cqf.fhir.utility.repository.ProxyRepository;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;

/** A measure whose CQL uses QICore: cervical cancer screening, with the libraries it includes. */
class QICoreMeasureTest {

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();
    private static final Path CONTENT = Path.of("src/test/resources/qicore");
    private static final String CQFM = "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/";
    private static final List<String> SUBJECTS =
            List.of("Patient/denom-EXM124", "Patient/numer-EXM124", "Patient/example");

    @Test
    void aBooleanBasisCountsPatients() throws IOException {
        var measure = measure("boolean", "Initial Population", "Denominator", "Denominator Exclusion", "Numerator");
        for (var element : List.of("SDE Ethnicity", "SDE Payer", "SDE Race", "SDE Sex")) {
            measure.addSupplementalData()
                    .addUsage(new CodeableConcept(new Coding(
                            "http://terminology.hl7.org/CodeSystem/measure-data-usage", "supplemental-data", null)))
                    .setCriteria(cql(element))
                    .setId(element.replace(' ', '-'));
        }

        var report = evaluate(measure);
        assertEquals(List.of(), errors(report));
        assertEquals(
                Map.of("initial-population", 2, "denominator", 2, "denominator-exclusion", 0, "numerator", 1),
                counts(report));
        assertEquals(0.5, report.measure().groups().get(0).score());
    }

    /** CQL declares these as QICore profiles of an observation and of a procedure. */
    @Test
    void aResourceBasisCountsWhatProfilesAreOf() throws IOException {
        var report = evaluate(measure(
                "Observation",
                "Pap Test with Results",
                "Pap Test with Results",
                "PapTest Within 5 Years",
                "Pap Test Within 3 Years"));
        assertEquals(List.of(), errors(report));
        assertEquals(1, counts(report).get("numerator"));
    }

    private static List<String> errors(ScoredReport<MeasureReport> report) {
        return report.measure().errors().stream().map(EvaluationError::text).toList();
    }

    private static Map<String, Integer> counts(ScoredReport<MeasureReport> report) {
        return report.report().getGroupFirstRep().getPopulation().stream()
                .collect(Collectors.toMap(
                        population -> population.getCode().getCodingFirstRep().getCode(),
                        MeasureReport.MeasureReportGroupPopulationComponent::getCount));
    }

    private static ScoredReport<MeasureReport> evaluate(Measure measure) throws IOException {
        var content = new Bundle().setType(Bundle.BundleType.COLLECTION);
        content.addEntry().setResource(measure);
        try (var files = Files.list(CONTENT.resolve("input/cql"))) {
            for (var file : files.toList()) {
                // Such as Hospice_QICore4-2.0.000.cql
                var name = file.getFileName().toString().replace(".cql", "").split("-");
                var library = new Library().setName(name[0]).setUrl("http://example.com/Library/" + name[0]);
                library.setVersion(name.length > 1 ? name[1] : null).setId(name[0]);
                library.addContent().setContentType("text/cql").setData(Files.readAllBytes(file));
                content.addEntry().setResource(library);
            }
        }
        var data = new IgRepository(FHIR_CONTEXT, CONTENT);
        var repository = new ProxyRepository(data, new InMemoryFhirRepository(FHIR_CONTEXT, content), data);
        // Files can't be searched by value set
        var settings = EvaluationSettings.getDefault();
        settings.getRetrieveSettings()
                .setTerminologyParameterMode(TERMINOLOGY_FILTER_MODE.FILTER_IN_MEMORY)
                .setSearchParameterMode(SEARCH_FILTER_MODE.FILTER_IN_MEMORY);
        var options = new MeasureEvaluationOptions().setEvaluationSettings(settings);
        var service = new MeasureService<>(new R4MeasureVersion(), repository, options);
        var measures = List.of(measure);
        var plan = service.plan(measures, null, null, MeasureEvalType.POPULATION);
        return service.open(measures, plan, Engines.forRepository(repository, settings))
                .first(SUBJECTS);
    }

    private static Measure measure(
            String basis, String initialPopulation, String denominator, String exclusion, String numerator) {
        var measure = new Measure()
                .setUrl("http://example.com/Measure/EXM124")
                .addLibrary("http://example.com/Library/EXM124_QICore4");
        measure.setId("Measure/EXM124");
        measure.setScoring(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-scoring", "proportion", null)));
        measure.addExtension(CQFM + "cqfm-populationBasis", new CodeType(basis));
        var group = measure.addGroup();
        add(group, "initial-population", initialPopulation);
        add(group, "denominator", denominator);
        add(group, "denominator-exclusion", exclusion);
        add(group, "numerator", numerator);
        return measure;
    }

    private static void add(Measure.MeasureGroupComponent group, String code, String expression) {
        group.addPopulation()
                .setCode(new CodeableConcept(
                        new Coding("http://terminology.hl7.org/CodeSystem/measure-population", code, null)))
                .setCriteria(cql(expression))
                .setId(code);
    }

    private static Expression cql(String expression) {
        return new Expression().setLanguage("text/cql-identifier").setExpression(expression);
    }
}
