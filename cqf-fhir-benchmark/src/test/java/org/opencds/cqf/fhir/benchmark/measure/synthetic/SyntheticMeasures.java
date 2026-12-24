package org.opencds.cqf.fhir.benchmark.measure.synthetic;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Measure.MeasureGroupComponent;
import org.hl7.fhir.r4.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.ValueSet;

/**
 * Measures, CQL libraries and value sets for the synthetic cohort. Two shapes:
 * <ul>
 *   <li>Proportion measures, boolean basis. Each has its own library; all include one shared library
 *       and, like real measure sets, also repeat some of its retrieves directly.</li>
 *   <li>A continuous-variable measure, Encounter basis. Cancelled encounters are excluded, and the
 *       observation function retrieves from the chart for each encounter.</li>
 * </ul>
 */
public final class SyntheticMeasures {

    static final String BASE = "http://example.com/";
    static final String CODE_SYSTEM = BASE + "CodeSystem/synthetic";
    static final String LAB_CODE = "lab-a1c";
    static final String VITAL_CODE = "vital-bp";
    static final String DIABETES_CODE = "dx-diabetes";
    static final String HOSPICE_CODE = "dx-hospice";

    public static final String CONTINUOUS_VARIABLE_ID = "SyntheticContinuousVariable";

    private static final String POPULATION_SYSTEM = "http://terminology.hl7.org/CodeSystem/measure-population";
    private static final String CQFM = "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/";

    private static final String HEADER = """
            using FHIR version '4.0.1'

            include FHIRHelpers version '4.0.1' called FHIRHelpers
            """;

    private static final String VALUE_SETS = """
            valueset "Labs": 'http://example.com/ValueSet/labs'
            valueset "Vitals": 'http://example.com/ValueSet/vitals'
            valueset "Diabetes": 'http://example.com/ValueSet/diabetes'
            valueset "Hospice": 'http://example.com/ValueSet/hospice'

            parameter "Measurement Period" Interval<DateTime>
              default Interval[@2024-01-01T00:00:00.0, @2024-12-31T23:59:59.0]

            context Patient
            """;

    private static final String SHARED_CQL = "library SyntheticShared\n" + HEADER + VALUE_SETS + """

            define "Finished Encounters":
              [Encounter] E
                where E.status = 'finished' and E.period starts during "Measurement Period"

            define "Has Diabetes":
              exists [Condition: "Diabetes"]

            define "In Hospice":
              exists [Condition: "Hospice"]

            define "Labs In Period":
              [Observation: "Labs"] O
                where O.effective as FHIR.dateTime during "Measurement Period"
            """;

    private static final String CONTINUOUS_VARIABLE_CQL =
            "library " + CONTINUOUS_VARIABLE_ID + "\n" + HEADER + VALUE_SETS + """

            define "Initial Population":
              [Encounter] E
                where E.period starts during "Measurement Period"

            define "Measure Population":
              "Initial Population"

            define "Measure Population Exclusion":
              [Encounter] E
                where E.status = 'cancelled'

            define function "Observation Function"(encounter Encounter):
              Count([Observation: "Vitals"] O
                where O.effective as FHIR.dateTime during encounter.period)
            """;

    private SyntheticMeasures() {}

    public static String proportionId(int index) {
        return "SyntheticProportion" + index;
    }

    /** All knowledge artifacts for {@code proportionCount} proportion measures and the CV measure. */
    public static Bundle knowledge(int proportionCount) {
        var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
        List.of(
                        valueSet("labs", LAB_CODE),
                        valueSet("vitals", VITAL_CODE),
                        valueSet("diabetes", DIABETES_CODE),
                        valueSet("hospice", HOSPICE_CODE))
                .forEach(v -> bundle.addEntry().setResource(v));
        bundle.addEntry().setResource(library("SyntheticShared", SHARED_CQL));
        for (int i = 0; i < proportionCount; i++) {
            bundle.addEntry().setResource(library(proportionId(i), proportionCql(i)));
            bundle.addEntry().setResource(proportionMeasure(proportionId(i)));
        }
        bundle.addEntry().setResource(library(CONTINUOUS_VARIABLE_ID, CONTINUOUS_VARIABLE_CQL));
        bundle.addEntry().setResource(continuousVariableMeasure());
        return bundle;
    }

