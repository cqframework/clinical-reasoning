package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmStatic
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession
import org.opencds.cqf.fhir.cr.measure.common.SubjectResultsConsumer

/** Where the pipeline gets its members' CQL results from, one member after another. */
fun interface MemberResults {

    /**
     * @param member takes each member's subject reference, such as `Patient/123`, and results.
     *   Errors that belong to no member come first, with a null reference.
     */
    fun forEach(member: SubjectResultsConsumer)

    companion object {
        /** Evaluates each member's CQL when the pipeline is ready for it. */
        @JvmStatic
        fun evaluatedBy(session: MeasureSession, subjectIds: Iterable<String?>): MemberResults =
            MemberResults {
                session.evaluateEach(subjectIds, it)
            }

        /** Results from CQL that was evaluated earlier. */
        @JvmStatic
        fun of(
            results: CompositeEvaluationResultsPerMeasure,
            subjectIds: Collection<String>,
        ): MemberResults = MemberResults { results.forEachSubject(subjectIds, it) }
    }
}
