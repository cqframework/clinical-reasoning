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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Which of a group's populations each of one subject's items counts in. CQL evaluates every criteria
 * on its own, and this step after it relates the populations as the measure's scoring requires, such
 * as that only items in the denominator count in the numerator. It always applies. Whoever wants what
 * CQL returned takes the CQL results, which are the stage before this one.
 * <p>
 * Classifying reads only this subject's CQL results and changes nothing else, so its cost does not
 * depend on the size of the cohort. It comes before the observation functions, and decides which items
 * they are needed for.
 */
public final class SubjectMembership {

    /** @param populations those that the item counts in, which can be none */
    public record Item(CqlExpressionValue value, Set<MeasurePopulationType> populations) {}

    private final List<Item> items;
    private final Map<MeasurePopulationType, Set<CqlExpressionValue>> itemsByPopulation =
            new EnumMap<>(MeasurePopulationType.class);

    private SubjectMembership(List<Item> items) {
        this.items = List.copyOf(items);
        for (Item item : items) {
            for (MeasurePopulationType type : item.populations()) {
                itemsByPopulation
                        .computeIfAbsent(type, k -> new HashSetForCqlExpressionValues())
                        .add(item.value());
            }
        }
    }

    /** For a subject about whom nothing could be decided, so that nothing counts. */
    public static final SubjectMembership NONE = new SubjectMembership(List.of());

    public static SubjectMembership classify(GroupDef group, String subjectType, CqlEvaluationResult results) {

        var returnedByType = new EnumMap<MeasurePopulationType, Set<CqlExpressionValue>>(MeasurePopulationType.class);
        var distinct = new HashSetForCqlExpressionValues();
        for (MeasurePopulationType type : classifiedPopulations(group.measureScoring())) {
            var returned = returnedFor(group.getSingle(type), subjectType, results);
            if (!returned.isEmpty()) {
                returnedByType.put(type, returned);
                distinct.addAll(returned);
            }
        }

        // For a boolean basis the subject is the item. DSTU3 lets such criteria return lists, and then
        // what holds for the subject holds for everything in them.
        var subjectPopulations = group.isBooleanBasis() ? countedIn(returnedByType.keySet()) : null;

        var items = new ArrayList<Item>(distinct.size());
        for (CqlExpressionValue value : distinct) {
            var populations = EnumSet.noneOf(MeasurePopulationType.class);
            returnedByType.forEach((type, returned) -> {
                if (returned.contains(value)) {
                    populations.add(type);
                }
            });
            if (subjectPopulations == null) {
                items.add(new Item(value, countedIn(populations)));
            } else {
                populations.retainAll(subjectPopulations);
                items.add(new Item(value, populations));
            }
        }
        return new SubjectMembership(items);
    }

    /** @param returned the populations whose criteria returned an item */
    private static Set<MeasurePopulationType> countedIn(Set<MeasurePopulationType> returned) {
        var counted = EnumSet.noneOf(MeasurePopulationType.class);
        counted.addAll(returned);
        keepWithin(counted, DENOMINATOR, INITIALPOPULATION);
        keepWithin(counted, NUMERATOR, DENOMINATOR);
        keepWithin(counted, DENOMINATOREXCLUSION, DENOMINATOR);
        if (counted.contains(DENOMINATOREXCLUSION)) {
            counted.remove(NUMERATOR);
        }
        keepWithin(counted, NUMERATOREXCLUSION, NUMERATOR);
        keepWithin(counted, DENOMINATOREXCEPTION, DENOMINATOR);
        if (counted.contains(NUMERATOR)) {
            counted.remove(DENOMINATOREXCEPTION);
        }
        keepWithin(counted, MEASUREPOPULATION, INITIALPOPULATION);
        keepWithin(counted, MEASUREPOPULATIONEXCLUSION, MEASUREPOPULATION);
        return counted;
    }

    private static void keepWithin(
            Set<MeasurePopulationType> counted, MeasurePopulationType population, MeasurePopulationType container) {
        if (!counted.contains(container)) {
            counted.remove(population);
        }
    }

    /** Each distinct item that any population's criteria returned, whether or not it counts. */
    public List<Item> items() {
        return items;
    }

    /** The subject's items that count in the population, or null when there are none. */
    @Nullable
    public Set<CqlExpressionValue> itemsIn(@Nullable PopulationDef population) {
        return population == null ? null : itemsByPopulation.get(population.type());
    }

    /**
     * The criteria items whose observations count, in the order that CQL returned them. An observation counts
     * when its item is still in the population it observes and is not in that population's exclusion.
     * <p>
     * All of a subject's observations are kept or dropped together where evaluation
     * does so: when any criteria item has been removed from the population, and, for ratio measures,
     * when any is in the exclusion.
     *
     * @param population the population the observations refer to
     * @param criteriaItems what CQL returned for that population
     */
    public List<Object> itemsToObserve(GroupDef group, PopulationDef population, Iterable<?> criteriaItems) {
        boolean ratio = group.measureScoring() != MeasureScoring.CONTINUOUSVARIABLE;
        var observed = ratio ? population.type() : MEASUREPOPULATION;
        var kept = itemsByPopulation.get(observed);
        var excluded = itemsByPopulation.get(exclusionFor(observed));

        var toObserve = new ArrayList<>();
        for (Object item : criteriaItems) {
            if (kept == null || !kept.contains(item)) {
                return List.of();
            }
            if (excluded == null || !excluded.contains(item)) {
                toObserve.add(item);
            } else if (ratio) {
                return List.of();
            }
        }
        return toObserve;
    }

    private static MeasurePopulationType exclusionFor(MeasurePopulationType observed) {
        return switch (observed) {
            case NUMERATOR -> NUMERATOREXCLUSION;
            case DENOMINATOR -> DENOMINATOREXCLUSION;
            default -> MEASUREPOPULATIONEXCLUSION;
        };
    }

    private static Set<MeasurePopulationType> classifiedPopulations(MeasureScoring scoring) {
        return switch (scoring) {
            case PROPORTION, RATIO ->
                EnumSet.of(
                        INITIALPOPULATION,
                        DENOMINATOR,
                        NUMERATOR,
                        DENOMINATOREXCLUSION,
                        DENOMINATOREXCEPTION,
                        NUMERATOREXCLUSION);
            case CONTINUOUSVARIABLE -> EnumSet.of(INITIALPOPULATION, MEASUREPOPULATION, MEASUREPOPULATIONEXCLUSION);
            case COHORT -> EnumSet.of(INITIALPOPULATION);
        };
    }

    private static Set<CqlExpressionValue> returnedFor(
            @Nullable PopulationDef population, String subjectType, CqlEvaluationResult results) {
        var items = new HashSetForCqlExpressionValues();
        var value = population == null ? null : results.get(population.expression());
        if (value != null) {
            for (Object item : criteriaItems(subjectType, value, results)) {
                items.add(CqlExpressionValue.ofRaw(value.expressionName(), item, null));
            }
        }
        return items;
    }

    /**
     * The population members a criteria result stands for: the subject itself for true, nothing for
     * false or null, and otherwise the value or its elements.
     */
    public static Iterable<Object> criteriaItems(
            String subjectType, CqlExpressionValue value, CqlEvaluationResult results) {
        if (value.isBoolean()) {
            return value.isTrue()
                    ? Collections.singletonList(Objects.requireNonNull(
                                    results.get(subjectType), () -> "No result for the subject context: " + subjectType)
                            .raw())
                    : List.of();
        }
        return value.asIterable();
    }
}
