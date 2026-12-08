package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import org.hl7.fhir.r4.model.Parameters;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureServiceUtils;

/**
 * Phase 2 coverage for composite orchestration: {@link R4CompositeMeasureEvaluator} resolves a
 * composite's components, evaluates each over the composite's subjects, and pairs each component
 * declaration with its summary score. Combining the scores into a single composite score is a later
 * phase; here we assert the per-component results are correct and correctly paired.
 */
class R4CompositeMeasureEvaluatorTest {

    private static final String GROUP = "Group/group-composite-1";
    private static final String COMPONENT_A = "http://example.com/Measure/CompositeComponentA";
    private static final String COMPONENT_B = "http://example.com/Measure/CompositeComponentB";

    private final Measure.Given given = Measure.given().repositoryFor("CompositeComponentEvaluation");
    private final IRepository repository = given.getRepository();
    private final MeasureEvaluationOptions options = MeasureEvaluationOptions.defaultOptions();

    @Test
    void evaluatesAndPairsEachComponentScore() {
        MeasureDef compositeDef = compositeDef("http://example.com/Measure/CompositeWeightedExample");

        var evaluator = new R4CompositeMeasureEvaluator(repository, options);
        var results = evaluator.evaluateComponents(
                compositeDef, GROUP, period("2024-01-01"), period("2024-12-31"), new Parameters());

        assertEquals(2, results.size());

        var a = byCanonical(results, COMPONENT_A);
        assertNotNull(a.score());
        assertEquals(0, a.score().compareTo(new java.math.BigDecimal("0.5")));
        assertEquals(0.4, a.component().weight());
        assertNotNull(a.report());
        assertNotNull(a.componentDef());

        var b = byCanonical(results, COMPONENT_B);
        assertNotNull(b.score());
        assertEquals(0, b.score().compareTo(new java.math.BigDecimal("0.75")));
        assertEquals(0.6, b.component().weight());
    }

    @Test
    void rejectsNonCompositeMeasure() {
        MeasureDef nonComposite = compositeDef(COMPONENT_A);
        var evaluator = new R4CompositeMeasureEvaluator(repository, options);
        assertThrows(
                InvalidRequestException.class,
                () -> evaluator.evaluateComponents(
                        nonComposite, GROUP, period("2024-01-01"), period("2024-12-31"), new Parameters()));
    }

    @Test
    void rejectsUnresolvableComponent() {
        // A composite def whose component canonical does not resolve to any measure in the repository.
        var measure = new org.hl7.fhir.r4.model.Measure();
        measure.setId("CompositeMissingComponent");
        measure.setUrl("http://example.com/Measure/CompositeMissingComponent");
        measure.setCompositeScoring(new org.hl7.fhir.r4.model.CodeableConcept()
                .addCoding(new org.hl7.fhir.r4.model.Coding()
                        .setSystem("http://terminology.hl7.org/CodeSystem/composite-measure-scoring")
                        .setCode("weighted")));
        var group = measure.addGroup();
        var ra = new org.hl7.fhir.r4.model.RelatedArtifact()
                .setType(org.hl7.fhir.r4.model.RelatedArtifact.RelatedArtifactType.COMPOSEDOF)
                .setResource("http://example.com/Measure/DoesNotExist");
        group.addExtension(new org.hl7.fhir.r4.model.Extension(
                "http://hl7.org/fhir/uv/cqm/StructureDefinition/cqm-component", ra));

        var compositeDef = new R4MeasureDefBuilder().build(measure);
        var evaluator = new R4CompositeMeasureEvaluator(repository, options);
        assertThrows(
                InvalidRequestException.class,
                () -> evaluator.evaluateComponents(
                        compositeDef, GROUP, period("2024-01-01"), period("2024-12-31"), new Parameters()));
    }

    private MeasureDef compositeDef(String url) {
        var measure = new R4MeasureServiceUtils(repository).resolveByUrl(url);
        return new R4MeasureDefBuilder().build(measure);
    }

    private static ComponentEvaluation byCanonical(java.util.List<ComponentEvaluation> results, String canonical) {
        Optional<ComponentEvaluation> match = results.stream()
                .filter(r -> canonical.equals(r.component().canonical()))
                .findFirst();
        return match.orElseThrow(() -> new AssertionError("No component evaluation for canonical: " + canonical));
    }

    private static ZonedDateTime period(String date) {
        return LocalDate.parse(date, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay(ZoneId.systemDefault());
    }
}
