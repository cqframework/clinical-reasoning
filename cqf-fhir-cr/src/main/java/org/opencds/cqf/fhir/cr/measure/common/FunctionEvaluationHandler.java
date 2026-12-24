package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kotlin.Unit;
import org.cqframework.cql.cql2elm.tracking.Trackable;
import org.hl7.cql.model.ChoiceType;
import org.hl7.cql.model.DataType;
import org.hl7.cql.model.SimpleType;
import org.hl7.elm.r1.ExpressionDef;
import org.hl7.elm.r1.FunctionDef;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.EvaluationFunctionRef;
import org.opencds.cqf.cql.engine.execution.EvaluationParams.Builder;
import org.opencds.cqf.cql.engine.execution.ExpressionResult;
import org.opencds.cqf.cql.engine.execution.Libraries;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks and calls the functions that measures apply to a subject's items: observations, and
 * stratifiers that give each item a value of its own. Bound to one library, for any number of subjects.
 */
final class FunctionEvaluationHandler {
    private static final Logger logger = LoggerFactory.getLogger(FunctionEvaluationHandler.class);
    /** Stands in for the argument of a function called without one. */
    private static final Object NO_ARGUMENT = new Object();

    private final CqlEngine engine;
    private final VersionedIdentifier libraryIdentifier;
    private final Map<String, Value> parameters;

    // The same for every subject, so resolved once
    private final Map<String, ExpressionDef> expressionDefs = new HashMap<>();

    /** @param parameters to change to before a call, if the engine may have others by then */
    FunctionEvaluationHandler(CqlEngine engine, VersionedIdentifier libraryIdentifier, Map<String, Value> parameters) {
        this.engine = engine;
        this.libraryIdentifier = libraryIdentifier;
        this.parameters = parameters;
    }

    boolean canResolveLibrary() {
        try {
            return engine.getEnvironment().resolveLibrary(libraryIdentifier) != null;
        } catch (RuntimeException e) {
            logger.debug("Could not resolve library {}", libraryIdentifier.getId(), e);
            return false;
        }
    }

    /**
     * Checks that the measure's expressions are what it uses them as, which is the same for every
     * subject.
     */
    void bind(MeasureDef measureDef) {
        for (GroupDef groupDef : measureDef.groups()) {
            validateStratifierExpressionTypes(measureDef.url(), groupDef);
            for (PopulationDef populationDef : groupDef.populations()) {
                if (populationDef.type() == MeasurePopulationType.MEASUREOBSERVATION) {
                    validateObservation(measureDef.url(), groupDef, populationDef);
                }
            }
        }
    }

    private void validateObservation(String measureUrl, GroupDef groupDef, PopulationDef populationDef) {
        if (populationDef.getCriteriaReference() == null) {
            // We screwed up building the PopulationDef, somehow
            throw new InternalErrorException(
                    "PopulationDef criteria reference is missing for continuous variable observation for measure: %s"
                            .formatted(measureUrl));
        }
        var expression = populationDef.expression();
        if (!(resolveExpressionRef(expression) instanceof FunctionDef function)) {
            throw new InvalidRequestException(
                    "Measure observation %s does not reference a function definition".formatted(expression));
        }
        // subject based observations don't have a parameter to pass in
        if (!groupDef.isBooleanBasis() && function.getOperand().isEmpty()) {
            throw new InternalErrorException(
                    "Measure observation criteria expression: %s is missing a function parameter matching the population-basis"
                            .formatted(expression));
        }
        validateDeclaredResult(function);
    }

    /** For one subject, whose turn it has to be when they are called. */
    ItemFunctions forSubject() {
        return new SubjectFunctions();
    }

    private final class SubjectFunctions implements ItemFunctions {

        // Function name -> item -> result. An item is often in several populations, and measures can
        // share a function. Keyed by reference because hashing a CQL value walks the whole resource.
        private final Map<String, Map<Object, CqlExpressionValue>> results = new HashMap<>();

        @Override
        public boolean isFunction(String expression) {
            return isExpressionFunctionRef(expression);
        }

        @Override
        public CqlExpressionValue call(String function, @Nullable Object item) {
            var byItem = results.computeIfAbsent(function, k -> new IdentityHashMap<>());
            var key = item == null ? NO_ARGUMENT : item;
            var previous = byItem.get(key);
            if (previous != null) {
                return previous;
            }
            try {
                // CQL arguments must be a valid CQL Value
                var result = CqlExpressionValue.of(
                        function, evaluate(function, item instanceof Value value ? List.of(value) : List.of()));
                byItem.put(key, result);
                return result;
            } catch (RuntimeException e) {
                throw new InvalidRequestException("CQL Exception while evaluating function: %s".formatted(function), e);
            }
        }
    }

