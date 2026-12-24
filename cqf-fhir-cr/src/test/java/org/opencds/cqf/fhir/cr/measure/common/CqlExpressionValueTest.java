package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opencds.cqf.cql.engine.execution.ExpressionResult;
import org.opencds.cqf.cql.engine.fhir.model.FhirModelResolver;
import org.opencds.cqf.cql.engine.fhir.model.R4FhirModelResolver;
import org.opencds.cqf.cql.engine.runtime.Boolean;
import org.opencds.cqf.cql.engine.runtime.String;
import org.opencds.cqf.cql.engine.runtime.Value;

class CqlExpressionValueTest {
    static final FhirModelResolver<?, ?, ?, ?, ?, ?, ?, ?> modelResolver = new R4FhirModelResolver();

    @Test
    void of_nullExpressionResult_returnsEmpty() {
        CqlExpressionValue wrapper = CqlExpressionValue.of(null, null);

        assertTrue(wrapper.isNull());
        assertTrue(wrapper.isEmpty());
        assertSame(CqlExpressionValue.empty(), wrapper);
        assertEquals(Set.of(), wrapper.evaluatedResources());
    }

    @Test
    void of_expressionResult_propagatesValueAndResources() {
        var patient = modelResolver.toCqlValue(new Patient().setId("p1"), false, false);
        assertNotNull(patient);
        Set<Value> resources = new HashSet<>(List.of(patient));
        ExpressionResult result = new ExpressionResult(patient, resources);

        CqlExpressionValue wrapper = CqlExpressionValue.ofRaw(null, result, null);

        assertSame(patient, wrapper.raw());
        assertEquals(resources, wrapper.evaluatedResources());
    }

    @Test
    void of_expressionResultWithNullResources_substitutesEmptySet() {
        ExpressionResult result = new ExpressionResult(new String("v"), null);

        CqlExpressionValue wrapper = CqlExpressionValue.ofRaw(null, result, null);

        assertEquals(Set.of(), wrapper.evaluatedResources());
    }

    @Test
    void ofRaw_acceptsNullResources() {
        CqlExpressionValue wrapper = CqlExpressionValue.ofRaw(null, 42, null);

        assertEquals(42, wrapper.raw());
        assertEquals(Set.of(), wrapper.evaluatedResources());
    }

    // -- predicates --------------------------------------------------------------

    @Test
    void isBooleanAndIsTrue_onlyForBooleanRawValues() {
        assertTrue(CqlExpressionValue.ofRaw(null, true, null).isBoolean());
        assertTrue(CqlExpressionValue.ofRaw(null, true, null).isTrue());
        assertTrue(CqlExpressionValue.ofRaw(null, false, null).isBoolean());
        assertFalse(CqlExpressionValue.ofRaw(null, false, null).isTrue());
        assertFalse(CqlExpressionValue.ofRaw(null, "string", null).isBoolean());
        assertFalse(CqlExpressionValue.ofRaw(null, null, null).isTrue());
    }

    @Test
    void isIterable_trueForCollectionsAndOtherIterables() {
        assertTrue(CqlExpressionValue.ofRaw(null, List.of(1, 2), null).isIterable());
        assertTrue(CqlExpressionValue.ofRaw(null, Set.of(1, 2), null).isIterable());
        assertFalse(CqlExpressionValue.ofRaw(null, "string", null).isIterable());
        assertFalse(CqlExpressionValue.ofRaw(null, null, null).isIterable());
    }

    @ParameterizedTest
    @MethodSource("emptyValues")
    void isEmpty_recognizesNullEmptyIterableEmptyMap(Object raw) {
        assertTrue(CqlExpressionValue.ofRaw(null, raw, null).isEmpty());
    }

    static java.util.stream.Stream<Object> emptyValues() {
        return java.util.stream.Stream.of(null, Collections.emptyList(), Collections.emptySet(), Map.of());
    }

