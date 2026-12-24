package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic

enum class MeasureScoring(private val code: String, val display: String, val definition: String) {
    PROPORTION("proportion", "Proportion", "The measure score is defined using a proportion"),
    RATIO("ratio", "Ratio", "The measure score is defined using a ratio"),
    CONTINUOUSVARIABLE(
        "continuous-variable",
        "Continuous Variable",
        "The score is defined by a calculation of some quantity",
    ),
    COHORT("cohort", "Cohort", "The measure is a cohort definition");

    val system: String
        get() = "http://hl7.org/fhir/measure-scoring"

    fun toCode(): String = code

    companion object {
        /** Null if there is none with the code. */
        @JvmStatic
        fun fromCode(code: String?): MeasureScoring? = entries.firstOrNull { it.code == code }
    }
}
