package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ca.uhn.fhir.context.FhirContext;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.cql.engine.data.CompositeDataProvider;
import org.opencds.cqf.cql.engine.data.DataProvider;
import org.opencds.cqf.fhir.cql.CqlEngineFactory;
import org.opencds.cqf.fhir.cql.KnowledgeEnvironment;
import org.opencds.cqf.fhir.cql.SubjectDataSource;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan;
import org.opencds.cqf.fhir.cr.measure.common.HapiFhirModel;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvidenceEncoder;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

/**
 * Observation functions are called with the same inputs as the expressions before them. With others,
 * the engine drops what it has cached for the subject, and {@code Now()} is another time.
 */
class FunctionEvaluationInputsTest {

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();
    private static final String CQFM = "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/";
    private static final String CQL = """
            library Inputs
            using FHIR version '4.0.1'
            include FHIRHelpers version '4.0.1' called FHIRHelpers
            context Patient
            define "Encounters": [Encounter] E where exists "Observations"
            define "Observations": [Observation]
            define function "Observe"(encounter Encounter): (year from Now()) + Count("Observations")
            """;

    private final List<String> retrieved = new ArrayList<>();

    @Test
    void functionsUseTheTimeAndTheCachedExpressionsOfTheSubject() {
        var measure = measure();
        var repository = new InMemoryFhirRepository(FHIR_CONTEXT, everything(measure));
        var options = MeasureEvaluationOptions.defaultOptions();
        var settings = options.getEvaluationSettings();
        var knowledge = KnowledgeEnvironment.forRepository(repository, settings);
        var data = SubjectDataSource.forRepository(
                repository, knowledge.getTerminologyProvider(), settings.getRetrieveSettings());
        // Without a cache for retrieves, each is one time that the engine evaluated the expression
        var engine = new CqlEngineFactory(knowledge, data, List.of(this::recorded)).engineFor(null);
        var service = new MeasureService<>(new R4MeasureVersion(), repository, options);
        var planned = service.plan(List.of(measure), null, null);
        var cql = new CqlPlan(planned.measures(), planned.period(), "2001-02-03T00:00:00Z", planned.parameters());

        var observed = new ArrayList<Double>();
        new MeasurePipeline(
                        new HapiFhirModel(FHIR_CONTEXT),
                        new EvaluationPlan(cql, MeasureEvalType.POPULATION, SupportingEvidenceMode.OFF),
                        new R4PopulationBasisValidator(),
                        EvidenceEncoder.NONE)
                .evaluate(
                        MemberResults.evaluatedBy(service.open(cql, engine), List.of("Patient/1")),
                        rows -> rows.measures().get(0).groups().get(0).observations().stream()
                                .map(ObservationRow::observed)
                                .forEach(value -> observed.add(value.value())));

        var evaluations = retrieved.stream().filter("Observation"::equals).count();
        assertAll(
                () -> assertEquals(List.of(2003.0, 2003.0, 2003.0), observed),
                () -> assertEquals(1, evaluations, "evaluations of the shared expression"));
    }

    private DataProvider recorded(DataProvider inner) {
        return new CompositeDataProvider(
                inner, (context, path, value, type, template, codePath, codes, valueSet, date, low, high, range) -> {
                    retrieved.add(type);
                    return inner.retrieve(
                            context, path, value, type, template, codePath, codes, valueSet, date, low, high, range);
                });
    }

    private static Bundle everything(Measure measure) {
        var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
        var library = new Library().setName("Inputs").setUrl("http://example.com/Library/Inputs");
        library.setId("Inputs");
        library.addContent().setContentType("text/cql").setData(CQL.getBytes(StandardCharsets.UTF_8));
        bundle.addEntry().setResource(library);
        bundle.addEntry().setResource(measure);
        bundle.addEntry().setResource((Patient) new Patient().setId("Patient/1"));
        for (int i = 0; i < 3; i++) {
            var encounter = new Encounter().setSubject(new Reference("Patient/1"));
            encounter.setId("Encounter/" + i);
            bundle.addEntry().setResource(encounter);
        }
        for (int i = 0; i < 2; i++) {
            var observation = new Observation().setSubject(new Reference("Patient/1"));
            observation.setId("Observation/" + i);
            bundle.addEntry().setResource(observation);
        }
        return bundle;
    }

    private static Measure measure() {
        var measure = new Measure()
                .setUrl("http://example.com/Measure/Inputs")
                .addLibrary("http://example.com/Library/Inputs");
        measure.setId("Measure/Inputs");
        measure.setScoring(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-scoring", "continuous-variable", null)));
        measure.addExtension(CQFM + "cqfm-populationBasis", new CodeType("Encounter"));
        var group = measure.addGroup();
        group.addPopulation(population("initial-population", "Encounters"));
        group.addPopulation(population("measure-population", "Encounters"));
        var observation = population("measure-observation", "Observe");
        observation.addExtension(CQFM + "cqfm-criteriaReference", new StringType("measure-population"));
        observation.addExtension(CQFM + "cqfm-aggregateMethod", new CodeType("sum"));
        group.addPopulation(observation);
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
