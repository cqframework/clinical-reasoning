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
 * Which of a group's populations each of one subject's items is in: what CQL said, and what counts
 * after the {@link MembershipRules}.
 * <p>
 * Classifying reads only this subject's CQL results and changes nothing else, so its cost does not
 * depend on the size of the cohort, and it can run during CQL evaluation to decide which items the
 * observation functions are needed for.
 */
public final class SubjectMembership {

    /**
     * @param raw the populations whose criteria returned the item
     * @param applied the populations it counts in
     */
    public record Item(CqlExpressionValue value, Set<MeasurePopulationType> raw, Set<MeasurePopulationType> applied) {}

    private final List<Item> items;
    private final Map<MeasurePopulationType, Set<CqlExpressionValue>> applied =
            new EnumMap<>(MeasurePopulationType.class);

    private SubjectMembership(List<Item> items) {
        this.items = List.copyOf(items);
        for (Item item : items) {
            for (MeasurePopulationType type : item.applied()) {
                applied.computeIfAbsent(type, k -> new HashSetForCqlExpressionValues())
                        .add(item.value());
            }
        }
    }

    public static SubjectMembership classify(
            GroupDef group, String subjectType, CqlEvaluationResult results, MembershipRules rules) {

        var rawByType = new EnumMap<MeasurePopulationType, Set<CqlExpressionValue>>(MeasurePopulationType.class);
        var distinct = new HashSetForCqlExpressionValues();
        for (MeasurePopulationType type : classifiedPopulations(group.measureScoring())) {
            var returned = returnedFor(group.getSingle(type), subjectType, results);
            if (!returned.isEmpty()) {
                rawByType.put(type, returned);
                distinct.addAll(returned);
            }
        }

        // For a boolean basis the subject is the item. DSTU3 lets such criteria return lists, and then
        // the subject's flags hold for everything in them.
        var subjectApplied = group.isBooleanBasis() ? rules.apply(rawByType.keySet()) : null;

        var items = new ArrayList<Item>(distinct.size());
        for (CqlExpressionValue value : distinct) {
            var raw = EnumSet.noneOf(MeasurePopulationType.class);
            rawByType.forEach((type, returned) -> {
                if (returned.contains(value)) {
                    raw.add(type);
                }
            });
            Set<MeasurePopulationType> applied;
            if (subjectApplied == null) {
                applied = rules.apply(raw);
            } else {
                applied = EnumSet.copyOf(raw);
                applied.retainAll(subjectApplied);
            }
            items.add(new Item(value, raw, applied));
        }
        return new SubjectMembership(items);
    }

    /** Each distinct item that any population's criteria returned, whether or not it counts. */
    public List<Item> items() {
        return items;
    }

    /** The subject's items that count in the population, or null when there are none. */
    @Nullable
    Set<CqlExpressionValue> itemsIn(@Nullable PopulationDef population) {
        return population == null ? null : applied.get(population.type());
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
        var observed = ratio ? population.type() : MEASUREPOPULATION;
        var kept = applied.get(observed);
        var excluded = applied.get(exclusionFor(observed));

        var toObserve = new ArrayList<>();
        for (Object item : criteriaItems) {
            if (kept == null || !kept.contains(item)) {
                return null;
            }
            if (excluded == null || !excluded.contains(item)) {
                toObserve.add(item);
            } else if (ratio) {
                return null;
            }
        }
        return toObserve.isEmpty() ? null : toObserve;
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
}
