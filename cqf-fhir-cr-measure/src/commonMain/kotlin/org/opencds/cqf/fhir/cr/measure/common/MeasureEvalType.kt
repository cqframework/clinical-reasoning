package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmStatic

/**
 * This enum represents the values defined inline for the reportType parameter of the Measure
 * $evaluate-measure operation.
 *
 * The values currently (as of R4) aren't bound to the same ValueSet as the MeasureReport type so
 * that's why this is defined separately. The intent is that they will bound to the same ValueSet in
 * the future.
 */
enum class MeasureEvalType(private val code: String, val display: String, val definition: String) {
    SUBJECT(
        "subject",
        "Subject",
        "An evaluation generating an individual report that provides information on the performance for a given measure with respect to a single subject",
    ),
    SUBJECTLIST(
        "subject-list",
        "Subject List",
        "An evaluation generating a subject list report that includes a listing of subjects that satisfied each population criteria in the measure.",
    ),
    PATIENT(
        "patient",
        "Patient",
        "An evaluation generating an individual report that provides information on the performance for a given measure with respect to a single patient",
    ),
    PATIENTLIST(
        "patient-list",
        "Patient List",
        "An evaluation generating a patient list report that includes a listing of patients that satisfied each population criteria in the measure",
    ),
    POPULATION(
        "population",
        "Population",
        "An evaluation generating a summary report that returns the number of subjects in each population criteria for the measure",
    );

    fun toCode(): String = code

    companion object {
        /** Null if there is none with the code. */
        @JvmStatic
        fun fromCode(code: String?): MeasureEvalType? = entries.firstOrNull { it.code == code }
    }
}
