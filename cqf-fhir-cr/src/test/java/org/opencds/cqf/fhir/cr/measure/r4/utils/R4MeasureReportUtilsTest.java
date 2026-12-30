package org.opencds.cqf.fhir.cr.measure.r4.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.EXT_CQFM_AGGREGATE_METHOD_URL;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DecimalType;
import org.hl7.fhir.r4.model.Element;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupComponent;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupPopulationComponent;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants;
import org.opencds.cqf.fhir.cr.measure.core.CodeDef;
import org.opencds.cqf.fhir.cr.measure.core.ConceptDef;
import org.opencds.cqf.fhir.cr.measure.core.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.core.GroupDef;
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.core.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.core.r4.utils.R4MeasureReportUtils;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;

class R4MeasureReportUtilsTest {

    // ========================================
    // Tests for addAggregationResultAndMethod - with Double
    // ========================================

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromDouble_WithValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.AVG, 99.99, "");

        // Assert both extensions are set
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertInstanceOf(DecimalType.class, resultExt.getValue());
        assertEquals(99.99, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertInstanceOf(StringType.class, methodExt.getValue());
        assertEquals("average", ((StringType) methodExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromDouble_WithNullValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.SUM, null, "");

        // Assert neither extension is set when value is null
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when value is null");
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when value is null");
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromDouble_WithZeroValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.COUNT, 0.0, "");

        // Assert both extensions are set
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(
                0.0, ((DecimalType) resultExt.getValue()).getValueAsNumber().doubleValue());

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("count", ((StringType) methodExt.getValue()).getValue());
    }

    // ========================================
    // Tests for addAggregationResultAndMethod - with BigDecimal
    // ========================================

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_WithValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.AVG, 123.456, "");

        // Assert both extensions are set
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertInstanceOf(DecimalType.class, resultExt.getValue());
        assertEquals(123.456, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertInstanceOf(StringType.class, methodExt.getValue());
        assertEquals("average", ((StringType) methodExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_WithNullValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.SUM, null, "");

        // Assert neither extension is set when value is null
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when value is null");
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when value is null");
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_WithZeroValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.COUNT, 0.0, "");

        // Assert both extensions are set
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        // Use compareTo for BigDecimal comparison to ignore scale differences (0 vs 0.0)
        assertEquals(0, BigDecimal.ZERO.compareTo(((DecimalType) resultExt.getValue()).getValue()));

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("count", ((StringType) methodExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_FromBigDecimal_WithNullMethodAndCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(population, null, 50.5, "");

        // Assert method and result extensions are not set when method is null, but criteriaReference is added
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when method is null");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when method is null");

        // criteriaReference should be added even when method is null
        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt, "Criteria reference extension should be added even when method is null");
        assertEquals("", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_WithN_A() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.N_A, 75.25, "");

        // Assert method and result extensions are not set when method is N_A, but criteriaReference is added
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when method is N_A");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when method is N_A");

        // criteriaReference should be added even when method is N_A
        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt, "Criteria reference extension should be added even when method is N_A");
        assertEquals("", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_WithNegativeValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.MIN, -42.75, "");

        // Assert both extensions are set
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(-42.75, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("minimum", ((StringType) methodExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_WithHighPrecisionValue() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.MEDIAN, 3.141592653589793, "");

        // Assert both extensions are set
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        // Note: conversion to double may lose precision
        assertInstanceOf(DecimalType.class, resultExt.getValue());

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("median", ((StringType) methodExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromBigDecimal_UpdatesExistingExtensions() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        // Add initial values
        population.addExtension(EXT_CQFM_AGGREGATE_METHOD_URL, new StringType("sum"));
        population.addExtension(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT, new DecimalType(10.0));

        // Update with new values (pass null for criteriaReference to test only method and result)
        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.MAX, 999.99, null);

        // Assert extensions are updated, not duplicated
        assertEquals(2, population.getExtension().size(), "Should have exactly 2 extensions (not duplicated)");

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(999.99, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("maximum", ((StringType) methodExt.getValue()).getValue());
    }

    // ========================================
    // Tests for addAggregationResultMethodAndCriteriaRef - StratifierGroupPopulationComponent overload
    // ========================================

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_StratumPopulation_WithAllValues() {
        var stratumPopulation = new MeasureReport.StratifierGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                stratumPopulation, ContinuousVariableObservationAggregateMethod.SUM, 42.5, "numerator");

        // Assert aggregation result
        Extension resultExt = stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertInstanceOf(DecimalType.class, resultExt.getValue());
        assertEquals(42.5, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        // Assert aggregate method
        Extension methodExt = stratumPopulation.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertInstanceOf(StringType.class, methodExt.getValue());
        assertEquals("sum", ((StringType) methodExt.getValue()).getValue());

        // Assert criteria reference
        Extension criteriaRefExt = stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("numerator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_StratumPopulation_WithNullAggregationResult() {
        var stratumPopulation = new MeasureReport.StratifierGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                stratumPopulation, ContinuousVariableObservationAggregateMethod.AVG, null, "denominator");

        // No result or method extensions when aggregation result is null
        assertNull(stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT));
        assertNull(stratumPopulation.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL));

        // Criteria reference should still be set
        Extension criteriaRefExt = stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("denominator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_StratumPopulation_WithN_AMethod() {
        var stratumPopulation = new MeasureReport.StratifierGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                stratumPopulation, ContinuousVariableObservationAggregateMethod.N_A, 99.0, "numerator");

        // No result or method extensions when method is N_A
        assertNull(stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT));
        assertNull(stratumPopulation.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL));

        // Criteria reference should still be set
        Extension criteriaRefExt = stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("numerator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_StratumPopulation_UpdatesExistingExtensions() {
        var stratumPopulation = new MeasureReport.StratifierGroupPopulationComponent();

        // Add initial values
        addAggregationResultMethodAndCriteriaRef(
                stratumPopulation, ContinuousVariableObservationAggregateMethod.SUM, 10.0, "numerator");

        // Update with new values
        addAggregationResultMethodAndCriteriaRef(
                stratumPopulation, ContinuousVariableObservationAggregateMethod.AVG, 25.0, "denominator");

        // Assert extensions are updated, not duplicated
        assertEquals(3, stratumPopulation.getExtension().size(), "Should have exactly 3 extensions (not duplicated)");

        Extension resultExt = stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(25.0, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        Extension methodExt = stratumPopulation.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("average", ((StringType) methodExt.getValue()).getValue());

        Extension criteriaRefExt = stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("denominator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_StratumPopulation_NullCriteriaReference() {
        var stratumPopulation = new MeasureReport.StratifierGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                stratumPopulation, ContinuousVariableObservationAggregateMethod.SUM, 50.0, null);

        // Result and method should be set
        assertNotNull(stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT));
        assertNotNull(stratumPopulation.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL));

        // Criteria reference should NOT be set when null
        assertNull(stratumPopulation.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE));
    }

    // ========================================
    // Tests for addAggregationResultAndMethodAndCriteriaReference - with PopulationDef
    // ========================================

    @Test
    void
            testaddAggregationResultAndMethodAndCriteriaReference_FromPopulationDef_WithAggregationResultAndCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();
        Population scored = createPopulation(
                MeasurePopulationType.NUMERATOR,
                null,
                ContinuousVariableObservationAggregateMethod.SUM,
                BigDecimal.valueOf(42.5));

        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(population, scored);

        // Assert both extensions are set
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertInstanceOf(StringType.class, methodExt.getValue());
        assertEquals("sum", ((StringType) methodExt.getValue()).getValue());

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertInstanceOf(DecimalType.class, resultExt.getValue());
        assertEquals(
                42.5, ((DecimalType) resultExt.getValue()).getValueAsNumber().doubleValue());
    }

    @Test
    void testAddAggregationResultAndMethod_FromPopulationDef_WithNullMethodAndCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();
        Population scored = createPopulation(MeasurePopulationType.NUMERATOR, null, null, BigDecimal.valueOf(10.0));

        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(population, scored);

        // Assert neither extension is set when method is null
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when aggregateMethod is null");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when aggregateMethod is null");
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromPopulationDef_WithN_A() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();
        Population scored = createPopulation(
                MeasurePopulationType.NUMERATOR,
                null,
                ContinuousVariableObservationAggregateMethod.N_A,
                BigDecimal.valueOf(10.0));

        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(population, scored);

        // Assert neither extension is set when method is N_A
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when aggregateMethod is N_A");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when aggregateMethod is N_A");
    }

    @Test
    void testAddAggregationResultAndMethod_FromPopulationDef_WithNullResultAndCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();
        Population scored = createPopulation(
                MeasurePopulationType.NUMERATOR, null, ContinuousVariableObservationAggregateMethod.AVG, null);

        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(population, scored);

        // Assert neither extension is set when result is null
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when aggregationResult is null");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when aggregationResult is null");
    }

    // ========================================
    // Tests for addAggregationResultAndMethod - with ContinuousVariableObservationAggregateMethod and Double
    // ========================================

    @Test
    void testAddAggregationResultAndMethod_FromEnum_WithAllAggregationMethodsAndCriteriaReference() {
        // Test multiple aggregate methods in a single test to reduce duplication
        testAggregationMethodAndResult(ContinuousVariableObservationAggregateMethod.MIN, 1.2, "minimum");
        testAggregationMethodAndResult(ContinuousVariableObservationAggregateMethod.MAX, 1.3, "maximum");
        testAggregationMethodAndResult(ContinuousVariableObservationAggregateMethod.MEDIAN, 1.4, "median");
        testAggregationMethodAndResult(ContinuousVariableObservationAggregateMethod.SUM, 1.5, "sum");
    }

    @Test
    void testAddAggregationResultAndMethod_FromEnum_WithNullMethodAndCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(population, null, 1.6, "");

        // Assert method and result extensions are not set when method is null, but criteriaReference is added
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when method is null");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when method is null");

        // criteriaReference should be added even when method is null
        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt, "Criteria reference extension should be added even when method is null");
        assertEquals("", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_AndCriteriaReference_FromEnum_WithN_A() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(population, ContinuousVariableObservationAggregateMethod.N_A, 1.7, "");

        // Assert method and result extensions are not set when method is N_A, but criteriaReference is added
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when method is N_A");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when method is N_A");

        // criteriaReference should be added even when method is N_A
        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt, "Criteria reference extension should be added even when method is N_A");
        assertEquals("", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultAndMethod_FromEnum_WithNullResultAndCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.AVG, null, "");

        // Assert method and result extensions are not set when result is null, but criteriaReference is added
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNull(methodExt, "No method extension should be added when result is null");
        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNull(resultExt, "No result extension should be added when result is null");

        // criteriaReference should be added even when result is null
        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt, "Criteria reference extension should be added even when result is null");
        assertEquals("", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    // ========================================
    // Tests for criteriaReference in addAggregationResultMethodAndCriteriaRef
    // ========================================

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_WithValidCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.SUM, 100.5, "Numerator");

        // Assert all three extensions are set
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("sum", ((StringType) methodExt.getValue()).getValue());

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(
                100.5, ((DecimalType) resultExt.getValue()).getValueAsNumber().doubleValue());

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("Numerator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_WithNullCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.AVG, 50.25, null);

        // Assert method and result extensions are set, but not criteriaReference
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNull(criteriaRefExt, "No criteria reference extension should be added when criteriaReference is null");
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_WithEmptyStringCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.MAX, 75.0, "");

        // Assert method and result extensions are set, and criteriaReference is set to empty string
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_UpdatesExistingCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        // Add initial values
        population.addExtension(EXT_CQFM_AGGREGATE_METHOD_URL, new StringType("sum"));
        population.addExtension(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT, new DecimalType(10.0));
        population.addExtension(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE, new StringType("OldReference"));

        // Update with new values including criteriaReference
        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.AVG, 999.99, "NewReference");

        // Assert extensions are updated, not duplicated
        assertEquals(3, population.getExtension().size(), "Should have exactly 3 extensions (not duplicated)");

        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("average", ((StringType) methodExt.getValue()).getValue());

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(
                999.99, ((DecimalType) resultExt.getValue()).getValueAsNumber().doubleValue());

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("NewReference", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_WithDenominatorReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.MEDIAN, 42.0, "Denominator");

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("Denominator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_FromBigDecimal_WithCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(
                population, ContinuousVariableObservationAggregateMethod.COUNT, 123.456, "Numerator");

        // Assert all three extensions are set
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("count", ((StringType) methodExt.getValue()).getValue());

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("Numerator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_FromPopulationDef_WithCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();
        Population scored = createPopulation(
                MeasurePopulationType.MEASUREOBSERVATION,
                "Numerator",
                ContinuousVariableObservationAggregateMethod.MIN,
                BigDecimal.valueOf(15.5));

        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(population, scored);

        // Assert all three extensions are set
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);
        assertEquals("minimum", ((StringType) methodExt.getValue()).getValue());

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);
        assertEquals(15.5, ((DecimalType) resultExt.getValue()).getValue().doubleValue());

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNotNull(criteriaRefExt);
        assertEquals("Numerator", ((StringType) criteriaRefExt.getValue()).getValue());
    }

    @Test
    void testAddAggregationResultMethodAndCriteriaRef_FromPopulationDef_WithNullCriteriaReference() {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();
        Population scored = createPopulation(
                MeasurePopulationType.MEASUREOBSERVATION,
                null,
                ContinuousVariableObservationAggregateMethod.MAX,
                BigDecimal.valueOf(88.8));

        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(population, scored);

        // Assert method and result extensions are set, but not criteriaReference
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt);

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt);

        Extension criteriaRefExt = population.getExtensionByUrl(MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE);
        assertNull(
                criteriaRefExt,
                "No criteria reference extension should be added when PopulationDef has null criteriaReference");
    }

    /**
     * Helper method to test aggregation method and result together.
     */
    private void testAggregationMethodAndResult(
            ContinuousVariableObservationAggregateMethod method, Double result, String expectedMethodText) {
        MeasureReportGroupPopulationComponent population = new MeasureReportGroupPopulationComponent();

        addAggregationResultMethodAndCriteriaRef(population, method, result, "");

        // Assert both extensions are set
        Extension methodExt = population.getExtensionByUrl(EXT_CQFM_AGGREGATE_METHOD_URL);
        assertNotNull(methodExt, "Method extension should be set for " + expectedMethodText);
        assertInstanceOf(StringType.class, methodExt.getValue());
        assertEquals(expectedMethodText, ((StringType) methodExt.getValue()).getValue());

        Extension resultExt = population.getExtensionByUrl(MeasureConstants.EXT_AGGREGATION_METHOD_RESULT);
        assertNotNull(resultExt, "Result extension should be set for " + expectedMethodText);
        assertInstanceOf(DecimalType.class, resultExt.getValue());
        assertEquals(
                result, ((DecimalType) resultExt.getValue()).getValueAsNumber().doubleValue());
    }

    // ========================================
    // Helper methods
    // ========================================

    /**
     * Helper to create a population for testing with an aggregationResult.
     */
    private Population createPopulation(
            MeasurePopulationType type,
            String criteriaReference,
            ContinuousVariableObservationAggregateMethod aggregateMethod,
            BigDecimal aggregationResult) {
        ConceptDef code = new ConceptDef(List.of(new CodeDef("system", type.toCode())), null);
        CodeDef populationBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "boolean");
        PopulationDef populationDef = new PopulationDef(
                "pop1", code, type, "TestExpression", populationBasis, criteriaReference, aggregateMethod, List.of());

        return new Population(
                populationDef,
                0,
                0,
                aggregationResult == null ? null : aggregationResult.doubleValue(),
                Set.of(),
                List.of(),
                Set.of(),
                List.of(),
                null);
    }

    private void addAggregationResultMethodAndCriteriaRef(
            Element reportPopulation,
            ContinuousVariableObservationAggregateMethod aggregateMethod,
            Number aggregationResult,
            String criteriaReference) {
        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(
                reportPopulation,
                createPopulation(
                        MeasurePopulationType.MEASUREOBSERVATION,
                        criteriaReference,
                        aggregateMethod,
                        aggregationResult == null ? null : new BigDecimal(aggregationResult.toString())));
    }

    // ========================================
    // Tests for addExtensionImprovementNotation
    // ========================================

    @Test
    void testAddExtensionImprovementNotation_WithIncreaseNotation() {
        // Arrange
        MeasureReportGroupComponent reportGroup = new MeasureReportGroupComponent();
        GroupDef groupDef = createGroupDef(true, "increase");

        // Act
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, groupDef);

        // Assert
        Extension extension =
                reportGroup.getExtensionByUrl(MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION);
        assertNotNull(extension, "Improvement notation extension should be added");

        assertInstanceOf(CodeableConcept.class, extension.getValue());
        CodeableConcept codeableConcept = (CodeableConcept) extension.getValue();

        assertEquals(1, codeableConcept.getCoding().size(), "Should have exactly one coding");
        Coding coding = codeableConcept.getCoding().get(0);

        assertEquals(
                MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_SYSTEM,
                coding.getSystem(),
                "System should match");
        assertEquals(
                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_INCREASE,
                coding.getCode(),
                "Code should be 'increase'");
        assertEquals(
                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_INCREASE_DISPLAY,
                coding.getDisplay(),
                "Display should be 'Increase'");
    }

    @Test
    void testAddExtensionImprovementNotation_WithDecreaseNotation() {
        // Arrange
        MeasureReportGroupComponent reportGroup = new MeasureReportGroupComponent();
        GroupDef groupDef = createGroupDef(true, "decrease");

        // Act
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, groupDef);

        // Assert
        Extension extension =
                reportGroup.getExtensionByUrl(MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION);
        assertNotNull(extension, "Improvement notation extension should be added");

        assertInstanceOf(CodeableConcept.class, extension.getValue());
        CodeableConcept codeableConcept = (CodeableConcept) extension.getValue();

        assertEquals(1, codeableConcept.getCoding().size(), "Should have exactly one coding");
        Coding coding = codeableConcept.getCoding().get(0);

        assertEquals(
                MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_SYSTEM,
                coding.getSystem(),
                "System should match");
        assertEquals(
                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_DECREASE,
                coding.getCode(),
                "Code should be 'decrease'");
        assertEquals(
                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_DECREASE_DISPLAY,
                coding.getDisplay(),
                "Display should be 'Decrease'");
    }

    @Test
    void testAddExtensionImprovementNotation_WithGroupNotationFalse_DoesNotAddExtension() {
        // Arrange
        MeasureReportGroupComponent reportGroup = new MeasureReportGroupComponent();
        GroupDef groupDef = createGroupDef(false, "increase");

        // Act
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, groupDef);

        // Assert
        Extension extension =
                reportGroup.getExtensionByUrl(MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION);
        assertNull(extension, "No extension should be added when isGroupImprovementNotation is false");
        assertTrue(reportGroup.getExtension().isEmpty(), "Report group should have no extensions");
    }

    @Test
    void testAddExtensionImprovementNotation_WithExistingExtensions_AddsNewExtension() {
        // Arrange
        MeasureReportGroupComponent reportGroup = new MeasureReportGroupComponent();
        reportGroup.addExtension("http://example.com/some-other-extension", new StringType("some value"));

        GroupDef groupDef = createGroupDef(true, "increase");

        // Act
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, groupDef);

        // Assert
        assertEquals(2, reportGroup.getExtension().size(), "Should have 2 extensions");

        Extension improvementExtension =
                reportGroup.getExtensionByUrl(MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION);
        assertNotNull(improvementExtension, "Improvement notation extension should be added");
    }

    @Test
    void testAddExtensionImprovementNotation_CalledMultipleTimes_UpdatesExtension() {
        // Arrange
        MeasureReportGroupComponent reportGroup = new MeasureReportGroupComponent();
        GroupDef groupDefIncrease = createGroupDef(true, "increase");
        GroupDef groupDefDecrease = createGroupDef(true, "decrease");

        // Act - First call with increase
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, groupDefIncrease);

        Extension firstExtension =
                reportGroup.getExtensionByUrl(MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION);
        assertNotNull(firstExtension);
        CodeableConcept firstConcept = (CodeableConcept) firstExtension.getValue();
        assertEquals(
                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_INCREASE,
                firstConcept.getCodingFirstRep().getCode());

        // Act - Second call with decrease
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, groupDefDecrease);

        // Assert - Should have 2 extensions (one from each call)
        List<Extension> extensions =
                reportGroup.getExtensionsByUrl(MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION);
        assertEquals(2, extensions.size(), "Should have 2 improvement notation extensions after calling twice");

        // Verify the second extension has decrease
        Extension secondExtension = extensions.get(1);
        CodeableConcept secondConcept = (CodeableConcept) secondExtension.getValue();
        assertEquals(
                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_DECREASE,
                secondConcept.getCodingFirstRep().getCode());
    }

    /**
     * Helper to create a GroupDef for testing improvement notation.
     */
    private GroupDef createGroupDef(boolean isGroupImprovementNotation, String improvementNotationCode) {
        CodeDef populationBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "boolean");
        CodeDef improvementNotation = improvementNotationCode != null
                ? new CodeDef(
                        "http://terminology.hl7.org/CodeSystem/measure-improvement-notation", improvementNotationCode)
                : null;

        return new GroupDef(
                "group-1",
                new ConceptDef(List.of(), "Test Group"),
                List.of(),
                List.of(),
                MeasureScoring.PROPORTION,
                isGroupImprovementNotation,
                improvementNotation,
                populationBasis);
    }
}
