package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.xml.namespace.QName;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.ExplanationOfBenefit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opencds.cqf.cql.engine.fhir.model.Dstu3FhirModelResolver;
import org.opencds.cqf.cql.engine.fhir.model.FhirModelResolver;
import org.opencds.cqf.cql.engine.fhir.model.R4FhirModelResolver;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.cql.engine.runtime.Code;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.common.BaseHapiFhirModel;
import org.opencds.cqf.fhir.cr.measure.common.CqlValueSet;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;

/**
 * The pipeline reads FHIR values as CQL evaluation makes them, without a FHIR library, and its own
 * tests write such values by hand. This is where both are held against the values that really come
 * from FHIR resources, for each version.
 */
class FhirValuesContractTest {

    /** A FHIR version: how CQL evaluation gets its values, and how the pipeline reads them. */
    private record Version(FhirContext context, FhirModelResolver<?, ?, ?, ?, ?, ?, ?, ?> resolver, FhirValues values) {

        Version(FhirContext context, FhirModelResolver<?, ?, ?, ?, ?, ?, ?, ?> resolver) {
            this(context, resolver, new FhirValues(model(context)));
        }

        Value cql(IBase value) {
            return resolver.toCqlValue(value, false, false);
        }

        @Override
        public String toString() {
            return context.getVersion().getVersion().name();
        }
    }

