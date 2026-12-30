package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

/** How a measure defines a supplemental data element. */
data class SdeDef(
    @get:JvmName("id") val id: String?,
    @get:JvmName("code") val code: ConceptDef?,
    @get:JvmName("expression") val expression: String?,
    @get:JvmName("description") val description: String?,
) : JvmSerializable {
    constructor(
        id: String?,
        code: ConceptDef?,
        expression: String?,
    ) : this(id, code, expression, null)
}
