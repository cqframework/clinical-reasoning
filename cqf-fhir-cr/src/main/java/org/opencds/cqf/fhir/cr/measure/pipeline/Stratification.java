package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Members;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides which strata one member is in, and how it counts in each.
 * <ul>
 *   <li>A criteria stratifier has one stratum, with the items that its criteria returned. In each
 *       population, those count that are also in the population.
 *   <li>Any other stratifier has a stratum for each combination of its components' values. For a
 *       boolean basis the member as a whole is in one stratum. Otherwise a function gives each item a
 *       value, and the items are divided between strata. A component with a single value for the member
 *       has that value in all of them.
 * </ul>
 */
final class Stratification {

    private static final Logger logger = LoggerFactory.getLogger(Stratification.class);

    private final GroupEvaluation evaluation;
    private final FhirValues values;

    Stratification(GroupEvaluation evaluation, FhirValues values) {
        this.evaluation = evaluation;
        this.values = values;
    }

    StratifierResult stratify(StratifierDef stratifier) {
        return stratifier.isCriteriaStratifier() ? byCriteria(stratifier) : byValue(stratifier);
    }

    private StratifierResult byCriteria(StratifierDef stratifier) {
        var result = evaluation.results().get(stratifier.expression());
        if (result == null || result.isNull()) {
            logger.warn("Stratifier expression '{}' returned null result", stratifier.expression());
        }
        var stratumItems = result == null ? Set.of() : result.valueAsSet();
        var populations = evaluation.group().populations().stream()
                .map(population -> {
                    var common = evaluation.itemsIn(population).stream()
                            .map(CqlExpressionValue::raw)
                            .filter(Objects::nonNull)
                            .filter(stratumItems::contains)
                            .toList();
                    // The same item can be in the stratum through several members, and then counts once
                    Set<String> keys = evaluation.group().isBooleanBasis()
                            ? Set.of()
                            : common.stream().map(values::itemKey).collect(Collectors.toSet());
                    return new StratumPopulationRow(common.size(), keys, List.of(), Members.NONE);
                })
                .toList();
        return new StratifierResult(false, List.of(new StratumRow(Set.of(), populations)));
    }

    /**
     * What a combination of values is about. If only the element is set, it is one of several values
     * of the member, which has no item.
     *
     * @param item the key of an item, or null for the member as a whole
     * @param element the position of the value among several for the same item or member, or else -1
     * @param text tells values of the member at the same position apart
     */
    private record Unit(
            @Nullable String item, int element, @Nullable String text) {

        static final Unit MEMBER = new Unit(null, -1, null);

        static Unit item(String item) {
            return new Unit(item, -1, null);
        }
    }

    private StratifierResult byValue(StratifierDef stratifier) {
        var results = new ArrayList<CqlExpressionValue>();
        var units = new LinkedHashSet<Unit>();
        boolean perItem = false;
        for (var component : stratifier.components()) {
            var result = resultOf(component);
            results.add(result);
            if (result != null && hasOwnUnits(result)) {
                perItem = true;
                units.addAll(unitsOf(result).keySet());
            }
        }

        // An item that one component divides is not also in a stratum as a whole
        var divided = units.stream()
                .filter(unit -> unit.item() != null && unit.element() >= 0)
                .map(Unit::item)
                .collect(Collectors.toSet());
        units.removeIf(unit -> unit.element() < 0 && divided.contains(unit.item()));

        var valuesByUnit = new LinkedHashMap<Unit, Set<StratumValue>>();
        for (int i = 0; i < results.size(); i++) {
            var result = results.get(i);
            if (result == null) {
                continue;
            }
            int component = i;
            valuesOf(result, perItem, units).forEach((unit, value) -> {
                var described = values.describe(value);
                valuesByUnit
                        .computeIfAbsent(unit, k -> new LinkedHashSet<>())
                        .add(new StratumValue(component, described.key(), described.text()));
            });
        }

        var strata = new LinkedHashMap<Set<StratumValue>, List<Unit>>();
        valuesByUnit.forEach((unit, combination) ->
                strata.computeIfAbsent(combination, k -> new ArrayList<>()).add(unit));
        return new StratifierResult(
                perItem,
                strata.entrySet().stream()
                        .map(stratum -> new StratumRow(
                                stratum.getKey(),
                                evaluation.group().populations().stream()
                                        .map(population -> populationRow(population, stratum.getValue()))
                                        .toList()))
                        .toList());
    }