    /** The rules of the versions make no difference here. */
    private static BaseHapiFhirModel model(FhirContext context) {
        return new BaseHapiFhirModel(context) {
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

    private static final Version DSTU3 = new Version(FhirContext.forDstu3Cached(), new Dstu3FhirModelResolver());
    private static final Version R4 = new Version(FhirContext.forR4Cached(), new R4FhirModelResolver());

    static Stream<Arguments> values() {
        var dstu3Patient = new org.hl7.fhir.dstu3.model.Patient();
        dstu3Patient.setId("Patient/123/_history/2");
        var r4Patient = new org.hl7.fhir.r4.model.Patient();
        r4Patient.setId("Patient/123/_history/2");
        var dstu3Coding = new org.hl7.fhir.dstu3.model.Coding().setCode("A").setDisplay("Alpha");
        var r4Coding = new org.hl7.fhir.r4.model.Coding().setCode("A").setDisplay("Alpha");
        var dstu3Concept = new org.hl7.fhir.dstu3.model.CodeableConcept().addCoding(dstu3Coding);
        var r4Concept = new org.hl7.fhir.r4.model.CodeableConcept().addCoding(r4Coding);
        var dstu3Gender = new org.hl7.fhir.dstu3.model.Patient()
                .setGender(org.hl7.fhir.dstu3.model.Enumerations.AdministrativeGender.FEMALE)
                .getGenderElement();
        var r4Gender = new org.hl7.fhir.r4.model.Patient()
                .setGender(org.hl7.fhir.r4.model.Enumerations.AdministrativeGender.FEMALE)
                .getGenderElement();
        return Stream.of(
                Arguments.of(DSTU3, dstu3Coding, "coding-A", "A"),
                Arguments.of(R4, r4Coding, "coding-A", "A"),
                Arguments.of(DSTU3, dstu3Concept, "codeable-concept-A", "A"),
                Arguments.of(R4, r4Concept, "codeable-concept-A", "A"),
                Arguments.of(DSTU3, new org.hl7.fhir.dstu3.model.Identifier().setValue("ID"), "ID", "ID"),
                Arguments.of(R4, new org.hl7.fhir.r4.model.Identifier().setValue("ID"), "ID", "ID"),
                Arguments.of(DSTU3, dstu3Patient, "Patient/123", "Patient/123"),
                Arguments.of(R4, r4Patient, "Patient/123", "Patient/123"),
                Arguments.of(DSTU3, dstu3Gender, "primitive-female", "female"),
                Arguments.of(R4, r4Gender, "primitive-female", "female"),
                Arguments.of(DSTU3, new org.hl7.fhir.dstu3.model.IntegerType(42), "primitive-42", "42"),
                Arguments.of(R4, new org.hl7.fhir.r4.model.IntegerType(42), "primitive-42", "42"),
                Arguments.of(R4, new org.hl7.fhir.r4.model.BooleanType(true), "primitive-true", "true"));
    }

    @ParameterizedTest
    @MethodSource("values")
    void fhirValuesHaveAKeyAndText(Version version, IBase value, String key, String text) {
        var described = version.values().describe(version.cql(value));
        assertEquals(key, described.getKey());
        assertEquals(text, described.getText());
    }

    /** What stratifiers can return besides codes and primitives. Equal values are in one stratum. */
    @Test
    void elementsAreGroupedByContentAndShownShort() {
        var low = new org.hl7.fhir.r4.model.Quantity()
                .setValue(new BigDecimal("5.0"))
                .setUnit("mg");
        var high = new org.hl7.fhir.r4.model.Quantity().setValue(10).setCode("mg");
        assertElement("5.0 mg", low, low.copy());
        assertElement("10 mg", high, high.copy());
        assertElement(
                "5.0 mg - 10 mg",
                new org.hl7.fhir.r4.model.Range().setLow(low).setHigh(high),
                new org.hl7.fhir.r4.model.Range().setLow(low).setHigh(high));
        assertElement(
                "Location/1",
                new org.hl7.fhir.r4.model.Reference("Location/1"),
                new org.hl7.fhir.r4.model.Reference("Location/1"));

        var otherSystem = low.copy().setSystem("http://example.com");
        assertNotEquals(
                R4.values().describe(R4.cql(low)).getKey(),
                R4.values().describe(R4.cql(otherSystem)).getKey());
    }

    private static void assertElement(String text, IBase value, IBase equal) {
        var described = R4.values().describe(R4.cql(value));
        assertEquals(text, described.getText());
        assertEquals(described.getKey(), R4.values().describe(R4.cql(equal)).getKey());
    }

    static Stream<Arguments> cqlValues() {
        return Stream.of(
                Arguments.of(null, "null", "null"),
                Arguments.of(new org.opencds.cqf.cql.engine.runtime.List(List.of()), "empty", "empty"),
                Arguments.of(new org.opencds.cqf.cql.engine.runtime.String("text"), "text", "text"),
                Arguments.of(new org.opencds.cqf.cql.engine.runtime.Integer(42), "42", "42"),
                Arguments.of(new Code().withCode("C").withDisplay("Display"), "code-C", "C"));
    }

    @ParameterizedTest
    @MethodSource("cqlValues")
    void cqlValuesHaveAKeyAndText(Value value, String key, String text) {
        var described = R4.values().describe(value);
        assertEquals(key, described.getKey());
        assertEquals(text, described.getText());
    }

    @Test
    void listsShowTheirFirstValues() {
        var numbers = Stream.of(1, 2, 3, 4, 5, 6)
                .map(org.opencds.cqf.cql.engine.runtime.Integer::new)
                .toList();
        assertEquals("1,2,3,4,5", R4.values().describe(numbers).getText());
    }

    /** The text of primitives has always been what HAPI makes of the CQL value, in reports too. */
    @ParameterizedTest
    @MethodSource("primitives")
    void primitivesAreWrittenAsHapiDoes(Version version, IPrimitiveType<?> primitive) {
        var value = version.cql(primitive);
        var hapi = (IPrimitiveType<?>)
                Engines.getCqlFhirParametersConverter(version.context()).toFhirValue(value);
        assertEquals(hapi.getValueAsString(), version.values().describe(value).getText());
    }

    static Stream<Arguments> primitives() {
        var dates = List.of("2024", "2024-02", "2024-02-09");
        var dateTimes = List.of(
                "2024",
                "2024-02",
                "2024-02-09",
                "2024-02-09T01:02:03Z",
                "2024-02-09T01:02:03+00:00",
                "2024-02-09T01:02:03-07:00",
                "2024-02-09T01:02:03.004+05:30",
                "2024-02-09T01:02:03.120Z");
        var decimals = List.of("1", "1.0", "1.50", "0.000001", "-12.5", "1000000", "12345678.12345678");
        return Stream.of(
                        dates.stream()
                                .flatMap(text -> Stream.of(
                                        Arguments.of(DSTU3, new org.hl7.fhir.dstu3.model.DateType(text)),
                                        Arguments.of(R4, new org.hl7.fhir.r4.model.DateType(text)))),
                        dateTimes.stream()
                                .flatMap(text -> Stream.of(
                                        Arguments.of(DSTU3, new org.hl7.fhir.dstu3.model.DateTimeType(text)),
                                        Arguments.of(R4, new org.hl7.fhir.r4.model.DateTimeType(text)))),
                        decimals.stream()
                                .flatMap(text -> Stream.of(
                                        Arguments.of(DSTU3, new org.hl7.fhir.dstu3.model.DecimalType(text)),
                                        Arguments.of(R4, new org.hl7.fhir.r4.model.DecimalType(text)))),
                        Stream.of(
                                Arguments.of(R4, new org.hl7.fhir.r4.model.InstantType("2024-02-09T01:02:03.004Z")),
                                Arguments.of(R4, new org.hl7.fhir.r4.model.TimeType("01:02:03")),
                                Arguments.of(R4, new org.hl7.fhir.r4.model.UriType("http://example.com")),
                                Arguments.of(R4, new org.hl7.fhir.r4.model.PositiveIntType(3)),
                                Arguments.of(R4, new org.hl7.fhir.r4.model.StringType("it's \"text\""))))
                .flatMap(arguments -> arguments);
    }

    /**
     * HAPI writes such small numbers differently for each version, 1E-8 for R4, and shifts dates of
     * before 1582 by the days between the Julian and Gregorian calendars.
     */
    @Test
    void extremeValuesAreWrittenAsTheyWereRead() {
        for (var version : List.of(DSTU3, R4)) {
            assertEquals("0.00000001", text(version, "decimal", "0.00000001"));
            assertEquals("0987-02-09", text(version, "date", "0987-02-09"));
        }
    }

    private static String text(Version version, String type, String text) {
        var primitive =
                (IPrimitiveType<?>) version.context().getElementDefinition(type).newInstance();
        primitive.setValueAsString(text);
        return version.values().describe(version.cql(primitive)).getText();
    }

    /**
     * The shape in which the pipeline's own tests write values: elements by name, primitives as
     * instances with a value, and lists as CQL lists.
     */
    @Test
    void instancesHaveTheShapeThatTestsWriteByHand() {
        var encounter = new org.hl7.fhir.r4.model.Encounter();
        encounter.setId("Encounter/1/_history/2");
        encounter.addType().addCoding().setCode("A");

        var instance = assertInstanceOf(ClassInstance.class, R4.cql(encounter));
        assertEquals(fhirType("Encounter"), instance.getType());
        assertPrimitive("1", instance.getElements().get("id"));
        var types = assertInstanceOf(
                org.opencds.cqf.cql.engine.runtime.List.class,
                instance.getElements().get("type"));
        var concept = assertInstanceOf(ClassInstance.class, types.iterator().next());
        assertEquals(fhirType("CodeableConcept"), concept.getType());
        var codings = assertInstanceOf(
                org.opencds.cqf.cql.engine.runtime.List.class,
                concept.getElements().get("coding"));
        var coding = assertInstanceOf(ClassInstance.class, codings.iterator().next());
        assertPrimitive("A", coding.getElements().get("code"));
    }

    private static QName fhirType(String name) {
        return new QName("http://hl7.org/fhir", name);
    }

    private static void assertPrimitive(String expected, Value value) {
        var primitive = assertInstanceOf(ClassInstance.class, value);
        assertEquals(
                new org.opencds.cqf.cql.engine.runtime.String(expected),
                primitive.getElements().get("value"));
        assertTrue(
                List.of("id", "extension", "value")
                        .containsAll(primitive.getElements().keySet()),
                primitive.getElements().keySet().toString());
    }

    /** The core has its own list of resource types, which it needs to tell equal resources. */
    @Test
    void resourcesOfAnyTypeAreIdentifiedByTheirId() {
        for (var version : List.of(DSTU3, R4)) {
            var types = version.context().getResourceTypes();
            assertTrue(types.size() > 100, version + " has only " + types);
            for (var type : types) {
                var set = new CqlValueSet<Value>();
                assertTrue(set.add(instance(type, "a")));
                assertFalse(set.add(instance(type, "b")), version + " " + type);
            }
        }
        var elements = new CqlValueSet<Value>();
        assertTrue(elements.add(instance("ContactPoint", "a")));
        assertTrue(elements.add(instance("ContactPoint", "b")));
    }

    private static ClassInstance instance(String type, String content) {
        var id = new ClassInstance(fhirType("id"), Map.of("value", new org.opencds.cqf.cql.engine.runtime.String("1")));
        return new ClassInstance(
                fhirType(type), Map.of("id", id, "content", new org.opencds.cqf.cql.engine.runtime.String(content)));
    }

    @Test
    void resourcesAreWrittenInTheirVersion() {
        var dstu3 = new org.hl7.fhir.dstu3.model.Patient();
        dstu3.setId("Patient/3");
        assertEquals("{\"resourceType\":\"Patient\",\"id\":\"3\"}", json(DSTU3, dstu3));
        assertNull(DSTU3.values()
                .describe(DSTU3.cql(new org.hl7.fhir.dstu3.model.Coding()))
                .getResource());
    }

    /** The adjudication is a backbone element within a backbone element. */
    @Test
    void nestedBackboneElementsAreWritten() {
        var benefit = new ExplanationOfBenefit();
        benefit.setId("ExplanationOfBenefit/1");
        benefit.addItem().setSequence(1).addAdjudication().getAmount().setValue(new BigDecimal("100.00"));

        var written = R4.context().newJsonParser().parseResource(ExplanationOfBenefit.class, json(R4, benefit));
        var item = written.getItemFirstRep();
        assertEquals(1, item.getSequence());
        assertEquals(
                0,
                new BigDecimal("100.00")
                        .compareTo(item.getAdjudicationFirstRep().getAmount().getValue()));
    }

    private static String json(Version version, IBase resource) {
        var described = version.values().describe(version.cql(resource)).getResource();
        assertNotNull(described);
        return model(version.context()).toJson(described);
    }
}
