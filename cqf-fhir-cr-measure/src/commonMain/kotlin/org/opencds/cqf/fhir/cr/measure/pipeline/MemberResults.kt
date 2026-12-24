package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmStatic
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql

/** Where the pipeline gets its members' CQL results from, one member after another. */
fun interface MemberResults {

    /**
     * Gives each member its turn.
     *
     * @param evaluate makes a member's rows during its turn, which is when functions can be called.
     *   Errors that belong to no member come first, without a subject.
     * @param rows takes them when the turn is over. No CQL value gets this far.
     */
    fun forEach(evaluate: (SubjectCql) -> SubjectResult, rows: (SubjectResult) -> Unit)

    /** Sees what CQL returned for one member after another. */
    fun interface Observer {
        fun accept(cql: SubjectCql)
    }

    /**
     * Also shows [observer] what CQL returned for each member, before the pipeline decides which of
     * it counts in which population. Use this to write raw results elsewhere, such as for comparing
     * them with those of another system. What the pipeline makes of them stays the same.
     *
     * The observer gets a member again if a caller evaluates it again, such as when a failed task
     * is repeated.
     */
    fun onEach(observer: Observer): MemberResults = MemberResults { evaluate, rows ->
        forEach(
            { cql ->
                observer.accept(cql)
                evaluate(cql)
            },
            rows,
        )
    }

    companion object {
        /** Evaluates each member's CQL when the pipeline is ready for it. */
        @JvmStatic
        fun evaluatedBy(session: MeasureSession, subjectIds: Iterable<String?>): MemberResults =
            MemberResults { evaluate, rows ->
                session.evaluateEach(subjectIds, evaluate, rows)
            }

        /** Results from CQL that was evaluated earlier. Functions cannot be called for these. */
        @JvmStatic
        fun of(results: Collection<SubjectCql>): MemberResults = MemberResults { evaluate, rows ->
            results.forEach { rows(evaluate(it)) }
        }
    }
}
