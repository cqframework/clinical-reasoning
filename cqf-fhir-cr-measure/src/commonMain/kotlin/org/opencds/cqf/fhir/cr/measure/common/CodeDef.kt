package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName

class CodeDef(
    @get:JvmName("system") val system: String?,
    @get:JvmName("version") val version: String?,
    @get:JvmName("code") val code: String?,
    @get:JvmName("display") val display: String?,
) : JvmSerializable {
    constructor(system: String?, code: String?) : this(system, null, code, null)
}

class ConceptDef(codes: List<CodeDef>, @get:JvmName("text") val text: String?) : JvmSerializable {

    @get:JvmName("codes") val codes: List<CodeDef> = codes.immutableCopy()

    val isEmpty: Boolean
        get() = codes.isEmpty()

    fun first(): CodeDef =
        codes.firstOrNull()
            ?: throw IllegalStateException("No codes in this concept, so can't return first()")
}
