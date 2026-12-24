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
import org.opencds.cqf.cql.engine.execution.ExpressionResult
import org.opencds.cqf.cql.engine.execution.Libraries
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.createIdentityHashMap

private val logger = KotlinLogging.logger {}

/**
 * Checks and calls the functions that measures apply to a subject's items: observations, and
 * stratifiers that give each item a value of its own. Bound to one library, for any number of
 * subjects.
 *
 * @param parameters to change to before a call, if the engine may have others by then
 */
internal class FunctionEvaluationHandler(
    private val engine: CqlEngine,
    private val library: VersionedIdentifier,
    private val parameters: Map<String, Value?>,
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

    /** For one subject, whose turn it has to be when they are called. */
    fun forSubject(): ItemFunctions = SubjectFunctions()

    private inner class SubjectFunctions : ItemFunctions {
        // Function name -> item -> result. An item is often in several populations, and measures
        // can share a function. Keyed by reference because hashing a CQL value walks the whole
        // resource.
        private val results = HashMap<String, MutableMap<Any, CqlExpressionValue>>()

        override fun isFunction(expression: String): Boolean =
            this@FunctionEvaluationHandler.isFunction(expression)

        override fun call(function: String, item: Any?): CqlExpressionValue =
            results
                .getOrPut(function) { createIdentityHashMap<Any, CqlExpressionValue>() }
                .getOrPut(item ?: NO_ARGUMENT) {
                    try {
                        CqlExpressionValue.of(function, evaluate(function, item))
                    } catch (e: RuntimeException) {
                        throw MeasureValidationException(
                            "CQL Exception while evaluating function: $function",
                            e,
                        )
                    }
                }
    }

    private fun evaluate(function: String, item: Any?): ExpressionResult? {
        // CQL arguments must be a valid CQL Value
        val ref = EvaluationFunctionRef(function, null, listOfNotNull(item as? Value))
        return engine
            .evaluate {
                library(library) { expressions(ref) }
                parameters = this@FunctionEvaluationHandler.parameters
                // Another time would change Now(), and make the engine drop what it has cached for
                // this subject
                evaluationDateTime = engine.state.evaluationZonedDateTime
            }
            .onlyResultOrThrow[ref]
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
        val OBSERVATION_TYPES = setOf("System.Any", "System.String", "System.Integer")

        /** Stands in for the argument of a function called without one. */
        val NO_ARGUMENT = Any()
    }
}
