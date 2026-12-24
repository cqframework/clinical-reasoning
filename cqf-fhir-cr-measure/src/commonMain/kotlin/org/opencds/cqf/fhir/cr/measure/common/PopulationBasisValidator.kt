package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.cql.engine.runtime.Boolean as CqlBoolean
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType

private val logger = KotlinLogging.logger {}

private const val FHIR = "FHIR"
private const val SYSTEM = "System"
private const val BOOLEAN = "$SYSTEM.Boolean"

/**
 * CQL-5 scalar stratifier expressions (e.g. a list-returning `define` over strings) produce
 * engine-native primitive types, which are allowed for every FHIR version.
 */
private val SCALAR_TYPES =
    setOf(BOOLEAN, "$SYSTEM.String", "$SYSTEM.Integer", "$SYSTEM.Long", "$SYSTEM.Decimal")

/**
 * Validates group populations and stratifiers against population basis-es.
 *
 * Default implementations provide the full validation logic used by R4 and later FHIR versions.
 * Versions that do not support population basis (e.g. DSTU3) can override
 * [validateGroupPopulations] and [validateStratifiers] to no-op.
 *
 * Types are named as in CQL, such as `System.Boolean` and `FHIR.Encounter`.
 */
interface PopulationBasisValidator {

    /**
     * The types that values of a stratifier can have, besides CQL's scalar ones. For example
     * `FHIR.CodeableConcept`.
     */
    fun allowedStratifierValueTypes(): Set<String> = emptySet()

    /** Whether there is a resource type of the name in this FHIR version. */
    fun isResourceType(name: String): Boolean = false

    /** The type of an element of a list, which a FHIR version can name in more detail than CQL. */
    fun typeOf(value: ClassInstance): String = "$FHIR.${value.typeName}"

    fun validateGroupPopulations(
        measure: MeasureDef,
        group: GroupDef,
        results: CqlEvaluationResult,
    ) {
        group.populations.forEach { validatePopulation(measure.url, group, it, results) }
    }

    fun validateStratifiers(measure: MeasureDef, group: GroupDef, results: CqlEvaluationResult) {
        for (stratifier in group.stratifiers) {
            if (stratifier.isCriteriaStratifier) {
                validateCriteriaStratifier(measure.url, group, stratifier.expression, results)
            } else {
                stratifier.components.forEach {
                    validateValueStratifier(measure.url, group, stratifier, it.expression, results)
                }
            }
        }
    }

    private fun validatePopulation(
        url: String?,
        group: GroupDef,
        population: PopulationDef,
        results: CqlEvaluationResult,
    ) {
        val types = typesOf(results[population.expression]) ?: return
        val basis = group.populationBasis.code
        val expected =
            when {
                basis == "boolean" -> BOOLEAN
                basis != null && isResourceType(basis) -> "$FHIR.$basis"
                else -> return
            }
        val matching = types.filter { it == expected }
        if (matching.size != types.size) {
            throw MeasureValidationException(
                "group expression criteria results for expression: [${population.expression}] and scoring: [${group.measureScoring}] must fall within accepted types for population basis: [$basis] for Measure: [$url] due to mismatch between total result classes: ${simpleNames(types)} and matching result classes: ${simpleNames(matching)}"
            )
        }
    }

    private fun validateCriteriaStratifier(
        url: String?,
        group: GroupDef,
        expression: String?,
        results: CqlEvaluationResult,
    ) {
        val types = typesOf(results[expression]) ?: return
        val basis = group.populationBasis.code
        if (types.isEmpty()) {
            logger.warn { "Criteria-based stratifier results are empty for measure: $url" }
        } else if (types.none { it.matchesBasis(basis) }) {
            throw MeasureValidationException(
                "criteria-based stratifier is invalid for expression: [$expression] due to mismatch between population basis: [$basis] and result types: ${simpleNames(types)} for measure URL: $url"
            )
        }
    }

    private fun validateValueStratifier(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        expression: String?,
        results: CqlEvaluationResult,
    ) {
        val types = typesOf(results[expression]) ?: return
        val invalid = types.filter { it !in SCALAR_TYPES && it !in allowedStratifierValueTypes() }
        if (invalid.isEmpty()) {
            return
        }
        val names = simpleNames(invalid)
        throw InvalidStratifierExpressionTypeException(
            if (stratifier.stratifierType == MeasureStratifierType.NON_SUBJECT_VALUE)
                "non-subject value stratifier is invalid for expression: [$expression] with result types: $names for population basis: [${group.populationBasis.code}] for measure URL: $url. Expected a scalar or scalar-returning function"
            else
                "value stratifier is invalid for expression: [$expression] with result types: $names for measure URL: $url. Expected a scalar type"
        )
    }

    /** The types of the result or its elements, or null if there is no result. */
    private fun typesOf(result: CqlExpressionValue?): List<String>? {
        val raw = result?.raw ?: return null
        return when {
            result.isIterable ->
                result.nonNullValues().map { element ->
                    when (element) {
                        is ClassInstance -> typeOf(element)
                        is Interval -> "$SYSTEM.Interval"
                        is Value -> "$SYSTEM.${element.typeAsString}"
                        else -> element::class.simpleName.toString()
                    }
                }
            raw is ClassInstance -> listOf("$FHIR.${raw.typeName}")
            raw is CqlBoolean -> listOf(BOOLEAN)
            else -> emptyList()
        }
    }

    /**
     * FHIR primitive type codes are lowercase ("boolean", "string") but CQL's are uppercase
     * ("Boolean", "String"). Handle these explicitly to match only the valid lowercase FHIR codes
     * and reject invalid uppercase variants like "String" or "Boolean".
     */
    private fun String.matchesBasis(basis: String?): Boolean =
        when (this) {
            BOOLEAN -> basis == "boolean"
            "$SYSTEM.String" -> basis == "string"
            else -> basis == substringAfterLast('.')
        }

    private fun simpleNames(types: List<String>): List<String> =
        types.map { it.substringAfterLast('.') }.distinct()
}
