package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic

enum class MeasureReportType(
    private val code: String,
    val display: String,
    val definition: String,
) {
    INDIVIDUAL(
        "individual",
        "Individual",
        "An individual report that provides information on the performance for a given measure with respect to a single patient",
    ),
    PATIENTLIST(
        "patient-list",
        "Patient List",
        "A patient list report that includes a listing of patients that satisfied each population criteria in the measure",
    ),
    SUBJECTLIST(
        "subject-list",
        "Subject List",
        "A subject list report that includes a listing of subjects that satisfied each population criteria in the measure.",
    ),
    SUMMARY(
        "summary",
        "Summary",
        "A summary report that returns the number of patients in each population criteria for the measure",
    ),
    DATACOLLECTION(
        "data-collection",
        "Data Collection",
        "A data collection report that contains data-of-interest for the measure.",
    );

    val system: String
        get() = "http://hl7.org/fhir/measure-report-type"

    fun toCode(): String = code

    companion object {
        /** Null if there is none with the code. */
        @JvmStatic
        fun fromCode(code: String?): MeasureReportType? = entries.firstOrNull { it.code == code }
    }
}
