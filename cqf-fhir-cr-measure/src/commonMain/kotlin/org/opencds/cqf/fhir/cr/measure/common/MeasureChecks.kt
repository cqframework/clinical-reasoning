package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.cqframework.cql.cql2elm.CqlCompilerException
import org.cqframework.cql.cql2elm.tracking.Trackable
import org.hl7.cql.model.ChoiceType
import org.hl7.cql.model.DataType
import org.hl7.cql.model.SimpleType
import org.hl7.elm.r1.ExpressionDef
import org.hl7.elm.r1.FunctionDef
import org.hl7.elm.r1.Library
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.Environment
import org.opencds.cqf.cql.engine.execution.Libraries
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION

private val logger = KotlinLogging.logger {}

private val OBSERVATION_TYPES = setOf("System.Any", "System.String", "System.Integer")

/**
 * Everything about a measure and its library that can be found out without a subject. Whatever
 * fails here would fail in the same way for each of them, so the measure is reported once and not
 * evaluated.
 */
class MeasureChecks(model: FhirModel) {

    private val types = ResultTypes(model)

    /**
     * Whether the library compiles, and its value sets can be expanded. Otherwise every subject
     * would fail, with errors that hide the cause.
     *
     * @return what is wrong, or null. A library that cannot be found is left for its evaluation to
     *   report, whose callers rely on the type of the exception.
     */
    fun checkLibrary(library: VersionedIdentifier, environment: Environment): EvaluationError? {
        val compileErrors = ArrayList<CqlCompilerException>()
        val compiled =
            try {
                environment.libraryManager!!.resolveLibrary(library, compileErrors).library
            } catch (_: RuntimeException) {
                return null
            }
        val compileError =
            compileErrors.firstOrNull { it.severity == CqlCompilerException.ErrorSeverity.Error }
        if (compileError != null) {
            return libraryError(library, compileError)
        }
        return try {
            for (valueSet in compiled?.valueSets?.def.orEmpty()) {
                val id = valueSet.id ?: continue
                environment.terminologyProvider!!.expand(
                    ValueSetInfo().withId(id).withVersion(valueSet.version)
                )
            }
            null
        } catch (e: RuntimeException) {
            libraryError(library, e)
        }
    }

    /** @param library compiled, or null if there is none and only the measure can be checked */
    fun check(measure: MeasureDef, library: Library?): CheckedMeasure =
        try {
            for (group in measure.groups) {
                ScoringPopulations.check(group)
                checkObservations(measure, group)
                if (library != null) {
                    checkPopulations(group, library)
                    checkFunctions(measure, group, library)
                    checkTypes(measure, group, library)
                }
            }
            if (library != null) {
                measure.sdes.forEach { checkSupplementalData(it, library) }
            }
            CheckedMeasure(measure, null)
        } catch (e: RuntimeException) {
            CheckedMeasure(
                measure,
                bindError("Exception for measure: ${measure.url}, Message: ${e.message}", e),
            )
        }

    private fun libraryError(library: VersionedIdentifier, cause: RuntimeException) =
        bindError("Exception for library: ${library.id}, Message: ${cause.message}", cause)

    private fun bindError(message: String, cause: RuntimeException): EvaluationError {
        logger.error(cause) { message }
        return EvaluationError(Stage.BIND, null, message)
    }

    private fun checkObservations(measure: MeasureDef, group: GroupDef) {
        val observations = group.getPopulationDefs(MEASUREOBSERVATION)
        check(observations.none { it.criteriaReference == null }) {
            "PopulationDef criteria reference is missing for continuous variable observation for measure: ${measure.url}"
        }
        if (
            group.measureScoring == MeasureScoring.RATIO &&
                observations.isNotEmpty() &&
                observations.size != 2
        ) {
            throw MeasureValidationException(
                "Ratio Continuous Variable requires 2 Measure Observations defined, you have: ${observations.size}"
            )
        }
        if (group.measureScoring == MeasureScoring.CONTINUOUSVARIABLE) {
            group.getSingle(MEASUREOBSERVATION)
        }
        for (observation in observations) {
            if (
                observation.aggregateMethod == null ||
                    observation.aggregateMethod == ContinuousVariableObservationAggregateMethod.N_A
            ) {
                throw MeasureValidationException(
                    "Measure observation '${observation.expression}' has no aggregate method, which '${group.measureScoring.toCode()}' scoring requires"
                )
            }
        }
    }

