package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.Boolean as CqlBoolean
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Code
import org.opencds.cqf.cql.engine.runtime.Decimal
import org.opencds.cqf.cql.engine.runtime.Integer
import org.opencds.cqf.cql.engine.runtime.Long as CqlLong
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.fhir.cr.measure.common.FhirModel
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException
import org.opencds.cqf.fhir.cr.measure.common.ResultTypes
import org.opencds.cqf.fhir.cr.measure.common.firstOf
import org.opencds.cqf.fhir.cr.measure.common.isFhirPrimitive
import org.opencds.cqf.fhir.cr.measure.common.isFhirType
import org.opencds.cqf.fhir.cr.measure.common.primitiveText
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.common.textOf
import org.opencds.cqf.fhir.cr.measure.common.typeName

/**
 * Reduces CQL results to the keys and text that rows hold. After this nothing in the pipeline
 * depends on the FHIR version, until a report is rendered.
 */
class FhirValues(internal val model: FhirModel) {

    /** What types the values can have. */
    internal val types = ResultTypes(model)

    /**
     * A value as strata and supplemental data show it.
     *
     * @param key the same for values that count as equal
     * @param resource set when the value is a resource
     */
    data class Described(val key: String, val text: String?, val resource: ClassInstance?)

    fun describe(value: Any?): Described =
        Described(key(value), text(value), (value as? ClassInstance)?.takeIf(model::isResource))

    /**
     * What an item of a population is counted by: the reference of a resource, and otherwise the
     * value as text.
     */
    fun itemKey(item: Any?): String? = (item as? ClassInstance)?.reference ?: item?.toString()

    /** Whether [itemKey] of the value identifies it wherever it occurs. */
    fun hasId(value: Any?): Boolean = (value as? ClassInstance)?.reference != null

    fun isResource(value: Any?): Boolean = value is ClassInstance && model.isResource(value)

    fun toJson(resource: ClassInstance): String = model.toJson(resource)

    private fun key(value: Any?): String =
        when {
            value is Code -> "code-${value.code}"
            value !is ClassInstance -> plainText(value)
            // ASSUMPTION: a stratifier or supplemental data element doesn't have different systems
            // with
            // the same code
            value.isFhirType("Coding") -> "coding-${value.textOf("code")}"
            value.isFhirType("CodeableConcept") -> "codeable-concept-${codeOfConcept(value)}"
            value.isFhirPrimitive -> "primitive-${value.primitiveText}"
            // Everything in it, because its text leaves out what rarely differs
            value.typeName in SHORTENED_TYPES -> value.toString()
            else ->
                text(value)
                    // Not the value itself, whose text can be long
                    ?: throw MeasureValidationException(
                        "found a null key for a value of type: ${value.typeName}"
                    )
        }

    private fun text(value: Any?): String? =
        when {
            value is Code -> value.code
            value is Iterable<*> && value.iterator().hasNext() ->
                value.take(MAX_LISTED_VALUES).joinToString(",") { text(it).toString() }
            value !is ClassInstance -> plainText(value)
            value.isFhirType("Coding") -> value.textOf("code")
            value.isFhirType("CodeableConcept") -> codeOfConcept(value)
            value.isFhirType("Identifier") -> value.textOf("value")
            value.isFhirPrimitive -> value.primitiveText
            model.isResource(value) -> value.reference
            else -> textOfElement(value) ?: value.toString()
        }

    /**
     * CQL's own text form of a value adds formatting, such as the quotes around a string. Subjects
     * with a null, or an empty list, are in a stratum of their own.
     */
    private fun plainText(value: Any?): String =
        when (value) {
            null -> "null"
            is CqlString -> value.value
            is CqlBoolean -> value.value.toString()
            is Integer -> value.value.toString()
            is CqlLong -> value.value.toString()
            is Decimal -> value.value.toString()
            is Iterable<*> -> if (value.iterator().hasNext()) value.toString() else "empty"
            else -> value.toString()
        }

    /** For the other types that stratifiers can return, or null if it has nothing to show. */
    private fun textOfElement(value: ClassInstance): String? =
        when {
            value.isFhirType("Quantity") -> quantity(value)
            value.isFhirType("Range") -> {
                val low = (value["low"] as? ClassInstance)?.let(::quantity)
                val high = (value["high"] as? ClassInstance)?.let(::quantity)
                if (low == null && high == null) null
                else "${low.orEmpty()} - ${high.orEmpty()}".trim()
            }
            value.isFhirType("Reference") -> value.textOf("reference") ?: value.textOf("display")
            else -> null
        }

    /** Such as `>= 5.0 mg`. */
    private fun quantity(value: ClassInstance): String? =
        value.textOf("value")?.let { number ->
            listOfNotNull(
                    value.textOf("comparator"),
                    number,
                    value.textOf("unit") ?: value.textOf("code"),
                )
                .joinToString(" ")
        }

    private fun codeOfConcept(concept: ClassInstance): String? =
        (concept.firstOf("coding") as? ClassInstance)?.textOf("code")

    private companion object {
        const val MAX_LISTED_VALUES = 5

        val SHORTENED_TYPES = setOf("Quantity", "Range", "Reference")
    }
}
