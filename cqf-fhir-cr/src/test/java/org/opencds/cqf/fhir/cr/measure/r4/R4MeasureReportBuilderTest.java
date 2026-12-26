package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DecimalType;
import org.hl7.fhir.r4.model.Element;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.ListResource;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportStatus;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.opencds.cqf.fhir.cr.measure.common.CodeDef;
import org.opencds.cqf.fhir.cr.measure.common.ConceptDef;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.SdeDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Group;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Sde;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.SdeValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratifier;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratum;

/** That a scored measure is written down as it is. */
class R4MeasureReportBuilderTest {

    private static final CodeDef BOOLEAN = new CodeDef(null, "boolean");
    private static final String PATIENT_JSON = "{\"resourceType\":\"Patient\",\"id\":\"1\",\"gender\":\"female\"}";

    private final Measure measure = new Measure().setUrl("http://example.com/Measure/m");
    private final List<Sde> sdes = new ArrayList<>();
    private final List<EvaluationError> errors = new ArrayList<>();

    private MeasureReport build(MeasureReportType type, Group... groups) {
        var definition = new MeasureDef(
                new IdType("Measure", "m"),
                measure.getUrl(),
                null,
                null,
                Arrays.stream(groups).map(Group::def).toList(),
                sdes.stream().map(Sde::def).toList());
        return new R4MeasureReportBuilder()
                .build(
                        measure,
                        new ScoredMeasure(definition, List.of(groups), sdes, errors, new TreeMap<>()),
                        type,
                        null,
                        type == MeasureReportType.INDIVIDUAL ? "Patient/1" : null);
    }

    private static Population population(
            String id, int count, Double total, ContinuousVariableObservationAggregateMethod method) {
        var definition = new PopulationDef(
                id, null, MeasurePopulationType.MEASUREOBSERVATION, null, BOOLEAN, "of-" + id, method, List.of());
        return new Population(
                definition,
                count,
                count,
                total,
                Set.of("Patient/1"),
                List.of(),
                Set.of("Encounter/used"),
                List.of(),
                null);
    }

    private static Group group(Double score, List<Population> populations, Stratifier... stratifiers) {
        var definition = new GroupDef(
                "group",
                null,
                Arrays.stream(stratifiers).map(Stratifier::def).toList(),
                populations.stream().map(Population::def).toList(),
                MeasureScoring.RATIO,
                false,
                null,
                BOOLEAN);
        return new Group(definition, score, populations, List.of(stratifiers));
    }

    private static CodeableConcept code() {
        return new CodeableConcept().addCoding(new Coding().setCode("measure-observation"));
    }

    @Test
    void groupsStrataAndObservations() {
        var measureGroup = measure.addGroup();
        measureGroup.addPopulation().setCode(code()).setId("numerator");
        measureGroup.addPopulation().setCode(code()).setId("denominator");
        measureGroup.addStratifier().setId("stratifier");
        var stratifier = new Stratifier(
                new StratifierDef(
                        "stratifier",
                        null,
                        null,
                        MeasureStratifierType.VALUE,
                        List.of(new StratifierComponentDef("gender", new ConceptDef(List.of(), "Gender"), "Gender"))),
                List.of(new Stratum(
                        Set.of(new StratumValue(0, "primitive-male", "male")),
                        2.0,
                        List.of(
                                population("numerator", 2, 40.0, ContinuousVariableObservationAggregateMethod.SUM),
                                population(
                                        "denominator", 1, 20.0, ContinuousVariableObservationAggregateMethod.SUM)))));

        var report = build(
                MeasureReportType.SUMMARY,
                group(
                        0.5,
                        List.of(
                                population("numerator", 3, 45.0, ContinuousVariableObservationAggregateMethod.SUM),
                                population("denominator", 4, 90.0, ContinuousVariableObservationAggregateMethod.N_A)),
                        stratifier));

        assertEquals(MeasureReportStatus.COMPLETE, report.getStatus());
        var group = report.getGroupFirstRep();
        assertEquals(new BigDecimal("0.5"), group.getMeasureScore().getValue());
        assertEquals(3, group.getPopulation().get(0).getCount());
        assertObservation(group.getPopulation().get(0), 45.0, "sum", "of-numerator");
        // This says that there is nothing to aggregate
        assertObservation(group.getPopulation().get(1), null, null, "of-denominator");

        var stratum = group.getStratifierFirstRep().getStratumFirstRep();
        assertEquals(new BigDecimal("2.0"), stratum.getMeasureScore().getValue());
        assertEquals("male", stratum.getComponentFirstRep().getValue().getText());
        assertEquals("Gender", stratum.getComponentFirstRep().getCode().getText());
        assertEquals(2, stratum.getPopulation().get(0).getCount());
        assertObservation(stratum.getPopulation().get(0), 40.0, "sum", "of-numerator");
        assertObservation(stratum.getPopulation().get(1), 20.0, "sum", "of-denominator");
        assertFalse(report.hasEvaluatedResource(), "only individual reports have these");
        assertFalse(report.hasContained());
    }