    /** Whether expressions are functions where the measure needs them to be, and only there. */
    private fun checkFunctions(measure: MeasureDef, group: GroupDef, library: Library) {
        for (observation in group.getPopulationDefs(MEASUREOBSERVATION)) {
            checkObservationFunction(group, observation.expression, library)
        }
        for (stratifier in group.stratifiers) {
            if (stratifier.isCriteriaStratifier) {
                checkNotFunction(measure, stratifier.expression, "CRITERIA", library)
                continue
            }
            for (component in stratifier.components) {
                if (stratifier.isNonSubjectValueStratifier) {
                    // A function of an item, or else an expression for the subject and so for all
                    // of its items
                    checkExists(measure, component.expression, library)
                } else {
                    checkNotFunction(
                        measure,
                        component.expression,
                        "VALUE (subject-based)",
                        library,
                    )
                }
            }
        }
    }

    private fun checkObservationFunction(group: GroupDef, expression: String?, library: Library) {
        val function =
            Libraries.resolveExpressionRef(expression, library) as? FunctionDef
                ?: throw MeasureValidationException(
                    "Measure observation $expression does not reference a function definition"
                )
        // An observation of the subject as a whole has no parameter
        check(group.isBooleanBasis || function.operand.isNotEmpty()) {
            "Measure observation criteria expression: $expression is missing a function parameter matching the population-basis"
        }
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

    private fun checkExists(measure: MeasureDef, expression: String?, library: Library) {
        check(!expression.isNullOrEmpty()) {
            "StratifierDef component expression is missing for measure: ${measure.url}."
        }
        try {
            Libraries.resolveExpressionRef(expression, library)
        } catch (e: RuntimeException) {
            throw StratifierExpressionNotFoundException(expression, measure.url, e)
        }
    }

    private fun checkNotFunction(
        measure: MeasureDef,
        expression: String?,
        stratifierType: String,
        library: Library,
    ) {
        if (
            !expression.isNullOrBlank() &&
                Libraries.resolveExpressionRef(expression, library) is FunctionDef
        ) {
            throw MeasureValidationException(
                "$stratifierType stratifier expression '$expression' must NOT be a CQL function definition for measure: ${measure.url}. " +
                    "Only NON_SUBJECT_VALUE stratifiers (non-boolean population basis with component criteria) " +
                    "should use CQL function definitions."
            )
        }
    }

    /** Otherwise nobody would count in such a population, which looks like a result. */
    private fun checkPopulations(group: GroupDef, library: Library) {
        for (population in group.populations) {
            if (population.type == MEASUREOBSERVATION) {
                continue
            }
            val expression = population.expression
            if (expression.isNullOrBlank()) {
                throw MeasureValidationException(
                    "Population '${population.type.toCode()}' has no criteria expression"
                )
            }
            if (findExpression(expression, library) == null) {
                throw MeasureValidationException(
                    "Population '${population.type.toCode()}' uses the expression '$expression', which its library does not define"
                )
            }
        }
    }

    /** Whether the types that CQL declares can be those that the measure needs. */
    private fun checkTypes(measure: MeasureDef, group: GroupDef, library: Library) {
        for (population in group.populations) {
            declaredType(population.expression, library)?.let {
                types.checkDeclaredItems(measure.url, group, population, it)
            }
        }
        for (stratifier in group.stratifiers) {
            if (stratifier.isCriteriaStratifier) {
                declaredType(stratifier.expression, library)?.let {
                    types.checkDeclaredCriteria(measure.url, group, stratifier, it)
                }
                continue
            }
            for (component in stratifier.components) {
                declaredType(component.expression, library)?.let {
                    types.checkDeclaredValue(measure.url, group, stratifier, component, it)
                }
            }
        }
    }

    private fun checkSupplementalData(sde: SdeDef, library: Library) {
        findExpression(sde.expression, library)
            ?: throw ExpressionResultNotFoundException("SDE", sde.expression)
    }

    /** @return null if there is no such expression, or it is a function */
    private fun declaredType(expression: String?, library: Library): DataType? =
        findExpression(expression, library)?.let { with(Trackable) { it.resultType } }

    private fun findExpression(expression: String?, library: Library): ExpressionDef? =
        library.statements?.def?.firstOrNull {
            it !is FunctionDef && it.name != null && it.name == expression
        }
}
