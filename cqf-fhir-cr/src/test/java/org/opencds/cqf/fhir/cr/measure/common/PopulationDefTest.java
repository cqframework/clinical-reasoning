package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Encounter;
import org.junit.jupiter.api.Test;

class PopulationDefTest {

    private Set<Object> getResourcesDistinctAcrossAllSubjects(PopulationDef popDef) {
        return new HashSetForFhirResourcesAndCqlTypes<>(popDef.getSubjectResources().values().stream()
                .flatMap(Collection::stream)
                .filter(Objects::nonNull)
                .map(CqlExpressionValue::raw)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet()));
    }

    /**
     * Test isBooleanBasis() returns true for boolean basis.
     */
    @Test
    void testIsBooleanBasis_WithBooleanBasis() {
        CodeDef booleanBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "boolean");
        PopulationDef popDef = new PopulationDef(
                "pop-1", null, MeasurePopulationType.INITIALPOPULATION, "InitialPopulation", booleanBasis, null);

        assertTrue(popDef.isBooleanBasis(), "Expected isBooleanBasis() to return true for boolean basis");
        assertEquals(booleanBasis, popDef.getPopulationBasis());
    }

    /**
     * Test isBooleanBasis() returns false for non-boolean basis types.
     */
    @Test
    void testIsBooleanBasis_WithNonBooleanBasis() {
        // Test various non-boolean basis types
        CodeDef encounterBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "Encounter");
        PopulationDef encounterPop = new PopulationDef(
                "pop-1", null, MeasurePopulationType.INITIALPOPULATION, "InitialPopulation", encounterBasis, null);
        assertFalse(encounterPop.isBooleanBasis(), "Expected isBooleanBasis() to return false for Encounter basis");

        CodeDef stringBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "String");
        PopulationDef stringPop =
                new PopulationDef("pop-2", null, MeasurePopulationType.DENOMINATOR, "Denominator", stringBasis, null);
        assertFalse(stringPop.isBooleanBasis(), "Expected isBooleanBasis() to return false for String basis");

        CodeDef dateBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "date");
        PopulationDef datePop =
                new PopulationDef("pop-3", null, MeasurePopulationType.NUMERATOR, "Numerator", dateBasis, null);
        assertFalse(datePop.isBooleanBasis(), "Expected isBooleanBasis() to return false for date basis");
    }

    /**
     * Test getCount() with boolean basis - counts unique subjects.
     */
    @Test
    void testGetCount_BooleanBasis_CountsUniqueSubjects() {
        var expression = "InitialPopulation";
        CodeDef booleanBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "boolean");
        PopulationDef popDef = new PopulationDef(
                "pop-1", null, MeasurePopulationType.INITIALPOPULATION, expression, booleanBasis, null);

        // Add 3 unique subjects
        popDef.addResource("Patient/1", expression, true);
        popDef.addResource("Patient/2", expression, true);
        popDef.addResource("Patient/3", expression, true);

        assertTrue(popDef.isBooleanBasis());
        assertEquals(3, popDef.getCount(), "Boolean basis should count unique subjects");
        assertEquals(3, popDef.getSubjects().size());
    }

    /**
     * Test getCount() with non-boolean basis - counts all resources including duplicates across subjects.
     */
    @Test
    void testGetCount_EncounterBasis_CountsAllResources() {
        var expression = "InitialPopulation";
        CodeDef encounterBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "Encounter");
        PopulationDef popDef = new PopulationDef(
                "pop-1", null, MeasurePopulationType.INITIALPOPULATION, expression, encounterBasis, null);

        // Subject 1 has 2 encounters
        popDef.addResource("Patient/1", expression, new Encounter().setId("Encounter/1"));
        popDef.addResource("Patient/1", expression, new Encounter().setId("Encounter/2"));
        // Subject 2 has 3 encounters
        popDef.addResource("Patient/2", expression, new Encounter().setId("Encounter/3"));
        popDef.addResource("Patient/2", expression, new Encounter().setId("Encounter/4"));
        popDef.addResource("Patient/2", expression, new Encounter().setId("Encounter/5"));

        assertFalse(popDef.isBooleanBasis());
        assertEquals(5, popDef.getCount(), "Encounter basis should count all resources");
        assertEquals(2, popDef.getSubjects().size(), "Should have 2 unique subjects");
    }

    /**
     * Test getCount() with String basis - counts all string resources.
     */
    @Test
    void testGetCount_StringBasis_CountsAllResources() {
        var expression = "Numerator";
        CodeDef stringBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "String");
        PopulationDef popDef =
                new PopulationDef("pop-1", null, MeasurePopulationType.NUMERATOR, expression, stringBasis, null);

        // Add string values for different subjects
        // Even if the same string value appears for different subjects, count all
        popDef.addResource("Patient/1", expression, "value1");
        popDef.addResource("Patient/2", expression, "value2");
        popDef.addResource("Patient/3", expression, "value1"); // Duplicate value but different subject

        assertFalse(popDef.isBooleanBasis());
        assertEquals(3, popDef.getCount(), "String basis should count all resources including duplicates");
        assertEquals(3, popDef.getSubjects().size());
    }

    /**
     * Test getCount() with date basis - counts all date resources.
     */
    @Test
    void testGetCount_DateBasis_CountsAllResources() {
        var expression = "Denominator";
        CodeDef dateBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "date");
        PopulationDef popDef =
                new PopulationDef("pop-1", null, MeasurePopulationType.DENOMINATOR, expression, dateBasis, null);

        // Add date values for subjects
        popDef.addResource("Patient/1", expression, "2024-01-01");
        popDef.addResource("Patient/2", expression, "2024-01-02");
        popDef.addResource("Patient/3", expression, "2024-01-01"); // Duplicate date value

        assertFalse(popDef.isBooleanBasis());
        assertEquals(3, popDef.getCount(), "Date basis should count all resources");
        assertEquals(3, popDef.getSubjects().size());
    }

    /**
     * Test getCount() for MEASUREOBSERVATION type - counts observations.
     */
    @Test
    void testGetCount_MeasureObservation_CountsObservations() {
        var expression = "MeasureObservation";
        CodeDef booleanBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "boolean");
        PopulationDef popDef = new PopulationDef(
                "pop-obs", null, MeasurePopulationType.MEASUREOBSERVATION, expression, booleanBasis, null);

        // Add observation accumulators for subjects, one entry each
        var obs1 = new ObservationAccumulator(List.of(new ObservationEntry("Patient/1", new QuantityDef(10.0))));
        var obs2 = new ObservationAccumulator(List.of(new ObservationEntry("Patient/2", new QuantityDef(20.0))));
        var obs3 = new ObservationAccumulator(List.of(new ObservationEntry("Patient/3", new QuantityDef(30.0))));

        popDef.addResource("Patient/1", expression, obs1);
        popDef.addResource("Patient/2", expression, obs2);
        popDef.addResource("Patient/3", expression, obs3);

        // For MEASUREOBSERVATION, getCount() should count observation entries across accumulators
        assertEquals(3, popDef.getCount(), "MEASUREOBSERVATION should count observation entries");
    }

    /**
     * Test removeExcludedMeasureObservationResource with boolean basis.
     * When all entries are removed from a subject's inner map, that subject should not
     * be counted in getCount().
     */
    @Test
    void testRemoveExcludedMeasureObservationResource_BooleanBasis_RemovesEmptyMaps() {
        var expression = "MeasureObservation";
        CodeDef booleanBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "boolean");
        PopulationDef popDef = new PopulationDef(
                "pop-obs",
                null,
                MeasurePopulationType.MEASUREOBSERVATION,
                expression,
                booleanBasis,
                "measure-population",
                ContinuousVariableObservationAggregateMethod.SUM,
                null);

        // Create observation maps with encounters as keys
        Encounter enc1 = (Encounter) new Encounter().setId("Encounter/1");
        Encounter enc2 = (Encounter) new Encounter().setId("Encounter/2");
        Encounter enc3 = (Encounter) new Encounter().setId("Encounter/3");

        // Add observations for three subjects
        var obsMap1 = new ObservationAccumulator(List.of(new ObservationEntry(enc1, new QuantityDef(100.0))));
        popDef.addResource("Patient/1", expression, obsMap1);

        var obsMap2 = new ObservationAccumulator(List.of(new ObservationEntry(enc2, new QuantityDef(200.0))));
        popDef.addResource("Patient/2", expression, obsMap2);

        var obsMap3 = new ObservationAccumulator(List.of(new ObservationEntry(enc3, new QuantityDef(300.0))));
        popDef.addResource("Patient/3", expression, obsMap3);

        // Initial count should be 3
        assertEquals(3, popDef.getCount(), "Should have 3 observations before removal");
        assertEquals(3, popDef.getSubjects().size(), "Should have 3 subjects");

        // Remove enc1 from Patient/1 - this should empty Patient/1's inner map
        popDef.removeExcludedMeasureObservationResource("Patient/1", enc1);

        // After removal, Patient/1's inner map should be empty and purged
        // Count should now be 2 (only Patient/2 and Patient/3 remain)
        assertEquals(2, popDef.getCount(), "Should have 2 observations after removing Patient/1's only entry");
        assertEquals(2, popDef.getSubjects().size(), "Should have 2 subjects after empty map removal");

        // Patient/1 should no longer be in the subjects
        assertFalse(popDef.getSubjects().contains("Patient/1"), "Patient/1 should not be counted after removal");
        assertTrue(popDef.getSubjects().contains("Patient/2"), "Patient/2 should still be counted");
        assertTrue(popDef.getSubjects().contains("Patient/3"), "Patient/3 should still be counted");
    }

    /**
     * Test removeExcludedMeasureObservationResource with encounter basis and multiple entries.
     * When one entry is removed from a subject's inner map but others remain, the subject
     * should still be counted.
     */
    @Test
    void testRemoveExcludedMeasureObservationResource_EncounterBasis_PartialRemoval() {
        var expression = "MeasureObservation";
        CodeDef encounterBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "Encounter");
        PopulationDef popDef = new PopulationDef(
                "pop-obs",
                null,
                MeasurePopulationType.MEASUREOBSERVATION,
                expression,
                encounterBasis,
                "measure-population",
                ContinuousVariableObservationAggregateMethod.SUM,
                null);

        // Create observation maps with multiple encounters for one subject
        Encounter enc1 = (Encounter) new Encounter().setId("Encounter/1");
        Encounter enc2 = (Encounter) new Encounter().setId("Encounter/2");
        Encounter enc3 = (Encounter) new Encounter().setId("Encounter/3");

        var obsMapSubject1 = new ObservationAccumulator(List.of(
                new ObservationEntry(enc1, new QuantityDef(100.0)),
                new ObservationEntry(enc2, new QuantityDef(200.0))));
        popDef.addResource("Patient/1", expression, obsMapSubject1);

        var obsMapSubject2 = new ObservationAccumulator(List.of(new ObservationEntry(enc3, new QuantityDef(300.0))));
        popDef.addResource("Patient/2", expression, obsMapSubject2);

        // Initial: Patient/1 has 2 entries, Patient/2 has 1 entry = 3 total
        assertEquals(3, popDef.getCount(), "Should have 3 observations before removal");

        // Remove one entry from Patient/1's map (enc1)
        popDef.removeExcludedMeasureObservationResource("Patient/1", enc1);

        // Patient/1's map should still have 1 entry (enc2), so count should be 2
        assertEquals(2, popDef.getCount(), "Should have 2 observations after removing one entry");
        assertEquals(2, popDef.getSubjects().size(), "Should still have 2 subjects");

        // Both subjects should still be present
        assertTrue(popDef.getSubjects().contains("Patient/1"), "Patient/1 should still be counted");
        assertTrue(popDef.getSubjects().contains("Patient/2"), "Patient/2 should still be counted");
    }

    /**
     * Test removeExcludedMeasureObservationResource removes all entries from subject's map.
     * This simulates the scenario where all of a subject's observations are excluded.
     */
    @Test
    void testRemoveExcludedMeasureObservationResource_RemovesAllEntries_SubjectNotCounted() {
        var expression = "MeasureObservation";
        CodeDef encounterBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "Encounter");
        PopulationDef popDef = new PopulationDef(
                "pop-obs",
                null,
                MeasurePopulationType.MEASUREOBSERVATION,
                expression,
                encounterBasis,
                "measure-population",
                ContinuousVariableObservationAggregateMethod.COUNT,
                null);

        Encounter enc1 = (Encounter) new Encounter().setId("Encounter/1");
        Encounter enc2 = (Encounter) new Encounter().setId("Encounter/2");

        // Patient/1 has 2 observations
        var obsMap1 = new ObservationAccumulator(List.of(
                new ObservationEntry(enc1, new QuantityDef(100.0)),
                new ObservationEntry(enc2, new QuantityDef(200.0))));
        popDef.addResource("Patient/1", expression, obsMap1);

        assertEquals(2, popDef.getCount(), "Should have 2 observations initially");
        assertEquals(1, popDef.getSubjects().size(), "Should have 1 subject");

        // Remove first entry
        popDef.removeExcludedMeasureObservationResource("Patient/1", enc1);
        assertEquals(1, popDef.getCount(), "Should have 1 observation after first removal");
        assertEquals(1, popDef.getSubjects().size(), "Should still have 1 subject");

        // Remove second entry - now the inner map should be empty and purged
        popDef.removeExcludedMeasureObservationResource("Patient/1", enc2);
        assertEquals(0, popDef.getCount(), "Should have 0 observations after removing all entries");
        assertEquals(0, popDef.getSubjects().size(), "Should have 0 subjects after empty map removal");

        assertFalse(
                popDef.getSubjects().contains("Patient/1"),
                "Patient/1 should not be counted after all observations removed");
    }

    /**
     * Test getAllSubjectResources() with multiple subjects and resources.
     */
    @Test
    void testGetAllSubjectResources_MultipleSubjectsAndResources() {
        var expression = "InitialPopulation";
        CodeDef encounterBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "Encounter");
        PopulationDef popDef = new PopulationDef(
                "pop-1", null, MeasurePopulationType.INITIALPOPULATION, expression, encounterBasis, null);

        Encounter enc1 = (Encounter) new Encounter().setId("Encounter/1");
        Encounter enc2 = (Encounter) new Encounter().setId("Encounter/2");
        Encounter enc3 = (Encounter) new Encounter().setId("Encounter/3");

        popDef.addResource("Patient/1", expression, enc1);
        popDef.addResource("Patient/1", expression, enc2);
        popDef.addResource("Patient/2", expression, enc3);

        assertEquals(3, popDef.getAllSubjectResources().size(), "Should have 3 total resources");
    }

    /**
     * Test addResource() with same value for different subjects.
     */
    @Test
    void testAddResource_SameValueDifferentSubjects() {
        var expression = "Numerator";
        CodeDef stringBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "String");
        PopulationDef popDef =
                new PopulationDef("pop-1", null, MeasurePopulationType.NUMERATOR, expression, stringBasis, null);

        popDef.addResource("Patient/1", expression, "common-value");
        popDef.addResource("Patient/2", expression, "common-value");

        assertEquals(2, popDef.getSubjects().size(), "Should have 2 subjects");
        assertEquals(
                2,
                popDef.getAllSubjectResources().size(),
                "Should count both occurrences of same value for different subjects");
    }

    /**
     * Test countObservations() with multiple observation maps.
     */
    @Test
    void testCountObservations_WithMultipleMaps() {
        var expression = "MeasureObservation";
        CodeDef encounterBasis = new CodeDef("http://hl7.org/fhir/fhir-types", "Encounter");
        PopulationDef popDef = new PopulationDef(
                "pop-obs",
                null,
                MeasurePopulationType.MEASUREOBSERVATION,
                expression,
                encounterBasis,
                "measure-population",
                ContinuousVariableObservationAggregateMethod.SUM,
                null);

        Encounter enc1 = (Encounter) new Encounter().setId("Encounter/1");
        Encounter enc2 = (Encounter) new Encounter().setId("Encounter/2");
        Encounter enc3 = (Encounter) new Encounter().setId("Encounter/3");

        // Patient/1 has 2 observations
        var obsMap1 = new ObservationAccumulator(List.of(
                new ObservationEntry(enc1, new QuantityDef(100.0)),
                new ObservationEntry(enc2, new QuantityDef(200.0))));
        popDef.addResource("Patient/1", expression, obsMap1);

        // Patient/2 has 1 observation
        var obsMap2 = new ObservationAccumulator(List.of(new ObservationEntry(enc3, new QuantityDef(300.0))));
        popDef.addResource("Patient/2", expression, obsMap2);

        assertEquals(3, popDef.countObservations(), "Should count all observation entries across all maps");
        assertEquals(3, popDef.getCount(), "getCount() should match countObservations() for MEASUREOBSERVATION");
    }
}
