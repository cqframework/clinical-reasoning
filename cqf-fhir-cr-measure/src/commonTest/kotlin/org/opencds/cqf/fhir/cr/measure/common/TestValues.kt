package org.opencds.cqf.fhir.cr.measure.common

import org.cqframework.cql.shared.BigDecimal
import org.cqframework.cql.shared.QName
import org.opencds.cqf.cql.engine.runtime.Boolean as CqlBoolean
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Decimal
import org.opencds.cqf.cql.engine.runtime.Integer
import org.opencds.cqf.cql.engine.runtime.List as CqlList
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.cql.engine.runtime.Value

// CQL values without a FHIR library to make them. FhirValuesContractTest, which has one, checks
// that
// CQL evaluation really makes them like this.

/** The CQL value for one of Kotlin's. Anything else stays what it is. */
fun cql(value: Any?): Any? = if (value is Value?) value else cqlOrNull(value) ?: value

private fun cqlOrNull(value: Any): Value? =
    when (value) {
        is String -> CqlString(value)
        is Boolean -> CqlBoolean(value)
        is Int -> Integer(value)
        is List<*> -> CqlList(value.map { cql(it) as Value? })
        else -> null
    }

fun decimal(text: String): Decimal = Decimal(BigDecimal(text))

/** Elements are values, or the text of FHIR strings. */
fun fhir(type: String, vararg elements: Pair<String, Any?>): ClassInstance =
    ClassInstance(
        QName(FHIR_MODEL_URI, type),
        elements.associate { (name, value) ->
            name to
                if (value is String) primitive("string", CqlString(value)) else cql(value) as Value?
        },
    )

/** Has all the elements of its type, of which most have no value. */
fun primitive(type: String, value: Value?): ClassInstance =
    ClassInstance(
        QName(FHIR_MODEL_URI, type),
        mapOf("id" to null, "extension" to null, "value" to value),
    )

fun encounter(id: String?): ClassInstance = fhir("Encounter", "id" to id)

/** Knows all resource types, and writes only their references. */
object TestModel : FhirModel {
    override fun isResource(value: ClassInstance): Boolean = value.isAnyResource

    override fun isResourceType(name: String): Boolean = name in RESOURCE_TYPES

    override fun hasPopulationBasis(): Boolean = true

    override fun encodeEvidence(evidence: SupportingEvidenceDef, result: Any?): String? = null

    override fun toJson(resource: ClassInstance): String = "JSON of ${resource.reference}"
}