    @Test
    void isEmpty_falseForNonEmptyContainersAndScalars() {
        assertFalse(CqlExpressionValue.ofRaw(null, List.of(1), null).isEmpty());
        assertFalse(CqlExpressionValue.ofRaw(null, Map.of("k", "v"), null).isEmpty());
        assertFalse(CqlExpressionValue.ofRaw(null, "anything", null).isEmpty());
        assertFalse(CqlExpressionValue.ofRaw(null, false, null).isEmpty());
    }

    // -- asBoolean ---------------------------------------------------------------

    @Test
    void asBoolean_presentOnlyForBooleanValues() {
        assertEquals(
                java.util.Optional.of(true),
                CqlExpressionValue.ofRaw(null, new Boolean(true), null).asBoolean());
        assertEquals(
                java.util.Optional.of(false),
                CqlExpressionValue.ofRaw(null, new Boolean(false), null).asBoolean());
        assertEquals(
                java.util.Optional.empty(),
                CqlExpressionValue.ofRaw(null, "not-bool", null).asBoolean());
        assertEquals(
                java.util.Optional.empty(),
                CqlExpressionValue.ofRaw(null, null, null).asBoolean());
    }

    // -- asIterable / asIterableOrNull ------------------------------------------

    @ParameterizedTest
    @MethodSource("asIterableCases")
    void asIterable_normalizesAllShapes(Object raw, List<Object> expected) {
        Iterable<Object> actual = CqlExpressionValue.ofRaw(null, raw, null).asIterable();
        assertEquals(expected, toList(actual));
    }

    static java.util.stream.Stream<Arguments> asIterableCases() {
        Patient patient = new Patient();
        patient.setId("p1");
        Encounter encounter = new Encounter();
        encounter.setId("e1");
        return java.util.stream.Stream.of(
                Arguments.of(null, List.of()),
                Arguments.of(true, List.of(true)),
                Arguments.of(false, List.of(false)),
                Arguments.of(List.of(), List.of()),
                Arguments.of(List.of(patient), List.of(patient)),
                Arguments.of(List.of(patient, encounter), List.of(patient, encounter)),
                Arguments.of("string", List.of("string")),
                Arguments.of(BigDecimal.ONE, List.of(BigDecimal.ONE)),
                Arguments.of(42, List.of(42)),
                Arguments.of(Map.of("k", "v"), List.of(Map.of("k", "v"))));
    }

    @Test
    void asIterable_passesThroughIterableInstance() {
        ArrayList<Object> source = new ArrayList<>(List.of("a", "b"));
        Iterable<Object> result = CqlExpressionValue.ofRaw(null, source, null).asIterable();

        // Same iterable instance is returned (no copying)
        assertSame(source, result);
    }

    @Test
    void asIterableOrNull_preservesNullForTrueNullValue() {
        assertNull(CqlExpressionValue.ofRaw(null, null, null).asIterableOrNull());
    }

    @Test
    void asIterableOrNull_normalizesScalarToSingletonList() {
        Iterable<Object> result = CqlExpressionValue.ofRaw(null, "scalar", null).asIterableOrNull();

        assertNotNull(result);
        assertEquals(List.of("scalar"), toList(result));
    }

    @Test
    void asIterableOrNull_passesThroughIterable() {
        List<Object> source = List.of("a", "b");
        assertSame(source, CqlExpressionValue.ofRaw(null, source, null).asIterableOrNull());
    }

    // -- isMap / asMap -----------------------------------------------------------

    @Test
    void isMap_trueOnlyForMapValues() {
        assertTrue(CqlExpressionValue.ofRaw(null, Map.of("k", "v"), null).isMap());
        assertTrue(CqlExpressionValue.ofRaw(null, Map.of(), null).isMap());
        assertFalse(CqlExpressionValue.ofRaw(null, List.of(), null).isMap());
        assertFalse(CqlExpressionValue.ofRaw(null, "string", null).isMap());
        assertFalse(CqlExpressionValue.ofRaw(null, null, null).isMap());
    }

    @Test
    void asMap_emptyOptionalForNonMapInputs() {
        assertEquals(
                java.util.Optional.empty(),
                CqlExpressionValue.ofRaw(null, null, null).asMap());
        assertEquals(
                java.util.Optional.empty(),
                CqlExpressionValue.ofRaw(null, "scalar", null).asMap());
        assertEquals(
                java.util.Optional.empty(),
                CqlExpressionValue.ofRaw(null, List.of(1, 2), null).asMap());
    }

