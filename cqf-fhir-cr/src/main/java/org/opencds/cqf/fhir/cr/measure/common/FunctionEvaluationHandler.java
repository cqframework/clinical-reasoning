package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
import org.opencds.cqf.cql.engine.execution.EvaluationResult;
import org.opencds.cqf.cql.engine.execution.EvaluationResults;
import org.opencds.cqf.cql.engine.execution.ExpressionResult;
import org.opencds.cqf.cql.engine.execution.Libraries;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Capture all logic for measure evaluation for continuous variable scoring.
 */
@SuppressWarnings("squid:S1135")
public class FunctionEvaluationHandler {
    private static final Logger logger = LoggerFactory.getLogger(FunctionEvaluationHandler.class);
    public static final String DOES_NOT_HAVE_FUNCTION = "does not have function";

    /** Stands in for the argument of a function called without one. */
    private static final Object NO_ARGUMENT = new Object();

    private final CqlEngine engine;
    private final VersionedIdentifier libraryIdentifier;

    // The same for every subject, so resolved once
    private final Map<String, ExpressionDef> expressionDefs = new HashMap<>();

    // Function name -> argument -> result, for the current subject only
    private final Map<String, Map<Object, ExpressionResult>> functionResults = new HashMap<>();

    /** Bound to one library, for use with any number of subjects in turn. */
    FunctionEvaluationHandler(CqlEngine engine, VersionedIdentifier libraryIdentifier) {
        this.engine = engine;
        this.libraryIdentifier = libraryIdentifier;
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

    /** Forgets the previous subject's function results. */
    void startSubject() {
        functionResults.clear();
    }

    /**
     * @return function results for the measure. They are kept apart from those of other measures,
     *     which can give their results the same names while keeping different items.
     */
    List<CqlEvaluationResult> evaluate(
            MeasureDef measureDef, EvaluationResult evaluationResult, String subjectTypePart) {
        final List<CqlEvaluationResult> results = new ArrayList<>();
        for (GroupDef groupDef : measureDef.groups()) {
            results.addAll(evaluateMeasureObservations(evaluationResult, subjectTypePart, groupDef, measureDef));
            results.addAll(
                    evaluateNonSubjectValueStratifiers(evaluationResult, subjectTypePart, groupDef, measureDef.url()));
        }
        return results;
    }

    private List<CqlEvaluationResult> evaluateMeasureObservations(
            EvaluationResult evaluationResult, String subjectTypePart, GroupDef groupDef, MeasureDef measureDef) {

        // measure observations to evaluate
        final List<PopulationDef> measureObservationPopulations = groupDef.populations().stream()
                .filter(populationDef -> MeasurePopulationType.MEASUREOBSERVATION.equals(populationDef.type()))
                .toList();

        if (measureObservationPopulations.isEmpty()) {
            return List.of();
        }

        final List<CqlEvaluationResult> results = new ArrayList<>();

        for (PopulationDef populationDef : measureObservationPopulations) {
            // each measureObservation is evaluated
            var result =
                    processMeasureObservation(evaluationResult, subjectTypePart, groupDef, populationDef, measureDef);
            results.add(result);
        }

        return results;
    }

    private List<CqlEvaluationResult> evaluateNonSubjectValueStratifiers(
            EvaluationResult evaluationResult, String subjectTypePart, GroupDef groupDef, String measureUrl) {

        // get function for non-subject value stratifiers and evaluate for each populationDef
        final List<StratifierDef> stratifierDefs = groupDef.stratifiers().stream()
                .filter(StratifierDef::isNonSubjectValueStratifier)
                .toList();

        if (stratifierDefs.isEmpty()) {
            return List.of();
        }

        final List<CqlEvaluationResult> results = new ArrayList<>();

        for (StratifierDef stratDef : stratifierDefs) {
            // each stratifier (could be multiple defined in component)
            var result =
                    processNonSubValueStratifiers(evaluationResult, subjectTypePart, groupDef, stratDef, measureUrl);
            results.add(result);
        }

        return results;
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

    /**
     * For a given measure observation population, do an ad-hoc function evaluation and
     * accumulate the results that will be subsequently added to the CQL evaluation result.
     */
    private CqlEvaluationResult processMeasureObservation(
            EvaluationResult evaluationResult,
            String subjectTypePart,
            GroupDef groupDef,
            PopulationDef populationDef,
            MeasureDef measureDef) {

        final String measureUrl = measureDef.url();

        // get criteria input for results to get (measure-population, numerator, denominator)
        var criteriaPopulationId = populationDef.getCriteriaReference();
        // function that will be evaluated
        var observationExpression = populationDef.expression();
        // get expression from criteriaPopulation reference
        var criteriaPopulation = groupDef.populations().stream()
                .filter(populationDefInner -> populationDefInner.id().equals(criteriaPopulationId))
                .findFirst()
                .orElse(null);
        var criteriaExpressionInput = criteriaPopulation == null ? null : criteriaPopulation.expression();

        var optExpressionResult = tryGetExpressionResult(criteriaExpressionInput, evaluationResult);
        if (optExpressionResult.isEmpty()) {
            return new CqlEvaluationResult();
        }

        final var expressionResult = optExpressionResult.get();
        final var criteriaItems =
                getResultIterable(criteriaExpressionInput, evaluationResult, expressionResult, subjectTypePart);
        final var resultsIter = isNamedOnce(measureDef, populationDef)
                ? SubjectMembership.classify(groupDef, subjectTypePart, new CqlEvaluationResult(evaluationResult))
                        .itemsToObserve(groupDef, criteriaPopulation, criteriaItems)
                : criteriaItems;
        if (resultsIter == null) {
            return new CqlEvaluationResult();
        }

        // make new expression name for uniquely extracting results
        // this is how the evaluation of a member finds it
        var expressionName = criteriaPopulationId + "-" + observationExpression;

        // Each entry pairs an input from the population with the QuantityDef that the observation
        // function produced for it. Consumers iterate this list; nothing in the downstream pipeline
        // does random-access lookup by input, so a List is sufficient and self-documenting.
        final List<ObservationEntry> functionResults = new ArrayList<>();
        // Identity-keyed: these accumulate engine values whose hashCode walks the whole
        // element tree. See HashSetForFhirResourcesAndCqlTypes.
        final Set<Value> evaluatedResources = new HashSetForFhirResourcesAndCqlTypes<>();

        final String exceptionMessageIfNotFunction = """
            Measure: '%s', MeasureObservation population expression '%s' must be a CQL function
            definition, but it is not. For non-boolean population basis, stratifier component
            criteria expressions must be "
            CQL functions that take a parameter matching the population basis type.
            """.formatted(measureUrl, observationExpression);

        for (var result : resultsIter) {
            final ExpressionResult observationResult = evaluateMeasureObservationFunction(
                    observationExpression, getFunctionArguments(groupDef, result), exceptionMessageIfNotFunction);

            var quantity = convertCqlResultToQuantityDef(observationResult.getValue());
            functionResults.add(new ObservationEntry(result, quantity));
            Optional.ofNullable(observationResult.getEvaluatedResources()).ifPresent(evaluatedResources::addAll);
        }

        return buildEvaluationResult(expressionName, new ObservationAccumulator(functionResults), evaluatedResources);
    }

    /**
     * Whether no other observation in the measure stores its results under the same name. If one does,
     * both read the first set of results, so those must cover every item and not only the ones that
     * the first group keeps.
     */
    private static boolean isNamedOnce(MeasureDef measureDef, PopulationDef observation) {
        return measureDef.groups().stream()
                        .flatMap(group -> group.populations().stream())
                        .filter(other -> other.type() == MeasurePopulationType.MEASUREOBSERVATION)
                        .filter(other ->
                                Objects.equals(other.getCriteriaReference(), observation.getCriteriaReference())
                                        && Objects.equals(other.expression(), observation.expression()))
                        .count()
                == 1;
    }

    /**
     * For a given non-subject based stratifier(s), do an ad-hoc function evaluation against group populations and
     * accumulate the results that will be subsequently added to the CQL evaluation result.
     *
     * <p>Supports two scenarios:
     * <ul>
     *   <li><b>Function expression</b>: CQL function takes each population resource as input, returns a value
     *       per resource. Used for resource-level stratification (e.g., age range per encounter).</li>
     *   <li><b>Scalar expression</b>: CQL expression returns a scalar value per subject (not a function).
     *       Falls back to subject-level stratification - the scalar value applies to all resources for that subject.</li>
     * </ul>
     */
    private CqlEvaluationResult processNonSubValueStratifiers(
            EvaluationResult evaluationResult,
            String subjectTypePart,
            GroupDef groupDef,
            StratifierDef stratifierDef,
            String measureUrl) {

        var evalResult = new CqlEvaluationResult();

        for (StratifierComponentDef componentDef : stratifierDef.components()) {
            processNonSubValueStratifier(
                    evaluationResult, subjectTypePart, groupDef, measureUrl, componentDef, evalResult);
        }
        return evalResult;
    }

    private void processNonSubValueStratifier(
            EvaluationResult evaluationResult,
            String subjectTypePart,
            GroupDef groupDef,
            String measureUrl,
            StratifierComponentDef componentDef,
            CqlEvaluationResult evalResult) {

        var stratifierExpression = componentDef.expression();

        // Check if this is a function expression
        // Per issue #909: Non-subject value stratifiers can now use BOTH:
        // - CQL functions (for resource-level stratification)
        // - Scalar expressions (for subject-level stratification)
        // If it's a scalar expression, skip function processing here;
        // the evaluation of a member then uses the result of the expression itself
        if (!isExpressionFunctionRef(stratifierExpression)) {
            logger.debug(
                    "Non-subject value stratifier expression '{}' is a scalar expression, "
                            + "skipping function processing for measure: {}",
                    stratifierExpression,
                    measureUrl);
            return;
        }

        // This message is kept for safety - should not be reached since we validated above
        final String exceptionMessageIfNotFunction = """
                Measure: '%s', Non-subject value stratifier expression '%s' must be a CQL function definition, but it is not.
                For non-boolean population basis, stratifier component criteria expressions must be
                CQL functions that take a parameter matching the population basis type.
                """.formatted(measureUrl, stratifierExpression);

        // Function expression: input parameter data for value stratifier functions
        // Exclude MEASUREOBSERVATION populations - they have function expressions that aren't in regular results
        var nonObservationPopulations = groupDef.populations().stream()
                .filter(pop -> pop.type() != MeasurePopulationType.MEASUREOBSERVATION)
                .toList();

        for (PopulationDef popDef : nonObservationPopulations) {

            // retrieve group.population results to input into valueStrat function
            final String populationExpressionName = popDef.expression();

            Optional<ExpressionResult> optExpressionResult =
                    tryGetExpressionResult(populationExpressionName, evaluationResult);

            if (optExpressionResult.isEmpty()) {
                throw new InternalErrorException("Expression result: %s is missing for measure %s"
                        .formatted(populationExpressionName, measureUrl));
            }
            final ExpressionResult expressionResult = optExpressionResult.get();
            final var resultsIter =
                    getResultIterable(populationExpressionName, evaluationResult, expressionResult, subjectTypePart);
            // make new expression name for uniquely extracting results
            // this is how the evaluation of a member finds it (Criteria population Id and Stratifier Expression)
            var expressionName = popDef.id() + "-" + stratifierExpression;
            final List<FunctionResultEntry> functionResults = new ArrayList<>();
            // Identity-keyed: these accumulate engine values whose hashCode walks the whole
            // element tree. See HashSetForFhirResourcesAndCqlTypes.
            final Set<Value> evaluatedResources = new HashSetForFhirResourcesAndCqlTypes<>();

            for (var result : resultsIter) {
                final ExpressionResult functionResult = evaluateNonSubValueStratifiersFunction(
                        stratifierExpression, getFunctionArguments(groupDef, result), exceptionMessageIfNotFunction);
                // Each entry pairs the input parameter passed to the stratifier function with the
                // heterogeneous CQL value the function returned. Iteration order is the order
                // populationDef results were iterated.
                functionResults.add(new FunctionResultEntry(result, functionResult.getValue()));
                var evaluated = functionResult.getEvaluatedResources();
                if (evaluated == null) {
                    throw new IllegalStateException("CQL function '" + stratifierExpression
                            + "' returned null evaluatedResources for measure: " + measureUrl);
                }
                evaluatedResources.addAll(evaluated);
            }
            // add to EvaluationResult
            addToEvaluationResult(
                    evalResult, expressionName, new FunctionResultAccumulator(functionResults), evaluatedResources);
        }
    }

    /**
     * Convert CQL evaluation result to QuantityDef.
     * <p/>
     * CQL evaluation can return Number, String, or CQL Quantity - never FHIR Quantities.
     *
     * @param result the CQL evaluation result
     * @return QuantityDef containing the numeric value
     * @throws InvalidRequestException if result cannot be converted to a number
     */
    private static QuantityDef convertCqlResultToQuantityDef(Value result) {
        if (result == null) {
            return null;
        }

        // Handle Number (most common case)
        if (result instanceof org.opencds.cqf.cql.engine.runtime.Integer integer) {
            return new QuantityDef(Double.parseDouble(integer.toString()));
        }

        if (result instanceof org.opencds.cqf.cql.engine.runtime.Long l) {
            return new QuantityDef(Double.parseDouble(l.toString()));
        }

        // Handle String with validation
        if (result instanceof org.opencds.cqf.cql.engine.runtime.String s) {
            try {
                return new QuantityDef(Double.parseDouble(s.getValue()));
            } catch (NumberFormatException e) {
                throw new InvalidRequestException("String is not a valid number: " + s, e);
            }
        }

        // TODO: Handle CQL Quantity if needed (org.opencds.cqf.cql.engine.runtime.Quantity)
        // For now, unsupported

        throw new InvalidRequestException("Cannot convert CQL result of type " + result.getClass() + " to QuantityDef. "
                + "Expected Number or String.");
    }

    private ExpressionResult evaluateMeasureObservationFunction(
            String functionExpression, List<Value> functionArguments, String exceptionMessageIfNotFunction) {

        final ExpressionResult expressionResult =
                executeCqlFunction(functionExpression, functionArguments, exceptionMessageIfNotFunction);

        validateObservationResult(functionArguments, expressionResult.getValue());

        return expressionResult;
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

    private ExpressionResult evaluateNonSubValueStratifiersFunction(
            String functionExpression, List<Value> functionArguments, String exceptionMessageIfNotFunction) {

        return executeCqlFunction(functionExpression, functionArguments, exceptionMessageIfNotFunction);
    }

    private ExpressionResult executeCqlFunction(
            String functionExpression, List<Value> functionArguments, String exceptionMessageIfNotFunction) {

        // A subject's item is often in several populations, and measures can share a function. Keyed by
        // reference because hashing a CQL value walks the whole resource.
        final Map<Object, ExpressionResult> resultsByArgument =
                functionResults.computeIfAbsent(functionExpression, k -> new IdentityHashMap<>());
        final Object argument = functionArguments.isEmpty() ? NO_ARGUMENT : functionArguments.get(0);
        final ExpressionResult previous = resultsByArgument.get(argument);
        if (previous != null) {
            return previous;
        }

        try {
            final ExpressionResult result = tryExecuteCqlFunction(functionExpression, functionArguments);
            resultsByArgument.put(argument, result);
            return result;

        } catch (RuntimeException exception) {
            if (exception.getMessage().contains(DOES_NOT_HAVE_FUNCTION)) {
                throw new InvalidRequestException(exceptionMessageIfNotFunction, exception);
            } else {
                throw new InvalidRequestException(
                        "CQL Exception while evaluating function: %s".formatted(functionExpression), exception);
            }
        }
    }

    /**
     * Execute a CQL function against the new CQL DSL passing in a function expression name and
     * zero or more arguments.
     *
     * @param functionExpression The name of the function expression
     * @param functionArguments Zero or more arguments to the function
     * @return ExpressionResults from CQL execution corresponding the function expression
     */
    private ExpressionResult tryExecuteCqlFunction(String functionExpression, List<Value> functionArguments) {

        final EvaluationFunctionRef evaluationFunctionRef =
                buildEvaluationFunctionRef(functionExpression, functionArguments);

        final Builder paramsBuilder = new Builder();
        paramsBuilder.library(libraryIdentifier, builder -> {
            builder.expressions(evaluationFunctionRef);
            return Unit.INSTANCE;
        });
        // Another time would change Now(), and make the engine drop what it has cached for this subject
        paramsBuilder.setEvaluationDateTime(engine.getState().getEvaluationZonedDateTime());

        final EvaluationResults evaluationResults = engine.evaluate(paramsBuilder.build());

        return evaluationResults.getOnlyResultOrThrow().get(evaluationFunctionRef);
    }

    private static EvaluationFunctionRef buildEvaluationFunctionRef(
            String criteriaExpression, List<Value> functionArguments) {
        return new EvaluationFunctionRef(criteriaExpression, null, functionArguments);
    }

    private static Optional<ExpressionResult> tryGetExpressionResult(
            String expressionName, EvaluationResult evaluationResult) {
        if (expressionName == null) {
            throw new InternalErrorException(
                    "PopulationDef criteria reference: expression name is missing for continuous variable observation");
        }

        if (evaluationResult == null) {
            return Optional.empty();
        }

        final Map<String, ExpressionResult> expressionResults = evaluationResult.getExpressionResults();

        if (!expressionResults.containsKey(expressionName)) {
            throw new InvalidRequestException(
                    "Could not find expression result for expression: %s. Available expressions: %s"
                            .formatted(expressionName, expressionResults.keySet()));
        }

        return Optional.of(evaluationResult.getExpressionResults().get(expressionName));
    }

    private static Iterable<?> getResultIterable(
            String expressionName,
            EvaluationResult evaluationResult,
            ExpressionResult expressionResult,
            String subjectTypePart) {
        return CqlExpressionValue.of(expressionName, expressionResult)
                .resolveForPopulation(subjectTypePart, evaluationResult);
    }

    private static List<Value> getFunctionArguments(GroupDef groupDef, Object result) {
        // CQL arguments must be a valid CQL Value
        if (!groupDef.isBooleanBasis() && result instanceof Value value) {
            return List.of(value);
        } else {
            return List.of();
        }
    }

    private static void validateObservationResult(List<Value> functionArguments, Value observationResult) {
        if (!(observationResult instanceof org.opencds.cqf.cql.engine.runtime.String
                || observationResult instanceof org.opencds.cqf.cql.engine.runtime.Integer)) {
            throw new IllegalArgumentException(
                    "continuous variable observation CQL \"MeasureObservation\" function result must be of type String or Integer but was: %s"
                            .formatted(
                                    functionArguments.size() > 1
                                            ? EvaluationResultFormatter.printValues(functionArguments)
                                            : EvaluationResultFormatter.printValue(functionArguments.get(0))));
        }
    }

    private static CqlEvaluationResult buildEvaluationResult(
            String expressionName, Object functionResults, Set<Value> evaluatedResources) {

        final var evaluationResultToReturn = new CqlEvaluationResult();

        evaluationResultToReturn.addExpressionResult(
                CqlExpressionValue.ofRaw(expressionName, functionResults, evaluatedResources));

        return evaluationResultToReturn;
    }

    private static void addToEvaluationResult(
            CqlEvaluationResult result, String expressionName, Object functionResults, Set<Value> evaluatedResources) {

        result.addExpressionResult(CqlExpressionValue.ofRaw(expressionName, functionResults, evaluatedResources));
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
