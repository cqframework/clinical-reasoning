package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName
import kotlin.jvm.JvmStatic
import org.cqframework.cql.shared.BigDecimal

/**
 * DO NOT CONVERT THIS TO A DATA CLASS! We must enforce instance equality, not value equality.
 * QuantityDef(2.0) and Quantity(2.0) are considered NOT EQUAL for Set comparison.
 *
 * FHIR-version-agnostic representation of a Quantity value. Used for continuous variable measure
 * scoring to avoid coupling to specific FHIR versions.
 *
 * Only stores the numeric value - unit, system, and code are not needed for scoring calculations.
 *
 * @see CodeDef
 * @see ConceptDef
 */
class QuantityDef(@get:JvmName("value") val value: Double?) {

    override fun toString(): String = "QuantityDef{value=$value}"

    companion object {
        @JvmStatic
        fun fromBigDecimal(value: BigDecimal): QuantityDef = QuantityDef(value.toDouble())
    }
}
