package org.opencds.cqf.fhir.cr.measure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;

/**
 * Assertions about what the pipeline calculated, before it is written as a report. The R4 and DSTU3
 * test frameworks share them, because a {@link ScoredMeasure} is the same for every FHIR version.
 *
 * @param <P> what {@link #up} returns to
 */
public record SelectedScoredMeasure<P>(ScoredMeasure value, P up) {

    public SelectedGroup<SelectedScoredMeasure<P>> firstGroup() {
        return group(0);
    }

    public SelectedGroup<SelectedScoredMeasure<P>> group(int index) {
        return new SelectedGroup<>(value.groups().get(index), this);
    }

    public SelectedScoredMeasure<P> hasNoErrors() {
        assertEquals(List.of(), value.errors());
        return this;
    }

    public SelectedScoredMeasure<P> hasErrors(int count) {
        assertEquals(count, value.errors().size(), () -> "Errors: " + value.errors());
        return this;
    }

    public SelectedScoredMeasure<P> hasError(String part) {
        assertTrue(
                value.errors().stream().anyMatch(error -> error.text().contains(part)),
                () -> "Expected error: %s, but instead got: %s".formatted(part, value.errors()));
        return this;
    }

    /** That a result is reported as evidence without the measure declaring it. */
    public SelectedScoredMeasure<P> hasUndeclaredEvidence(String expression) {
        assertTrue(
                value.undeclaredEvidence().containsKey(expression),
                () -> "Expected " + expression + " in "
                        + value.undeclaredEvidence().keySet());
        return this;
    }

    public SelectedScoredMeasure<P> hasNoUndeclaredEvidence(String expression) {
        assertFalse(value.undeclaredEvidence().containsKey(expression));
        return this;
    }

    public SelectedScoredMeasure<P> hasNoUndeclaredEvidence() {
        assertEquals(Set.of(), value.undeclaredEvidence().keySet());
        return this;
    }

    public record SelectedGroup<P>(ScoredMeasure.Group value, P up) {

        public SelectedPopulation<SelectedGroup<P>> population(MeasurePopulationType type) {
            var population = value.population(type);
            assertNotNull(population, () -> "No population of type " + type);
            return new SelectedPopulation<>(population, this);
        }

        public SelectedPopulation<SelectedGroup<P>> population(String code) {
            return population(MeasurePopulationType.fromCode(code));
        }

        public SelectedPopulation<SelectedGroup<P>> populationById(String id) {
            var population = value.population(id);
            assertNotNull(population, () -> "No population with id " + id);
            return new SelectedPopulation<>(population, this);
        }

        public SelectedPopulation<SelectedGroup<P>> firstPopulation() {
            return new SelectedPopulation<>(value.populations().get(0), this);
        }

        public SelectedStratifier<SelectedGroup<P>> firstStratifier() {
            return new SelectedStratifier<>(value.stratifiers().get(0), this);
        }

        public SelectedStratifier<SelectedGroup<P>> stratifier(String id) {
            return new SelectedStratifier<>(
                    value.stratifiers().stream()
                            .filter(stratifier -> id.equals(stratifier.def().id()))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("No stratifier with id " + id)),
                    this);
        }

        public SelectedStratifier<SelectedGroup<P>> stratifierById(String id) {
            return stratifier(id);
        }

        public SelectedGroup<P> hasScore(Double expected) {
            assertScore(expected, value.score());
            return this;
        }

