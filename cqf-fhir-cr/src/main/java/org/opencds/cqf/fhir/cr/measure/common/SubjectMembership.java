package org.opencds.cqf.fhir.cr.measure.common;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Which items of each of a group's populations one subject contributes, after the scoring set rules
 * (denominator within initial population, numerator within denominator, and so on).
 * <p>
 * Classifying reads only this subject's CQL results and changes nothing else, so its cost does not
 * depend on the size of the cohort, and it can run during CQL evaluation to decide which items the
 * observation functions are needed for.
 */
final class SubjectMembership {

    // A population is absent when the subject is not in it. That differs from being in it with no
    // items left, which can happen with a resource basis.
    private final Map<PopulationDef, Set<CqlExpressionValue>> itemsByPopulation = new IdentityHashMap<>();

    private final String subjectType;
    private final CqlEvaluationResult results;

    private SubjectMembership(String subjectType, CqlEvaluationResult results) {
        this.subjectType = subjectType;
        this.results = results;
    }

    /**
     * @param applyRules whether to apply the set rules. When false, each population keeps exactly
     *     what CQL returned for it.
     */
    static SubjectMembership classify(
            GroupDef group, String subjectType, CqlEvaluationResult results, boolean applyRules) {
        var membership = new SubjectMembership(subjectType, results);
        switch (group.measureScoring()) {
            case PROPORTION, RATIO -> membership.classifyProportion(group, applyRules);
            case CONTINUOUSVARIABLE -> membership.classifyContinuousVariable(group, applyRules);
            case COHORT -> membership.addRaw(group.getSingle(INITIALPOPULATION));
        }
        return membership;
    }

    /** The subject's items in the population, or null when the subject is not in it. */
    @Nullable
    Set<CqlExpressionValue> itemsIn(@Nullable PopulationDef population) {
        return population == null ? null : itemsByPopulation.get(population);
    }

    /**
     * The criteria items whose observations will count, or null when none will. An observation counts
     * when its item is still in the population it observes and is not in that population's exclusion.
     * <p>
     * All of a subject's observations are kept or dropped together where {@link MeasureEvaluator}
     * does so: when any criteria item has been removed from the population, and, for ratio measures,
     * when any is in the exclusion.
     *
     * @param population the population the observations refer to
     * @param criteriaItems what CQL returned for that population
     */
    @Nullable
    Iterable<?> itemsToObserve(GroupDef group, PopulationDef population, Iterable<?> criteriaItems) {
        boolean ratio = group.measureScoring() != MeasureScoring.CONTINUOUSVARIABLE;
        var observed = ratio ? population : group.getSingle(MEASUREPOPULATION);
        var kept = itemsIn(observed);
        var excluded = observed == null ? null : itemsIn(group.getSingle(exclusionFor(observed.type())));

        var items = new ArrayList<>();
        for (Object item : criteriaItems) {
            if (kept == null || !kept.contains(item)) {
                return null;
            }
            if (excluded == null || !excluded.contains(item)) {
                items.add(item);
            } else if (ratio) {
                return null;
            }
        }
        return items.isEmpty() ? null : items;
    }

    private static MeasurePopulationType exclusionFor(MeasurePopulationType observed) {
        return switch (observed) {
            case NUMERATOR -> NUMERATOREXCLUSION;
            case DENOMINATOR -> DENOMINATOREXCLUSION;
            default -> MEASUREPOPULATIONEXCLUSION;
        };
    }

