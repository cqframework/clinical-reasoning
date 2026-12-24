package org.opencds.cqf.fhir.cr.measure.pipeline;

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
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry;
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Listed;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides which strata one subject is in, and how it counts in each.
 * <ul>
 *   <li>A criteria stratifier has one stratum, with the items that its criteria returned. In each
 *       population, those count that are also in the population.
 *   <li>Any other stratifier has a stratum for each combination of its components' values. For a
 *       boolean basis the subject as a whole is in one stratum. Otherwise a function gives each item a
 *       value, and the items are divided between strata. A component with a single value for the subject
 *       has that value in all of them.
 * </ul>
 */
final class Stratification {

    private static final Logger logger = LoggerFactory.getLogger(Stratification.class);

    private final GroupRows group;
    private final FhirValues values;

    Stratification(GroupRows group, FhirValues values) {
        this.group = group;
        this.values = values;
    }

    StratifierResult stratify(StratifierDef stratifier) {
        group.checkTypes(stratifier);
        return stratifier.isCriteriaStratifier() ? byCriteria(stratifier) : byValue(stratifier);
    }

    private StratifierResult byCriteria(StratifierDef stratifier) {
        var result = group.resultOf(stratifier.expression());
        if (result == null || result.isNull()) {
            logger.warn("Stratifier expression '{}' returned null result", stratifier.expression());
        }
        var stratumItems = result == null ? Set.of() : result.valueAsSet();
        var populations = group.definition().populations().stream()
                .map(population -> {
                    var common = group.itemsIn(population).stream()
                            .map(CqlExpressionValue::raw)
                            .filter(Objects::nonNull)
                            .filter(stratumItems::contains)
                            .toList();
                    // The same item can be in the stratum through several subjects, and then counts once
                    Set<String> keys = group.definition().isBooleanBasis()
                            ? Set.of()
                            : common.stream().map(values::itemKey).collect(Collectors.toSet());
                    return new StratumPopulationRow(common.size(), keys, List.of(), Listed.NONE);
                })
                .toList();
        return new StratifierResult(false, List.of(new StratumRow(Set.of(), populations)));
    }

    /**
     * What a combination of values is about. If only the element is set, it is one of several values
     * of the subject, which has no item.
     *
     * @param item the key of an item, or null for the subject as a whole
     * @param element the position of the value among several for the same item or subject, or else -1
     * @param text tells values of the subject at the same position apart
     */
    private record Unit(
            @Nullable String item, int element, @Nullable String text) {

        static final Unit SUBJECT = new Unit(null, -1, null);

        static Unit item(String item) {
            return new Unit(item, -1, null);
        }
    }

    /**
     * The result of a component.
     *
     * @param byFunction the value of each item, or null if the component is not a function
     * @param value otherwise the one of the subject, which can be a list
     */
    private record ComponentResult(@Nullable List<FunctionResultEntry> byFunction, CqlExpressionValue value) {

        boolean hasOwnUnits() {
            return byFunction != null || value.isIterable();
        }
    }

    private StratifierResult byValue(StratifierDef stratifier) {
        var results = new ArrayList<ComponentResult>();
        var units = new LinkedHashSet<Unit>();
        boolean perItem = false;
        for (var component : stratifier.components()) {
            var result = resultOf(component);
            results.add(result);
            if (result != null && result.hasOwnUnits()) {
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
                                group.definition().populations().stream()
                                        .map(population -> populationRow(population, stratum.getValue()))
                                        .toList()))
                        .toList());
    }

    /** @return null if the subject is to be left out of the component */
    @Nullable
    private ComponentResult resultOf(StratifierComponentDef component) {
        var byFunction = group.valuesOf(component.expression());
        if (byFunction != null) {
            return new ComponentResult(byFunction, CqlExpressionValue.empty());
        }
        var result = group.resultOf(component.expression());
        if (result != null && !result.isNull()) {
            return new ComponentResult(null, result);
        }
        logger.warn("Stratifier component expression '{}' returned null result", component.expression());
        // Otherwise the subject's items would be in none of the strata, and they belong in a "null" one
        return group.definition().isBooleanBasis() ? null : new ComponentResult(null, CqlExpressionValue.empty());
    }

    /**
     * Each value of a result that has several. An item with several values is in a stratum for each of
     * them.
     */
    private Map<Unit, Object> unitsOf(ComponentResult result) {
        var units = new LinkedHashMap<Unit, Object>();
        if (result.byFunction() != null) {
            for (var entry : result.byFunction()) {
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
        for (Object value : result.value().asIterable()) {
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
    private Map<Unit, Object> valuesOf(ComponentResult result, boolean perItem, Set<Unit> allUnits) {
        var valuesByUnit = new LinkedHashMap<Unit, Object>();
        if (!perItem) {
            valuesByUnit.put(Unit.SUBJECT, result.value().raw());
        } else if (!result.hasOwnUnits()) {
            allUnits.forEach(unit -> valuesByUnit.put(unit, result.value().raw()));
        } else {
            boolean isFunction = result.byFunction() != null;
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
        if (!group.isIn(population)) {
            return new StratumPopulationRow(0, Set.of(), List.of(), Listed.NONE);
        }
        var observations = group.observationsIn(population);
        if (group.definition().isBooleanBasis()) {
            return new StratumPopulationRow(1, Set.of(), observed(observations), group.listed(List.of()));
        }
        var populationItems = group.itemKeys(population);
        var unitItems = units.stream().map(Unit::item).filter(Objects::nonNull).toList();
        // Values that are not about particular items hold for all of the subject's
        var items = unitItems.isEmpty() ? populationItems : retain(unitItems, populationItems);
        var counted = new HashSet<>(items);
        return new StratumPopulationRow(
                items.size(),
                Set.of(),
                observed(observations.stream()
                        .filter(entry -> values.isResource(entry.inputResource())
                                && counted.contains(values.itemKey(entry.inputResource())))
                        .toList()),
                group.listed(items));
    }

    private static List<String> retain(List<String> items, Collection<String> others) {
        var retained = new HashSet<>(others);
        return items.stream().filter(retained::contains).toList();
    }

    private static List<ObservedValue> observed(List<ObservationEntry> observations) {
        return observations.stream()
                .map(ObservationEntry::observation)
                .filter(Objects::nonNull)
                .map(GroupRows::observed)
                .toList();
    }
}