        public SelectedGroup<P> hasNullScore() {
            assertNull(value.score());
            return this;
        }
    }

    public record SelectedStratifier<P>(ScoredMeasure.Stratifier value, P up) {

        public SelectedStratifier<P> hasStratumCount(int count) {
            assertEquals(count, value.strata().size());
            return this;
        }

        public SelectedStratum<SelectedStratifier<P>> firstStratum() {
            return new SelectedStratum<>(value.strata().get(0), this);
        }

        public SelectedStratum<SelectedStratifier<P>> stratumByValue(String text) {
            return new SelectedStratum<>(
                    value.strata().stream()
                            .filter(stratum -> texts(stratum).contains(text))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("No stratum with value %s among %s"
                                    .formatted(
                                            text,
                                            value.strata().stream()
                                                    .map(SelectedScoredMeasure::texts)
                                                    .toList()))),
                    this);
        }
    }

    private static Set<String> texts(ScoredMeasure.Stratum stratum) {
        return stratum.values().stream().map(StratumValue::display).collect(Collectors.toSet());
    }

    public record SelectedStratum<P>(ScoredMeasure.Stratum value, P up) {

        public SelectedPopulation<SelectedStratum<P>> population(MeasurePopulationType type) {
            return find(population -> population.def().type() == type, type);
        }

        public SelectedPopulation<SelectedStratum<P>> populationById(String id) {
            return find(population -> id.equals(population.def().id()), id);
        }

        public SelectedPopulation<SelectedStratum<P>> firstPopulation() {
            return new SelectedPopulation<>(value.populations().get(0), this);
        }

        private SelectedPopulation<SelectedStratum<P>> find(
                java.util.function.Predicate<ScoredMeasure.Population> isWanted, Object wanted) {
            return new SelectedPopulation<>(
                    value.populations().stream()
                            .filter(isWanted)
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("No population " + wanted)),
                    this);
        }

        public SelectedStratum<P> hasScore(Double expected) {
            assertScore(expected, value.score());
            return this;
        }

        public SelectedStratum<P> hasNullScore() {
            assertNull(value.score());
            return this;
        }
    }

    /** A population of a group or of a stratum. */
    public record SelectedPopulation<P>(ScoredMeasure.Population value, P up) {

        public SelectedPopulation<P> hasCount(int count) {
            assertEquals(count, value.count(), () -> "Count of " + value.def().id());
            return this;
        }

        /** Only subject lists have subjects. */
        public SelectedPopulation<P> hasSubjects(String... references) {
            assertEquals(Set.of(references), value.subjects());
            return this;
        }

        public SelectedPopulation<P> hasType(MeasurePopulationType type) {
            assertEquals(type, value.def().type());
            return this;
        }

        public SelectedPopulation<P> hasCode(String code) {
            assertEquals(code, value.def().type().toCode());
            return this;
        }

        public SelectedPopulation<P> hasAggregationResult(Double expected) {
            assertScore(expected, value.observationTotal());
            return this;
        }

        public SelectedPopulation<P> hasNoAggregationResult() {
            assertNull(value.observationTotal());
            return this;
        }

        public SelectedPopulation<P> hasAggregateMethod(ContinuousVariableObservationAggregateMethod method) {
            assertEquals(method, value.def().getAggregateMethod());
            return this;
        }

        public SelectedPopulation<P> hasAggregateMethodNA() {
            return hasAggregateMethod(ContinuousVariableObservationAggregateMethod.N_A);
        }

        public SelectedPopulation<P> hasCriteriaReference(String id) {
            assertEquals(id, value.def().getCriteriaReference());
            return this;
        }

        public SelectedPopulation<P> hasNoCriteriaReference() {
            assertNull(value.def().getCriteriaReference());
            return this;
        }

        /** That the result of a declared expression is reported as evidence. */
        public SelectedPopulation<P> hasEvidence(String expression) {
            var definitions = value.def().getSupportingEvidenceDefs();
            for (int i = 0; i < definitions.size(); i++) {
                if (expression.equals(definitions.get(i).getExpression())) {
                    assertNotNull(value.evidence().get(i), () -> "No evidence of " + expression);
                    return this;
                }
            }
            throw new AssertionError("Not declared: " + expression);
        }

        public SelectedPopulation<P> hasNoEvidence() {
            assertTrue(value.evidence().stream().allMatch(Objects::isNull), () -> "Evidence: " + value.evidence());
            return this;
        }
    }

    private static void assertScore(Double expected, Double actual) {
        assertNotNull(actual, () -> "Expected " + expected + " but there is none");
        assertEquals(expected, actual, 0.001);
    }
}
