package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.hl7.cql.model.ChoiceType
import org.hl7.cql.model.ClassType
import org.hl7.cql.model.DataType
import org.hl7.cql.model.IntervalType
import org.hl7.cql.model.ListType
import org.hl7.cql.model.NamedType
import org.opencds.cqf.cql.engine.runtime.Boolean as CqlBoolean
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType

private val logger = KotlinLogging.logger {}

private const val FHIR = "FHIR."
private const val SYSTEM = "System."
private const val BOOLEAN = "${SYSTEM}Boolean"
private const val STRING = "${SYSTEM}String"

private val SCALARS =
    setOf(
        BOOLEAN,
        STRING,
        "${SYSTEM}Integer",
        "${SYSTEM}Long",
        "${SYSTEM}Decimal",
        "${SYSTEM}Code",
        "${FHIR}CodeableConcept",
        "${FHIR}Coding",
        "${FHIR}Quantity",
        "${FHIR}Range",
        "${FHIR}Reference",
    )

/**
 * The types that CQL can return for what a measure uses it as. A population consists of its group's
 * population basis, as does a criteria stratifier, and any other stratifier has scalar values.
 *
 * CQL declares what an expression returns, so [MeasureChecks] finds most mistakes before any
 * subject is evaluated. It only rejects what can never be right. A choice, or a type that others
 * derive from, is only decided by the results.
 */
internal class ResultTypes(private val model: FhirModel) {

    // What CQL declares

    fun checkDeclaredItems(
        url: String?,
        group: GroupDef,
        population: PopulationDef,
        declared: DataType,
    ) {
        val item = itemType(group)
        if (model.hasPopulationBasis() && item != null && !canBe(item, declared, inList = false)) {
            throw wrongItems(url, group, population, names(declared), emptyList())
        }
    }

    fun checkDeclaredCriteria(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        declared: DataType,
    ) {
        val item = if (group.populationBasis.code == "string") STRING else itemType(group)
        if (model.hasPopulationBasis() && item != null && !canBe(item, declared, inList = false)) {
            throw wrongCriteria(url, group, stratifier, names(declared))
        }
    }

    fun checkDeclaredValue(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        component: StratifierComponentDef,
        declared: DataType,
    ) {
        if (model.hasPopulationBasis() && isResource(declared)) {
            throw wrongValue(url, group, stratifier, component, names(declared))
        }
    }

    /** Whether any value of the declared type passes [checkItems]. */
    private fun canBe(item: String, declared: DataType, inList: Boolean): Boolean =
        when (declared) {
            is ListType -> !inList && canBe(item, declared.elementType, inList = true)
            is ChoiceType -> declared.types.any { canBe(item, it, inList) }
            is NamedType -> {
                val name = declared.name
                when {
                    name == item || name == "${SYSTEM}Any" -> true
                    name.startsWith(SYSTEM) -> !inList && name != BOOLEAN
                    // Types of other models are profiles, whose values are resources
                    else -> item != BOOLEAN && !isResource(declared)
                }
            }
            else -> !inList
        }

    private fun isResource(declared: DataType): Boolean =
        when (declared) {
            is ListType -> isResource(declared.elementType)
            is ChoiceType -> declared.types.all(::isResource)
            is ClassType ->
                declared.name.startsWith(FHIR) && model.isResourceType(simpleName(declared.name))
            else -> false
        }

    private fun names(declared: DataType): List<String> =
        when (declared) {
            is ListType -> names(declared.elementType)
            is ChoiceType -> declared.types.flatMap(::names)
            is IntervalType -> listOf("Interval")
            is NamedType -> listOf(declared.name)
            else -> listOf("Tuple")
        }

    // What CQL returned

    /** @param result of the population's criteria */
    fun checkItems(
        url: String?,
        group: GroupDef,
        population: PopulationDef,
        result: CqlExpressionValue?,
    ) {
        val item = itemType(group)
        if (!model.hasPopulationBasis() || item == null) {
            return
        }
        val types = valuesOf(result).map(::typeOf)
        val matching = types.filter { it == item }
        if (matching.size != types.size) {
            throw wrongItems(url, group, population, types, matching)
        }
    }

