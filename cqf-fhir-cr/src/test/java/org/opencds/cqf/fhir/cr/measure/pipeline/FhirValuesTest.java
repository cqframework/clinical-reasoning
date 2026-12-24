package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import ca.uhn.fhir.context.FhirContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;
import org.hl7.fhir.r4.model.ExplanationOfBenefit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opencds.cqf.cql.engine.fhir.model.Dstu3FhirModelResolver;
import org.opencds.cqf.cql.engine.fhir.model.R4FhirModelResolver;
import org.opencds.cqf.cql.engine.runtime.Code;
import org.opencds.cqf.fhir.cr.measure.common.FhirModel;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;

class FhirValuesTest {

    private static FhirModel model(FhirContext context) {
        return new FhirModel() {
            @Override
            public FhirContext context() {
                return context;
            }

            @Override
            public boolean hasPopulationBasis() {
                return true;
            }

            @Override
            public String encodeEvidence(SupportingEvidenceDef evidence, Object result) {
                return null;
            }
        };
    }

    private static final FhirValues R4 = new FhirValues(model(FhirContext.forR4Cached()));
    private static final FhirValues DSTU3 = new FhirValues(model(FhirContext.forDstu3Cached()));
    private static final FhirValues R5 = new FhirValues(model(FhirContext.forR5Cached()));

    static Stream<Arguments> values() {
        var dstu3Patient = new org.hl7.fhir.dstu3.model.Patient();
        dstu3Patient.setId("Patient/123/_history/2");
        var r4Patient = new org.hl7.fhir.r4.model.Patient();
        r4Patient.setId("Patient/123/_history/2");
        var r5Patient = new org.hl7.fhir.r5.model.Patient();
        r5Patient.setId("Patient/123/_history/2");
        var dstu3Coding = new org.hl7.fhir.dstu3.model.Coding().setCode("A").setDisplay("Alpha");
        var r4Coding = new org.hl7.fhir.r4.model.Coding().setCode("A").setDisplay("Alpha");
        var r5Coding = new org.hl7.fhir.r5.model.Coding().setCode("A").setDisplay("Alpha");
        return Stream.of(
                Arguments.of(DSTU3, dstu3Coding, "coding-A", "A"),
                Arguments.of(R4, r4Coding, "coding-A", "A"),
                Arguments.of(R5, r5Coding, "coding-A", "A"),
                Arguments.of(
                        DSTU3,
                        new org.hl7.fhir.dstu3.model.CodeableConcept().addCoding(dstu3Coding),
                        "codeable-concept-A",
                        "A"),
                Arguments.of(
                        R4, new org.hl7.fhir.r4.model.CodeableConcept().addCoding(r4Coding), "codeable-concept-A", "A"),
                Arguments.of(
                        R5, new org.hl7.fhir.r5.model.CodeableConcept().addCoding(r5Coding), "codeable-concept-A", "A"),
                Arguments.of(DSTU3, new org.hl7.fhir.dstu3.model.Identifier().setValue("ID"), "ID", "ID"),
                Arguments.of(R4, new org.hl7.fhir.r4.model.Identifier().setValue("ID"), "ID", "ID"),
                Arguments.of(R5, new org.hl7.fhir.r5.model.Identifier().setValue("ID"), "ID", "ID"),
                Arguments.of(DSTU3, dstu3Patient, "Patient/123", "Patient/123"),
                Arguments.of(R4, r4Patient, "Patient/123", "Patient/123"),
                Arguments.of(R5, r5Patient, "Patient/123", "Patient/123"),
                Arguments.of(R4, new org.hl7.fhir.r4.model.IntegerType(42), "primitive-42", "42"),
                Arguments.of(R4, new org.hl7.fhir.r4.model.BooleanType(true), "primitive-true", "true"),
                Arguments.of(R4, new Code().withCode("C").withDisplay("Display"), "code-C", "C"),
                Arguments.of(R4, MeasureScoring.RATIO, "enum-RATIO", "RATIO"),
                Arguments.of(R4, null, "null", "null"),
                Arguments.of(R4, List.of(), "empty", "empty"),
                Arguments.of(R4, "text", "text", "text"),
                Arguments.of(R4, new org.opencds.cqf.cql.engine.runtime.String("text"), "text", "text"),
                Arguments.of(R4, new org.opencds.cqf.cql.engine.runtime.Integer(42), "42", "42"));
    }

    @ParameterizedTest
    @MethodSource("values")
    void valuesHaveAKeyAndText(FhirValues values, Object value, String key, String text) {
        var described = values.describe(value);
        assertEquals(key, described.key());
        assertEquals(text, described.text());
    }

    @Test
    void listsShowTheirFirstValues() {
        assertEquals("1,2,3,4,5", R4.describe(List.of(1, 2, 3, 4, 5, 6)).text());
        assertEquals(
                "a,b",
                R4.describe(List.of(
                                new org.opencds.cqf.cql.engine.runtime.String("a"),
                                new org.opencds.cqf.cql.engine.runtime.String("b")))
                        .text());
    }

    /** CQL has its own representation of FHIR values, which has to become that of the right version. */
    @Test
    void cqlValuesBecomeThoseOfTheFhirVersion() {
        var dstu3 = new org.hl7.fhir.dstu3.model.Patient();
        dstu3.setId("Patient/3");
        var r4 = new org.hl7.fhir.r4.model.Patient();
        r4.setId("Patient/4");

        var fromDstu3 = DSTU3.describe(new Dstu3FhirModelResolver().toCqlValue(dstu3, false, false));
        assertInstanceOf(org.hl7.fhir.dstu3.model.Patient.class, fromDstu3.resource());
        assertEquals("Patient/3", fromDstu3.key());
        var fromR4 = R4.describe(new R4FhirModelResolver().toCqlValue(r4, false, false));
        assertInstanceOf(org.hl7.fhir.r4.model.Patient.class, fromR4.resource());
        assertEquals("Patient/4", fromR4.key());
    }

    /** The adjudication is a backbone element within a backbone element. */
    @Test
    void nestedBackboneElementsAreConverted() {
        var benefit = new ExplanationOfBenefit();
        benefit.setId("ExplanationOfBenefit/1");
        benefit.addItem().setSequence(1).addAdjudication().getAmount().setValue(new BigDecimal("100.00"));

        var converted = (ExplanationOfBenefit) R4.describe(new R4FhirModelResolver().toCqlValue(benefit, false, false))
                .resource();
        var item = converted.getItemFirstRep();
        assertEquals(1, item.getSequence());
        assertEquals(
                0,
                new BigDecimal("100.00")
                        .compareTo(item.getAdjudicationFirstRep().getAmount().getValue()));
    }

    @Test
    void itemsAreCountedByReferenceOrText() {
        var patient = new org.hl7.fhir.r4.model.Patient();
        patient.setId("Patient/123/_history/2");
        assertEquals("Patient/123", R4.itemKey(patient));
        assertEquals("Patient/123", R4.itemKey(new R4FhirModelResolver().toCqlValue(patient, false, false)));
        assertEquals("2024-01-01", R4.itemKey("2024-01-01"));
        assertNull(R4.itemKey(null));
    }
}