    private void classifyProportion(GroupDef group, boolean applyRules) {
        var initialPopulation = group.getSingle(INITIALPOPULATION);
        var denominator = group.getSingle(DENOMINATOR);
        var numerator = group.getSingle(NUMERATOR);
        var denominatorExclusion = group.getSingle(DENOMINATOREXCLUSION);
        var denominatorException = group.getSingle(DENOMINATOREXCEPTION);
        var numeratorExclusion = group.getSingle(NUMERATOREXCLUSION);

        addRaw(initialPopulation);
        addRaw(denominator);
        addRaw(numerator);
        addRaw(denominatorExclusion);
        addRaw(denominatorException);
        addRaw(numeratorExclusion);

        if (!applyRules) {
            return;
        }

        retainWithin(denominator, initialPopulation);
        retainWithin(numerator, denominator);

        if (group.isBooleanBasis()) {
            if (denominatorExclusion != null) {
                removeSubjectIfIn(numerator, denominatorExclusion);
                retainWithin(denominatorExclusion, denominator);
            }
            if (numeratorExclusion != null) {
                retainWithin(numeratorExclusion, numerator);
            }
            if (denominatorException != null) {
                removeSubjectIfIn(denominatorException, numerator);
                removeItems(denominatorException, numerator);
                retainWithin(denominatorException, denominator);
            }
        } else {
            // One subject can have items in several populations, so only items are compared here
            if (denominatorExclusion != null) {
                removeItems(numerator, denominatorExclusion);
                retainItems(denominatorExclusion, denominator);
            }
            if (numeratorExclusion != null) {
                retainItems(numeratorExclusion, numerator);
            }
            if (denominatorException != null) {
                removeItems(denominatorException, numerator);
                retainItems(denominatorException, denominator);
            }
        }
    }

    private void classifyContinuousVariable(GroupDef group, boolean applyRules) {
        var initialPopulation = group.getSingle(INITIALPOPULATION);
        var measurePopulation = group.getSingle(MEASUREPOPULATION);
        var measurePopulationExclusion = group.getSingle(MEASUREPOPULATIONEXCLUSION);

        addRaw(initialPopulation);
        addRaw(measurePopulation);
        addRaw(measurePopulationExclusion);

        if (applyRules) {
            retainWithin(measurePopulation, initialPopulation);
            retainWithin(measurePopulationExclusion, measurePopulation);
        }
    }

    /** Puts what CQL returned for the population's criteria into it, if it returned anything. */
    private void addRaw(@Nullable PopulationDef population) {
        if (population == null) {
            return;
        }
        var value = results.get(population.expression());
        if (value == null) {
            return;
        }
        var items = new HashSetForCqlExpressionValues();
        for (Object item : criteriaItems(subjectType, value, results)) {
            items.add(CqlExpressionValue.ofRaw(value.expressionName(), item, null));
        }
        if (!items.isEmpty()) {
            itemsByPopulation.put(population, items);
        }
    }

    /**
     * The population members a criteria result stands for: the subject itself for true, nothing for
     * false or null, and otherwise the value or its elements.
     */
    static Iterable<Object> criteriaItems(String subjectType, CqlExpressionValue value, CqlEvaluationResult results) {
        if (value.isBoolean()) {
            return value.isTrue()
                    ? Collections.singletonList(Objects.requireNonNull(
                                    results.get(subjectType), () -> "No result for the subject context: " + subjectType)
                            .raw())
                    : List.of();
        }
        return value.asIterable();
    }

    private void retainWithin(PopulationDef population, PopulationDef container) {
        retainItems(population, container);
        if (itemsIn(container) == null) {
            itemsByPopulation.remove(population);
        }
    }

    private void retainItems(PopulationDef population, PopulationDef container) {
        var items = itemsIn(population);
        if (items != null) {
            var containerItems = itemsIn(container);
            items.retainAll(containerItems == null ? Set.of() : containerItems);
        }
    }

    private void removeItems(PopulationDef population, PopulationDef other) {
        var items = itemsIn(population);
        var otherItems = itemsIn(other);
        if (items != null && otherItems != null) {
            items.removeAll(otherItems);
        }
    }

    private void removeSubjectIfIn(PopulationDef population, PopulationDef other) {
        if (itemsIn(other) != null) {
            itemsByPopulation.remove(population);
        }
    }
}