    private static void assertObservation(Element population, Double total, String method, String criteria) {
        var result = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertEquals(
                total,
                result == null
                        ? null
                        : ((DecimalType) result.getValue()).getValue().doubleValue());
        var by = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_AGGREGATE_METHOD_URL);
        assertEquals(method, by == null ? null : ((StringType) by.getValue()).getValue());
        var of = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertEquals(criteria, ((StringType) of.getValue()).getValue());
    }

    @Test
    void noScore() {
        measure.addGroup();
        assertNull(build(MeasureReportType.SUMMARY, group(null, List.of()))
                .getGroupFirstRep()
                .getMeasureScore()
                .getValue());
    }

    @Test
    void subjectListsAreContained() {
        measure.addGroup().addPopulation().setCode(code()).setId("numerator");
        var report = build(MeasureReportType.SUBJECTLIST, group(null, List.of(population("numerator", 1, null, null))));

        var list = (ListResource) report.getContained().get(0);
        assertEquals("Patient/1", list.getEntryFirstRep().getItem().getReference());
        assertEquals(
                "#" + list.getIdElement().getIdPart(),
                report.getGroupFirstRep()
                        .getPopulationFirstRep()
                        .getSubjectResults()
                        .getReference());
    }

    @Test
    void supplementalData() {
        sdes.add(new Sde(
                new SdeDef("data", new ConceptDef(List.of(new CodeDef("system", "data")), null), "Data"),
                List.of(
                        new SdeValue("F", "F", 1, null),
                        new SdeValue("Patient/1", "Patient/1", 1, new SdeResource("Patient/1", PATIENT_JSON)),
                        new SdeValue("Patient/2", "Patient/2", 1, new SdeResource("Patient/2", null))),
                Set.of("Patient/2")));
        var report = build(MeasureReportType.INDIVIDUAL);

        assertEquals("Patient/1", report.getSubject().getReference());
        var observation = report.getContained().stream()
                .filter(Observation.class::isInstance)
                .map(Observation.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals(
                "F", observation.getValueCodeableConcept().getCodingFirstRep().getCode());
        var patients =
                report.getContained().stream().filter(Patient.class::isInstance).toList();
        assertEquals(1, patients.size(), "a resource that was used for the measure is only referred to");
        var references = report.getExtensionsByUrl(MeasureConstants.EXT_SDE_REFERENCE_URL).stream()
                .map(extension -> ((Reference) extension.getValue()).getReference())
                .toList();
        assertEquals(3, references.size());
        assertTrue(references.containsAll(List.of("#1", "Patient/2")), references.toString());
        assertEquals("Patient/2", report.getEvaluatedResource().get(0).getReference());
    }

    @Test
    void everyErrorIsContained() {
        errors.addAll(List.of(
                new EvaluationError(EvaluationError.Stage.CQL, null, "one"),
                new EvaluationError(EvaluationError.Stage.CQL, null, "two")));
        var report = build(MeasureReportType.SUMMARY);
        assertEquals(MeasureReportStatus.ERROR, report.getStatus());
        assertEquals(
                Set.of("one", "two"),
                report.getContained().stream()
                        .map(contained -> ((OperationOutcome) contained)
                                .getIssueFirstRep()
                                .getDiagnostics())
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void groupsHaveToMatchTheMeasure() {
        measure.addGroup();
        var error = assertThrows(InternalErrorException.class, () -> build(MeasureReportType.SUMMARY));
        assertEquals(
                "The Measure has a different number of groups defined than the MeasureDef for Measure: http://example.com/Measure/m",
                error.getMessage());
    }
}
