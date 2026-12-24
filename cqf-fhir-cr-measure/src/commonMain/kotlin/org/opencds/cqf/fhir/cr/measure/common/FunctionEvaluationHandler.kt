package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.cqframework.cql.cql2elm.tracking.Trackable
import org.hl7.cql.model.ChoiceType
import org.hl7.cql.model.DataType
import org.hl7.cql.model.SimpleType
import org.hl7.elm.r1.ExpressionDef
import org.hl7.elm.r1.FunctionDef
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.EvaluationFunctionRef
import org.opencds.cqf.cql.engine.execution.EvaluationResult
import org.opencds.cqf.cql.engine.execution.ExpressionResult
import org.opencds.cqf.cql.engine.execution.Libraries
import org.opencds.cqf.cql.engine.runtime.Integer
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.createIdentityHashMap

private val logger = KotlinLogging.logger {}

/**
 * Applies the functions of a measure to a subject's items: observations, and stratifiers that give
 * each item a value of its own. Bound to one library, for any number of subjects.
 */
internal class FunctionEvaluationHandler(
    private val engine: CqlEngine,
    private val library: VersionedIdentifier,
) {
    // The same for every subject, so resolved once
    private val expressionDefs = HashMap<String, ExpressionDef>()

    fun canResolveLibrary(): Boolean =
        try {
            engine.environment.resolveLibrary(library) != null
        } catch (e: RuntimeException) {
            logger.debug(e) { "Could not resolve library ${library.id}" }
            false
        }

    /**
     * Checks that the measure's expressions are what it uses them as, which is the same for every
     * subject.
     */
    fun bind(measure: MeasureDef) {
        for (group in measure.groups) {
            group.stratifiers.forEach { validateStratifier(measure.url, it) }
            observationsOf(group).forEach { validateObservation(measure.url, group, it) }
        }
    }

    private fun observationsOf(group: GroupDef): List<PopulationDef> =
        group.getPopulationDefs(MeasurePopulationType.MEASUREOBSERVATION)

    private fun validateObservation(
        measureUrl: String?,
        group: GroupDef,
        observation: PopulationDef,
    ) {
        // We screwed up building the PopulationDef, somehow
        checkNotNull(observation.criteriaReference) {
            "PopulationDef criteria reference is missing for continuous variable observation for measure: $measureUrl"
        }
        val expression = observation.expression
        val function =
            resolveExpression(expression) as? FunctionDef
                ?: throw MeasureValidationException(
                    "Measure observation $expression does not reference a function definition"
                )
        // subject based observations don't have a parameter to pass in
        check(group.isBooleanBasis || function.operand.isNotEmpty()) {
            "Measure observation criteria expression: $expression is missing a function parameter matching the population-basis"
        }
        // Only finds what cannot be right, because results can be more specific than what is
        // declared
        val declared = with(Trackable) { function.resultType }
        if (declared != null && !canBeObservation(declared)) {
            throw MeasureValidationException(
                "continuous variable observation CQL \"${function.name}\" function result must be of type String or Integer but is declared as: $declared"
            )
        }
    }

    private fun canBeObservation(type: DataType): Boolean =
        when (type) {
            is ChoiceType -> type.types.any(::canBeObservation)
            is SimpleType -> type.name in OBSERVATION_TYPES
            else -> false
        }

    /**
     * Only stratifiers with a value for each item can use functions. For those, a component is
     * either a function of an item, or an expression for the subject and so for all of its items.
     */
    private fun validateStratifier(measureUrl: String?, stratifier: StratifierDef) {
        if (stratifier.isCriteriaStratifier) {
            validateNotFunction(measureUrl, stratifier.expression, "CRITERIA")
        } else if (!stratifier.isNonSubjectValueStratifier) {
            stratifier.components.forEach {
                validateNotFunction(measureUrl, it.expression, "VALUE (subject-based)")
            }
        } else {
            for (component in stratifier.components) {
                val expression = component.expression
                // We screwed up defining component correctly
                check(!expression.isNullOrEmpty()) {
                    "StratifierDef component expression is missing for measure: $measureUrl."
                }
                try {
                    isFunction(expression)
                } catch (e: Exception) {
                    throw StratifierExpressionNotFoundException(expression, measureUrl, e)
                }
            }
        }
    }

    private fun validateNotFunction(measureUrl: String?, expression: String?, type: String) {
        if (!expression.isNullOrBlank() && isFunction(expression)) {
            throw MeasureValidationException(
                "$type stratifier expression '$expression' must NOT be a CQL function definition for measure: $measureUrl. " +
                    "Only NON_SUBJECT_VALUE stratifiers (non-boolean population basis with component criteria) " +
                    "should use CQL function definitions."
            )
        }
    }

    /** @param results of the library's expressions for the subject */
    fun forSubject(results: EvaluationResult, subjectType: String) =
        SubjectFunctions(results, subjectType)

    /** Applies functions to the items of one subject. */
    inner class SubjectFunctions(
        private val results: EvaluationResult,
        private val subjectType: String,
    ) {
        // Function name -> argument -> result. An item is often in several populations, and
        // measures
        // can share a function. Keyed by reference because hashing a CQL value walks the whole
        // resource.
        private val functionResults = HashMap<String, MutableMap<Any, ExpressionResult>>()

        /**
         * @return function results for the measure. They are kept apart from those of other
         *   measures, which can give their results the same names while keeping different items.
         */
        fun evaluate(measure: MeasureDef): List<CqlEvaluationResult> = buildList {
            for (group in measure.groups) {
                observationsOf(group).forEach { add(observe(measure, group, it)) }
                group.stratifiers
                    .filter { it.isNonSubjectValueStratifier }
                    .forEach { add(stratify(measure.url, group, it)) }
            }
        }

        /**
         * The observations of a population's items, under a name that the evaluation of a member
         * knows.
         */
        private fun observe(
            measure: MeasureDef,
            group: GroupDef,
            observation: PopulationDef,
        ): CqlEvaluationResult {
            val evaluated = CqlEvaluationResult()
            val population =
                group.populations.firstOrNull { it.id == observation.criteriaReference }
            val criteriaItems = itemsOf(population?.expression)
            val items =
                if (population != null && isNamedOnce(measure, observation))
                    SubjectMembership.classify(group, subjectType, CqlEvaluationResult(results))
                        .itemsToObserve(group, population, criteriaItems)
                else criteriaItems
            if (items == null) {
                return evaluated
            }

            val function = observation.expression!!
            val entries = ArrayList<ObservationEntry>()
            val evaluatedResources = EvaluatedResources()
            for (item in items) {
                val arguments = argumentsFor(group, item)
                val result =
                    call(function, arguments) {
                        "Measure: '${measure.url}', MeasureObservation population expression '$function' must be a CQL function\n" +
                            "definition, but it is not. For non-boolean population basis, stratifier component\n" +
                            "criteria expressions must be \"\n" +
                            "CQL functions that take a parameter matching the population basis type.\n"
                    }
                entries += ObservationEntry(item, toQuantity(result.value, arguments))
                evaluatedResources += result.resources.orEmpty()
            }
            evaluated.addExpressionResult(
                CqlExpressionValue.ofRaw(
                    "${observation.criteriaReference}-$function",
                    ObservationAccumulator(entries),
                    evaluatedResources.distinct,
                )
            )
            return evaluated
        }

        /**
         * Whether no other observation in the measure stores its results under the same name. If
         * one does, both read the first set of results, so those must cover every item and not only
         * the ones that the first group keeps.
         */
        private fun isNamedOnce(measure: MeasureDef, observation: PopulationDef): Boolean =
            measure.groups
                .flatMap { observationsOf(it) }
                .count {
                    it.criteriaReference == observation.criteriaReference &&
                        it.expression == observation.expression
                } == 1

        /**
         * The value that each function gives to the items of each population. A component that is
         * not a function has one value for the subject, which the evaluation of a member takes from
         * the results of the expression itself.
         */
        private fun stratify(
            measureUrl: String?,
            group: GroupDef,
            stratifier: StratifierDef,
        ): CqlEvaluationResult {
            val evaluated = CqlEvaluationResult()
            for (component in stratifier.components) {
                val function = component.expression!!
                if (!isFunction(function)) {
                    continue
                }
                for (population in group.populations) {
                    // Observations are functions themselves, which have no results of their own
                    if (population.type == MeasurePopulationType.MEASUREOBSERVATION) {
                        continue
                    }
                    val entries = ArrayList<FunctionResultEntry>()
                    val evaluatedResources = EvaluatedResources()
                    for (item in itemsOf(population.expression)) {
                        val result =
                            call(function, argumentsFor(group, item)) {
                                "Measure: '$measureUrl', Non-subject value stratifier expression '$function' must be a CQL function definition, but it is not.\n" +
                                    "For non-boolean population basis, stratifier component criteria expressions must be\n" +
                                    "CQL functions that take a parameter matching the population basis type.\n"
                            }
                        entries += FunctionResultEntry(item, result.value)
                        evaluatedResources +=
                            checkNotNull(result.resources) {
                                "CQL function '$function' returned null evaluatedResources for measure: $measureUrl"
                            }
                    }
                    evaluated.addExpressionResult(
                        CqlExpressionValue.ofRaw(
                            "${population.id}-$function",
                            FunctionResultAccumulator(entries),
                            evaluatedResources.distinct,
                        )
                    )
                }
            }
            return evaluated
        }

        @Suppress("DEPRECATION")
        private val ExpressionResult.resources: Set<Value?>?
            get() = evaluatedResources

        /** What the criteria of a population returned for the subject. */
        private fun itemsOf(expression: String?): Iterable<Any?> {
            checkNotNull(expression) {
                "PopulationDef criteria reference: expression name is missing for continuous variable observation"
            }
            val expressionResults = results.expressionResults
            val result =
                expressionResults[expression]
                    ?: throw MeasureValidationException(
                        "Could not find expression result for expression: $expression. Available expressions: ${expressionResults.keys}"
                    )
            return CqlExpressionValue.of(expression, result)
                .resolveForPopulation(subjectType, results)
        }

        private fun argumentsFor(group: GroupDef, item: Any?): List<Value> =
            if (!group.isBooleanBasis && item is Value) listOf(item) else emptyList()

        /** CQL can only return a string or an integer here, and never a FHIR Quantity. */
        private fun toQuantity(result: Value?, arguments: List<Value>): QuantityDef =
            when (result) {
                is Integer -> QuantityDef(result.value.toDouble())
                is CqlString ->
                    QuantityDef(
                        result.value.toDoubleOrNull()
                            ?: throw MeasureValidationException(
                                "String is not a valid number: $result"
                            )
                    )
                else ->
                    throw IllegalArgumentException(
                        "continuous variable observation CQL \"MeasureObservation\" function result must be of type String or Integer but was: ${EvaluationResultFormatter.printValues(arguments)}"
                    )
            }

        private fun call(
            function: String,
            arguments: List<Value>,
            messageIfNotFunction: () -> String,
        ): ExpressionResult {
            val resultsByArgument =
                functionResults.getOrPut(function) {
                    createIdentityHashMap<Any, ExpressionResult>()
                }
            return resultsByArgument.getOrPut(arguments.firstOrNull() ?: NO_ARGUMENT) {
                try {
                    val ref = EvaluationFunctionRef(function, null, arguments)
                    engine
                        .evaluate {
                            library(library) { expressions(ref) }
                            // Another time would change Now(), and make the engine drop what it
                            // has cached for this subject
                            evaluationDateTime = engine.state.evaluationZonedDateTime
                        }
                        .onlyResultOrThrow[ref]!!
                } catch (e: RuntimeException) {
                    throw MeasureValidationException(
                        if (e.message.orEmpty().contains(DOES_NOT_HAVE_FUNCTION))
                            messageIfNotFunction()
                        else "CQL Exception while evaluating function: $function",
                        e,
                    )
                }
            }
        }
    }

    private fun isFunction(expression: String): Boolean =
        resolveExpression(expression) is FunctionDef

    /**
     * This method assumes that the CqlEngine has already been initialized for the given
     * librar(y/ies).
     */
    private fun resolveExpression(name: String?): ExpressionDef {
        if (name.isNullOrBlank()) {
            throw MeasureValidationException("Expression name is null or blank")
        }
        return expressionDefs.getOrPut(name) {
            val resolved =
                engine.environment.resolveLibrary(library)
                    ?: throw MeasureValidationException("Could not resolve CQL library: $library")
            Libraries.resolveExpressionRef(name, resolved)
        }
    }

    private companion object {
        const val DOES_NOT_HAVE_FUNCTION = "does not have function"

        val OBSERVATION_TYPES = setOf("System.Any", "System.String", "System.Integer")

        /** Stands in for the argument of a function called without one. */
        val NO_ARGUMENT = Any()
    }
}

/**
 * The resources that the calls of a function read. The calls for a subject's items mostly read the
 * same instances, for which looking up the instance is enough. That saves making the key of a
 * resource again for every item.
 */
internal class EvaluatedResources {
    private val instances = createIdentityHashMap<Any, Boolean>()

    /** Without other instances of the same resource, in the order in which they were first read. */
    val distinct = CqlValueSet<Value?>()

    operator fun plusAssign(resources: Set<Value?>) {
        for (resource in resources) {
            if (resource == null || instances.put(resource, true) == null) {
                distinct += resource
            }
        }
    }
}