    /** @return null if the member is to be left out of the component */
    @Nullable
    private CqlExpressionValue resultOf(StratifierComponentDef component) {
        var group = evaluation.group();
        if (!group.isBooleanBasis()) {
            // Results of a function for each item are stored under the population's name too
            for (var population : group.getPopulationDefs(INITIALPOPULATION)) {
                var result = evaluation.results().get(population.id() + "-" + component.expression());
                if (result != null && !result.isNull()) {
                    return result;
                }
            }
        }
        var result = evaluation.results().get(component.expression());
        if (result != null && !result.isNull()) {
            return result;
        }
        logger.warn("Stratifier component expression '{}' returned null result", component.expression());
        // Otherwise the member's items would be in none of the strata, and they belong in a "null" one
        return group.isBooleanBasis() ? null : CqlExpressionValue.empty();
    }

    private static boolean hasOwnUnits(CqlExpressionValue result) {
        return result.asFunctionResultAccumulator().isPresent() || result.isIterable();
    }

    /**
     * Each value of a result that has several. An item with several values is in a stratum for each of
     * them.
     */
    private Map<Unit, Object> unitsOf(CqlExpressionValue result) {
        var units = new LinkedHashMap<Unit, Object>();
        var function = result.asFunctionResultAccumulator().orElse(null);
        if (function != null) {
            for (var entry : function.entries()) {
                var item = String.valueOf(values.itemKey(entry.input()));
                var elements = elementsOf(entry.output());
                if (elements.size() == 1) {
                    units.put(Unit.item(item), elements.get(0));
                }
                for (int i = 0; elements.size() > 1 && i < elements.size(); i++) {
                    units.put(new Unit(item, i, null), elements.get(i));
                }
            }
            return units;
        }
        int position = 0;
        for (Object value : result.asIterable()) {
            units.put(
                    values.hasId(value)
                            ? Unit.item(values.itemKey(value))
                            : new Unit(null, position, values.itemKey(value)),
                    value);
            position++;
        }
        return units;
    }

    /** The elements of a list with any, or else the value itself. */
    private static List<Object> elementsOf(@Nullable Object value) {
        var elements = new ArrayList<Object>();
        if (value instanceof Iterable<?> iterable) {
            iterable.forEach(elements::add);
        }
        if (elements.isEmpty()) {
            elements.add(value);
        }
        return elements;
    }

    /** @param allUnits those of every component, when any has its own */
    private Map<Unit, Object> valuesOf(CqlExpressionValue result, boolean perItem, Set<Unit> allUnits) {
        var valuesByUnit = new LinkedHashMap<Unit, Object>();
        if (!perItem) {
            valuesByUnit.put(Unit.MEMBER, result.raw());
        } else if (!hasOwnUnits(result)) {
            allUnits.forEach(unit -> valuesByUnit.put(unit, result.raw()));
        } else {
            boolean isFunction = result.asFunctionResultAccumulator().isPresent();
            unitsOf(result).forEach((unit, value) -> {
                // Another component can have divided the item further, and then its value is in each part
                var parts = isFunction && unit.element() < 0
                        ? allUnits.stream()
                                .filter(other ->
                                        other.element() >= 0 && unit.item().equals(other.item()))
                                .toList()
                        : List.<Unit>of();
                (parts.isEmpty() ? List.of(unit) : parts).forEach(part -> valuesByUnit.put(part, value));
            });
        }
        return valuesByUnit;
    }

    private StratumPopulationRow populationRow(PopulationDef population, List<Unit> units) {
        if (!evaluation.isMemberIn(population)) {
            return new StratumPopulationRow(0, Set.of(), List.of(), Members.NONE);
        }
        var observations = evaluation.observationsIn(population);
        if (evaluation.group().isBooleanBasis()) {
            return new StratumPopulationRow(1, Set.of(), observed(observations), evaluation.members(List.of()));
        }
        var populationItems = evaluation.itemKeys(population);
        var unitItems = units.stream().map(Unit::item).filter(Objects::nonNull).toList();
        // Values that are not about particular items hold for all of the member's
        var items = unitItems.isEmpty() ? populationItems : retain(unitItems, populationItems);
        var counted = new HashSet<>(items);
        return new StratumPopulationRow(
                items.size(),
                Set.of(),
                observed(observations.stream()
                        .filter(entry -> values.isResource(entry.inputResource())
                                && counted.contains(values.itemKey(entry.inputResource())))
                        .toList()),
                evaluation.members(items));
    }

    private static List<String> retain(List<String> items, Collection<String> others) {
        var retained = new HashSet<>(others);
        return items.stream().filter(retained::contains).toList();
    }

    private static List<ObservedValue> observed(List<ObservationEntry> observations) {
        return observations.stream()
                .map(ObservationEntry::observation)
                .filter(Objects::nonNull)
                .map(GroupEvaluation::observed)
                .toList();
    }
}