    fun checkCriteria(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        result: CqlExpressionValue?,
    ) {
        if (!model.hasPopulationBasis()) {
            return
        }
        val types = valuesOf(result).map(::typeOf)
        if (types.isEmpty()) {
            logger.debug { "Criteria-based stratifier results are empty for measure: $url" }
        } else if (types.none { matchesBasis(it, group.populationBasis.code) }) {
            throw wrongCriteria(url, group, stratifier, types)
        }
    }

    fun checkValue(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        component: StratifierComponentDef,
        result: CqlExpressionValue?,
    ) {
        if (!model.hasPopulationBasis()) {
            return
        }
        val invalid = valuesOf(result).filterNot(::isScalar).map(::typeOf)
        if (invalid.isNotEmpty()) {
            throw wrongValue(url, group, stratifier, component, invalid)
        }
    }

    /**
     * The values whose type matters. Any single value that is not of FHIR or a boolean is taken as
     * it is.
     */
    private fun valuesOf(result: CqlExpressionValue?): List<Any> =
        if (
            result != null &&
                (result.isIterable || result.raw is ClassInstance || result.raw is CqlBoolean)
        )
            result.nonNullValues()
        else emptyList()

    private fun typeOf(value: Any): String =
        when (value) {
            is ClassInstance -> FHIR + value.typeName
            is Interval -> "${SYSTEM}Interval"
            is Value -> SYSTEM + value.typeAsString
            else -> SYSTEM + value::class.simpleName
        }

    private fun isScalar(value: Any): Boolean =
        typeOf(value) in SCALARS || value is ClassInstance && value.isFhirPrimitive

    // What a measure asks for

    /** What populations consist of, or null if that is not checked, such as for dates. */
    private fun itemType(group: GroupDef): String? {
        val basis = group.populationBasis.code
        return when {
            group.isBooleanBasis -> BOOLEAN
            basis != null && model.isResourceType(basis) -> FHIR + basis
            else -> null
        }
    }

    /** FHIR's codes for primitive types are in lower case, unlike the names of CQL's types. */
    private fun matchesBasis(type: String, basis: String?): Boolean =
        when (type) {
            BOOLEAN -> basis == "boolean"
            STRING -> basis == "string"
            else -> basis == simpleName(type)
        }

    private fun simpleName(type: String): String = type.substringAfterLast('.')

    private fun simpleNames(types: List<String>): List<String> = types.map(::simpleName).distinct()

    private fun wrongItems(
        url: String?,
        group: GroupDef,
        population: PopulationDef,
        types: List<String>,
        matching: List<String>,
    ) =
        MeasureValidationException(
            "group expression criteria results for expression: [${population.expression}] and scoring: [${group.measureScoring}] must fall within accepted types for population basis: [${group.populationBasis.code}] for Measure: [$url] due to mismatch between total result classes: ${simpleNames(types)} and matching result classes: ${simpleNames(matching)}"
        )

    private fun wrongCriteria(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        types: List<String>,
    ) =
        MeasureValidationException(
            "criteria-based stratifier is invalid for expression: [${stratifier.expression}] due to mismatch between population basis: [${group.populationBasis.code}] and result types: ${simpleNames(types)} for measure URL: $url"
        )

    private fun wrongValue(
        url: String?,
        group: GroupDef,
        stratifier: StratifierDef,
        component: StratifierComponentDef,
        types: List<String>,
    ): InvalidStratifierExpressionTypeException {
        val expression = component.expression
        val names = simpleNames(types)
        return InvalidStratifierExpressionTypeException(
            if (stratifier.stratifierType == MeasureStratifierType.NON_SUBJECT_VALUE)
                "non-subject value stratifier is invalid for expression: [$expression] with result types: $names for population basis: [${group.populationBasis.code}] for measure URL: $url. Expected a scalar or scalar-returning function"
            else
                "value stratifier is invalid for expression: [$expression] with result types: $names for measure URL: $url. Expected a scalar type"
        )
    }
}