    private static String proportionCql(int index) {
        // The thresholds differ so that the libraries are distinct, as they are in a real measure set
        return "library " + proportionId(index) + "\n" + HEADER + "include SyntheticShared called Shared\n" + VALUE_SETS
                + """

                define "Initial Population":
                  AgeInYearsAt(start of "Measurement Period") >= %1$d

                define "Denominator":
                  "Initial Population" and exists Shared."Finished Encounters"

                define "Denominator Exclusion":
                  Shared."In Hospice"

                define "Vitals During Encounter":
                  [Observation: "Vitals"] O
                    with [Encounter] E
                      such that O.effective as FHIR.dateTime during E.period

                define "Recent Labs":
                  [Observation: "Labs"] O
                    where O.effective as FHIR.dateTime during "Measurement Period"

                define "Numerator":
                  Shared."Has Diabetes"
                    and exists [Condition: "Diabetes"]
                    and Count("Recent Labs") > %2$d
                    and Count(Shared."Labs In Period") > %2$d
                    and Count("Vitals During Encounter") >= %2$d
                """.formatted(18 + index % 5, index % 3);
    }

    private static ValueSet valueSet(String id, String code) {
        var valueSet = new ValueSet();
        valueSet.setId(id);
        valueSet.setUrl(BASE + "ValueSet/" + id);
        valueSet.setStatus(PublicationStatus.ACTIVE);
        valueSet.getExpansion().addContains().setSystem(CODE_SYSTEM).setCode(code);
        return valueSet;
    }

    private static Library library(String name, String cql) {
        var library = new Library();
        library.setId(name);
        library.setUrl(BASE + "Library/" + name);
        library.setName(name);
        library.setStatus(PublicationStatus.ACTIVE);
        library.addContent().setContentType("text/cql").setData(cql.getBytes(StandardCharsets.UTF_8));
        return library;
    }

    private static Measure proportionMeasure(String id) {
        var measure = measure(id, "proportion", "boolean");
        measure.addGroup(group(
                population("initial-population", "Initial Population"),
                population("denominator", "Denominator"),
                population("denominator-exclusion", "Denominator Exclusion"),
                population("numerator", "Numerator")));
        return measure;
    }

    private static Measure continuousVariableMeasure() {
        var measure = measure(CONTINUOUS_VARIABLE_ID, "continuous-variable", "Encounter");
        var observation = population("measure-observation", "Observation Function");
        observation.addExtension(CQFM + "cqfm-criteriaReference", new StringType("measure-population"));
        observation.addExtension(CQFM + "cqfm-aggregateMethod", new CodeType("sum"));
        measure.addGroup(group(
                population("initial-population", "Initial Population"),
                population("measure-population", "Measure Population"),
                population("measure-population-exclusion", "Measure Population Exclusion"),
                observation));
        return measure;
    }

    private static Measure measure(String id, String scoring, String basis) {
        var measure = new Measure();
        measure.setId(id);
        measure.setUrl(BASE + "Measure/" + id);
        measure.setName(id);
        measure.setStatus(PublicationStatus.ACTIVE);
        measure.addLibrary(BASE + "Library/" + id);
        measure.addExtension(CQFM + "cqfm-populationBasis", new CodeType(basis));
        measure.setScoring(new CodeableConcept(
                new Coding("http://terminology.hl7.org/CodeSystem/measure-scoring", scoring, null)));
        return measure;
    }

    private static MeasureGroupComponent group(MeasureGroupPopulationComponent... populations) {
        var group = new MeasureGroupComponent();
        group.setId("group-1");
        group.setPopulation(new ArrayList<>(List.of(populations)));
        return group;
    }

    private static MeasureGroupPopulationComponent population(String code, String expression) {
        var population = new MeasureGroupPopulationComponent();
        population.setId(code);
        population.setCode(new CodeableConcept(new Coding(POPULATION_SYSTEM, code, null)));
        population.setCriteria(
                new Expression().setLanguage("text/cql-identifier").setExpression(expression));
        return population;
    }
}