    @Test
    void asMap_returnsTypedMapForMapInputs() {
        Patient patient = new Patient();
        patient.setId("p1");
        Map<Object, Object> source = new HashMap<>();
        source.put(patient, 42);

        java.util.Optional<Map<Object, Object>> opt =
                CqlExpressionValue.ofRaw(null, source, null).asMap();

        assertTrue(opt.isPresent());
        assertSame(source, opt.get());
        assertEquals(42, opt.get().get(patient));
    }

    @Test
    void asMap_emptyMapInputYieldsEmptyMap() {
        java.util.Optional<Map<Object, Object>> opt =
                CqlExpressionValue.ofRaw(null, Map.of(), null).asMap();

        assertTrue(opt.isPresent());
        assertTrue(opt.get().isEmpty());
    }

    // -- valueAsSet --------------------------------------------------------------

    @Test
    void valueAsSet_nullValueYieldsEmptySet() {
        Set<Object> set = CqlExpressionValue.ofRaw(null, null, null).valueAsSet();

        assertInstanceOf(HashSetForFhirResourcesAndCqlTypes.class, set);
        assertTrue(set.isEmpty());
    }

    @Test
    void valueAsSet_scalarYieldsSingletonSet() {
        Patient patient = new Patient();
        patient.setId("p1");

        Set<Object> set = CqlExpressionValue.ofRaw(null, patient, null).valueAsSet();

        assertInstanceOf(HashSetForFhirResourcesAndCqlTypes.class, set);
        assertEquals(1, set.size());
        assertTrue(set.contains(patient));
    }

    @Test
    void valueAsSet_iterableFlattensIntoSet() {
        Patient p1 = new Patient();
        p1.setId("p1");
        Patient p2 = new Patient();
        p2.setId("p2");

        Set<Object> set = CqlExpressionValue.ofRaw(null, List.of(p1, p2), null).valueAsSet();

        assertInstanceOf(HashSetForFhirResourcesAndCqlTypes.class, set);
        assertEquals(2, set.size());
    }

    // -- nonNullValues -----------------------------------------------------------

    @Test
    void nonNullValues_nullValueYieldsEmptyList() {
        assertEquals(List.of(), CqlExpressionValue.ofRaw(null, null, null).nonNullValues());
    }

    @Test
    void nonNullValues_scalarYieldsSingletonList() {
        assertEquals(List.of("v"), CqlExpressionValue.ofRaw(null, "v", null).nonNullValues());
    }

    @Test
    void nonNullValues_iterableFiltersOutNullElements() {
        ArrayList<Object> source = new ArrayList<>();
        source.add("a");
        source.add(null);
        source.add("b");
        source.add(null);

        assertEquals(
                List.of("a", "b"), CqlExpressionValue.ofRaw(null, source, null).nonNullValues());
    }

    @Test
    void nonNullValues_emptyIterableYieldsEmptyList() {
        assertEquals(List.of(), CqlExpressionValue.ofRaw(null, List.of(), null).nonNullValues());
    }

    // -- evaluatedResources / raw ------------------------------------------------

    @Test
    void evaluatedResources_returnsTheBackingSet() {
        Set<Value> resources = new HashSet<>(List.of(new String("r1"), new String("r2")));
        CqlExpressionValue wrapper = CqlExpressionValue.ofRaw(null, "v", resources);

        assertSame(resources, wrapper.evaluatedResources());
    }

    @Test
    void raw_returnsUnderlyingObject() {
        Map<Object, Object> accumulator = new HashMap<>();
        accumulator.put("k", 1);

        CqlExpressionValue wrapper = CqlExpressionValue.ofRaw(null, accumulator, null);

        assertSame(accumulator, wrapper.raw());
    }

    private static List<Object> toList(Iterable<Object> it) {
        return StreamSupport.stream(it.spliterator(), false).toList();
    }
}