    private ExpressionResult evaluate(String function, List<Value> arguments) {
        var functionRef = new EvaluationFunctionRef(function, null, arguments);
        var params = new Builder();
        params.library(libraryIdentifier, builder -> {
            builder.expressions(functionRef);
            return Unit.INSTANCE;
        });
        params.setParameters(parameters);
        // Another time would change Now(), and make the engine drop what it has cached for this subject
        params.setEvaluationDateTime(engine.getState().getEvaluationZonedDateTime());
        return engine.evaluate(params.build()).getOnlyResultOrThrow().get(functionRef);
    }

    /**
     * Validates that stratifier expressions use the correct expression type based on stratifier
     * type:
     * <ul>
     *   <li>CRITERIA stratifier: must NOT be a CQL function, result must match population-basis</li>
     *   <li>VALUE stratifier (boolean basis): must NOT be a CQL function</li>
     *   <li>NON_SUBJECT_VALUE stratifier: must BE a CQL function with input matching population-basis</li>
     * </ul>
     * @param measureUrl the measure URL for error messages
     * @param groupDef   the group definition containing stratifiers
     */
    private void validateStratifierExpressionTypes(String measureUrl, GroupDef groupDef) {

        for (StratifierDef stratifierDef : groupDef.stratifiers()) {
            if (stratifierDef.isCriteriaStratifier()) {
                // CRITERIA stratifier: must NOT be a function
                validateNotFunction(measureUrl, stratifierDef.expression(), "CRITERIA");
            } else if (!stratifierDef.isNonSubjectValueStratifier()) {
                // VALUE stratifier (boolean basis): must NOT be a function
                if (stratifierDef.isCriteriaStratifier()) {
                    validateNotFunction(measureUrl, stratifierDef.expression(), "VALUE (subject-based)");
                } else {
                    for (var component : stratifierDef.components()) {
                        validateNotFunction(measureUrl, component.expression(), "VALUE (subject-based)");
                    }
                }
            } else {
                for (var component : stratifierDef.components()) {
                    validateItemStratifier(measureUrl, component);
                }
            }
        }
    }

    /** Either a function of an item, or an expression for the subject and so for all of its items. */
    private void validateItemStratifier(String measureUrl, StratifierComponentDef component) {
        var expression = component.expression();
        if (expression == null || expression.isEmpty()) {
            // We screwed up defining component correctly
            throw new InternalErrorException(
                    "StratifierDef component expression is missing for measure: %s.".formatted(measureUrl));
        }
        try {
            isExpressionFunctionRef(expression);
        } catch (Exception e) {
            throw new StratifierExpressionNotFoundException(expression, measureUrl, e);
        }
    }

    /**
     * Validates that an expression is NOT a CQL function definition.
     *
     * @param measureUrl     the measure URL for error messages
     * @param expression     the expression name to check
     * @param stratifierType the type of stratifier for error messages
     */
    private void validateNotFunction(String measureUrl, String expression, String stratifierType) {

        if (expression == null || expression.isBlank()) {
            return;
        }

        if (isExpressionFunctionRef(expression)) {
            throw new InvalidRequestException(
                    ("%s stratifier expression '%s' must NOT be a CQL function definition for measure: %s. "
                                    + "Only NON_SUBJECT_VALUE stratifiers (non-boolean population basis with component criteria) "
                                    + "should use CQL function definitions.")
                            .formatted(stratifierType, expression, measureUrl));
        }
    }

    /** Only finds what cannot be right, because results can be more specific than what is declared. */
    private static void validateDeclaredResult(FunctionDef function) {
        var declared = Trackable.INSTANCE.getResultType(function);
        if (declared != null && !canBeObservation(declared)) {
            throw new InvalidRequestException(
                    "continuous variable observation CQL \"%s\" function result must be of type String or Integer but is declared as: %s"
                            .formatted(function.getName(), declared));
        }
    }

    private static boolean canBeObservation(DataType type) {
        if (type instanceof ChoiceType choice) {
            return choice.getTypes().stream().anyMatch(FunctionEvaluationHandler::canBeObservation);
        }
        return type instanceof SimpleType simple
                && Set.of("System.Any", "System.String", "System.Integer").contains(simple.getName());
    }

    private boolean isExpressionFunctionRef(String expressionName) {
        if (expressionName == null || expressionName.isBlank()) {
            throw new InvalidRequestException("Expression name is null or blank");
        }

        return isExpressionFunctionRef(resolveExpressionRef(expressionName));
    }

    private static boolean isExpressionFunctionRef(ExpressionDef expressionDef) {
        return expressionDef instanceof FunctionDef;
    }

    /**
     * This method assumes that the CqlEngine has already been initialized for the given librar(y/ies).
     */
    private ExpressionDef resolveExpressionRef(String expressionName) {

        final ExpressionDef resolved = expressionDefs.get(expressionName);
        if (resolved != null) {
            return resolved;
        }

        final Library library = engine.getEnvironment().resolveLibrary(libraryIdentifier);

        if (library == null) {
            throw new InvalidRequestException("Could not resolve CQL library: %s".formatted(libraryIdentifier));
        }

        final ExpressionDef expressionDef = Libraries.resolveExpressionRef(expressionName, library);
        expressionDefs.put(expressionName, expressionDef);
        return expressionDef;
    }
}
