package org.opencds.cqf.fhir.cr.measure.common

/** Where the pipeline gets its measures' CQL results from, for one subject after another. */
interface SubjectCqlSource {

    /**
     * Finds out which measures can be evaluated. That is the same for every subject, so it comes
     * first.
     */
    fun check(): List<CheckedMeasure>

    /**
     * Evaluates the CQL of all the measures for a subject.
     *
     * @param subjectId a reference to a resource of any type, such as `Patient/123`
     * @param measures from [check]. Those that are not usable get no results.
     * @param use makes something of the results. Only until it returns can functions be called.
     */
    fun <T> evaluate(subjectId: String, measures: List<CheckedMeasure>, use: (SubjectCql) -> T): T
}
