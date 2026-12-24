package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationResultFormatter;
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions;
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership;

/**
 * What the functions of a group returned for one subject's items. They are called after membership is
 * decided, and only for the items that count.
 */
final class GroupFunctions {

    /** @param references to the resources that the function read */
    record Observations(List<ObservationEntry> entries, Set<String> references) {
        static final Observations NONE = new Observations(List.of(), Set.of());
    }

    private final GroupDef group;
    private final SubjectMeasure current;

    private final Map<PopulationDef, Observations> observations = new HashMap<>();
    private final Map<String, List<FunctionResultEntry>> valuesByFunction = new HashMap<>();

    private GroupFunctions(GroupDef group, SubjectMeasure current) {
        this.group = group;
        this.current = current;
    }

    /**
     * Calls the functions, which is only possible while the subject is being evaluated.
     *
     * @param functions null if none can be called, and then nothing is observed
     */
    static GroupFunctions call(
            GroupDef group, SubjectMeasure current, SubjectMembership membership, @Nullable ItemFunctions functions) {
        var returned = new GroupFunctions(group, current);
        // Nothing is asked about a group whose criteria are wrong
        if (functions == null || membership == SubjectMembership.NONE) {
            return returned;
        }
        for (var observation : observationsThatCount(group)) {
            returned.observations.put(observation, returned.observe(observation, membership, functions));
        }
        for (var stratifier : group.stratifiers()) {
            if (stratifier.isNonSubjectValueStratifier()) {
                returned.stratify(stratifier, functions);
            }
        }
        return returned;
    }

    /** A ratio needs one for each of its sides, which refer to different populations. */
    private static List<PopulationDef> observationsThatCount(GroupDef group) {
        var observations = group.getPopulationDefs(MEASUREOBSERVATION);
        return switch (group.measureScoring()) {
            case RATIO -> {
                var ofNumerator = group.findRatioObservationPopulationDef(observations, NUMERATOR);
                var ofDenominator = group.findRatioObservationPopulationDef(observations, DENOMINATOR);
                yield ofNumerator == null || ofDenominator == null ? List.of() : List.of(ofNumerator, ofDenominator);
            }
            case CONTINUOUSVARIABLE -> observations;
            case PROPORTION, COHORT -> List.of();
        };
    }

    Observations observationsOf(PopulationDef observation) {
        return observations.getOrDefault(observation, Observations.NONE);
    }

    /** The value of each item, or null if the expression is not a function. */
    @Nullable
    List<FunctionResultEntry> valuesOf(String expression) {
        return valuesByFunction.get(expression);
    }

    private Observations observe(PopulationDef observation, SubjectMembership membership, ItemFunctions functions) {
        var population = group.populations().stream()
                .filter(candidate -> candidate.id().equals(observation.getCriteriaReference()))
                .findFirst()
                .orElse(null);
        var returned = itemsOf(population);
        var function = observation.expression();
        var entries = new ArrayList<ObservationEntry>();
        var references = new LinkedHashSet<String>();
        // Items mostly read the same resources, so each is only looked at once
        var read = Collections.<Value>newSetFromMap(new IdentityHashMap<>());
        for (Object item : membership.itemsToObserve(group, population, returned)) {
            var result = functions.call(function, argument(item));
            entries.add(new ObservationEntry(item, toQuantity(result.raw(), item)));
            for (Value resource : result.evaluatedResources()) {
                if (read.add(resource)) {
                    GroupRows.addReference(references, resource);
                }
            }
        }
        return new Observations(entries, references);
    }

    /**
     * Gives each item of the initial population its value, which all the others are within. A component
     * that is not a function has one value for the subject, which is the result of the expression itself.
     */
    private void stratify(StratifierDef stratifier, ItemFunctions functions) {
        for (StratifierComponentDef component : stratifier.components()) {
            var function = component.expression();
            if (valuesByFunction.containsKey(function) || !functions.isFunction(function)) {
                continue;
            }
            // Asked for all, because a population without a result is an error
            group.populations().stream()
                    .filter(population -> population.type() != MEASUREOBSERVATION)
                    .forEach(this::itemsOf);
            var initialPopulations = group.getPopulationDefs(INITIALPOPULATION);
            if (initialPopulations.isEmpty()) {
                continue;
            }
            var entries = new ArrayList<FunctionResultEntry>();
            for (Object item : itemsOf(initialPopulations.get(0))) {
                entries.add(new FunctionResultEntry(
                        item, functions.call(function, argument(item)).raw()));
            }
            valuesByFunction.put(function, entries);
        }
    }

    /** What the criteria of a population returned. */
    private Iterable<Object> itemsOf(@Nullable PopulationDef population) {
        var expression = population == null ? null : population.expression();
        if (expression == null) {
            throw new InternalErrorException(
                    "PopulationDef criteria reference: expression name is missing for continuous variable observation");
        }
        var results = current.results();
        var result = results.get(expression);
        if (result == null) {
            throw new InvalidRequestException(
                    "Could not find expression result for expression: %s. Available expressions: %s"
                            .formatted(
                                    expression,
                                    results.getExpressionResults().stream()
                                            .map(CqlExpressionValue::expressionName)
                                            .toList()));
        }
        return SubjectMembership.criteriaItems(current.subjectType(), result, results);
    }

    /** A function about the subject as a whole has no parameter. */
    @Nullable
    private Object argument(Object item) {
        return group.isBooleanBasis() ? null : item;
    }

    private static QuantityDef toQuantity(@Nullable Object result, Object item) {
        if (result instanceof org.opencds.cqf.cql.engine.runtime.Integer integer) {
            return new QuantityDef(Double.parseDouble(integer.toString()));
        }
        if (result instanceof org.opencds.cqf.cql.engine.runtime.String text) {
            try {
                return new QuantityDef(Double.parseDouble(text.getValue()));
            } catch (NumberFormatException e) {
                throw new InvalidRequestException("String is not a valid number: " + text, e);
            }
        }
        throw new IllegalArgumentException(
                "continuous variable observation CQL \"MeasureObservation\" function result must be of type String or Integer but was: %s"
                        .formatted(EvaluationResultFormatter.printValue(item)));
    }
}
