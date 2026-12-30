package org.opencds.cqf.fhir.cr.measure.common

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Date
import org.opencds.cqf.cql.engine.runtime.DateTime
import org.opencds.cqf.cql.engine.runtime.Decimal
import org.opencds.cqf.cql.engine.runtime.List as CqlList
import org.opencds.cqf.cql.engine.runtime.Precision
import org.opencds.cqf.cql.engine.runtime.String as CqlString
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.ChronoField
import org.opencds.cqf.cql.engine.util.toPaddedString

// What the pipeline reads from FHIR values as CQL returns them, which have the names and structure
// that the FHIR specification gives them. That is the same for all versions as far as it goes here.

const val FHIR_MODEL_URI = "http://hl7.org/fhir"

private val PRIMITIVE_ELEMENTS = setOf("id", "extension", "value")

internal val ClassInstance.isFhir: Boolean
    get() = type.getNamespaceURI() == FHIR_MODEL_URI

internal val ClassInstance.typeName: String
    get() = type.getLocalPart()

internal fun ClassInstance.isFhirType(name: String): Boolean = isFhir && typeName == name

/**
 * A code, a date and so on. The names of primitive types start in lower case, except those that the
 * model gives to codes with a fixed set of values, such as AdministrativeGender.
 */
internal val ClassInstance.isFhirPrimitive: Boolean
    get() =
        isFhir &&
            (typeName.first().isLowerCase() ||
                has("value") &&
                    this["value"] !is ClassInstance &&
                    elements.keys.all { it in PRIMITIVE_ELEMENTS })

/** The value of a FHIR primitive as FHIR writes it, or null if it has none. */
internal val ClassInstance.primitiveText: String?
    get() =
        when (val value = this["value"]) {
            null -> null
            is CqlString -> value.value
            is Decimal -> value.value.toPlainString()
            is DateTime -> value.fhirText()
            is Date -> value.fhirText()
            else -> value.toString()
        }

/** The text of an element that is a FHIR primitive. */
internal fun ClassInstance.textOf(element: String): String? =
    when (val value = this[element]) {
        null -> null
        is ClassInstance -> value.primitiveText
        is CqlString -> value.value
        else -> value.toString()
    }

/** The first of the values of an element, which can be a list. */
internal fun ClassInstance.firstOf(element: String): Value? =
    this[element].let { if (it is CqlList) it.firstOrNull() else it }

/** Such as `Encounter/1`, or null for anything without an id. */
internal val ClassInstance.reference: String?
    get() = if (isFhir) textOf("id")?.let { "$typeName/$it" } else null

/**
 * Whether it is a resource in any FHIR version, for comparing values, where the version makes no
 * difference. Ask [FhirModel.isResource] where it does.
 */
internal val ClassInstance.isAnyResource: Boolean
    get() = isFhir && typeName in RESOURCE_TYPES

private fun Date.fhirText(): String =
    dateText(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), precision)

/** FHIR has no times of only an hour. */
private fun DateTime.fhirText(): String {
    val day =
        dateText(dateTime.getYear(), dateTime.getMonthValue(), dateTime.getDayOfMonth(), precision)
    if (precision.toDateTimeIndex() <= Precision.DAY.toDateTimeIndex()) {
        return day
    }
    var time = "${dateTime.getHour().toPaddedString(2)}:${dateTime.getMinute().toPaddedString(2)}"
    if (precision.toDateTimeIndex() >= Precision.SECOND.toDateTimeIndex()) {
        time += ":${dateTime.getSecond().toPaddedString(2)}"
    }
    if (precision == Precision.MILLISECOND) {
        time += ".${dateTime.get(ChronoField.MILLI_OF_SECOND).toPaddedString(3)}"
    }
    return "${day}T$time${dateTime.getOffset().getId()}"
}

private fun dateText(year: Int, month: Int, day: Int, precision: Precision): String {
    val parts = mutableListOf(year.toPaddedString(4))
    if (precision != Precision.YEAR) {
        parts += month.toPaddedString(2)
        if (precision != Precision.MONTH) {
            parts += day.toPaddedString(2)
        }
    }
    return parts.joinToString("-")
}
