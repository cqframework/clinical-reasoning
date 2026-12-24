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

    /**
     * Also shows [observer] what CQL returned for each member, before the pipeline decides which of
     * it counts in which population. Use this to write raw results elsewhere, such as for comparing
     * them with those of another system. What the pipeline makes of them stays the same.
     *
     * The observer gets a member again if a caller evaluates it again, such as when a failed task
     * is repeated.
     */
    fun onEach(observer: SubjectResultsConsumer): MemberResults = MemberResults { member ->
        forEach { subjectId, results ->
            observer.accept(subjectId, results)
            member.accept(subjectId, results)
        }
    }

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
