package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmStatic
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure
import org.opencds.cqf.fhir.cr.measure.common.FhirModel
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator

/**
 * Measure evaluation as a flow of rows. A batch of members goes in, and every member is evaluated
 * against every measure of the plan, one member at a time:
 * ```
 * members ─ evaluate ─ rows ─┬─ individuals ─────────── score ─ report for each member and measure
 *                            └─ aggregate ─ (merge) ─── score ─ report for each measure
 * ```
 *
 * An individual report leaves the flow early, with only its member's rows. All other reports need
 * the rows of every member, but only as totals, and nothing is kept of a member once its rows have
 * been added to those. One member, or one measure, is a batch of one.
 *
 * Rows and totals are serializable, so a cohort can be divided between processes.
 *
 * @param model of the FHIR version of the CQL results, which are reduced to rows that no longer
 *   depend on it
 */
class MeasurePipeline(
    model: FhirModel,
    private val plan: EvaluationPlan,
    validator: PopulationBasisValidator,
    evidenceEncoder: EvidenceEncoder,
) {
    private val evaluator = MemberEvaluator(model, validator, plan, evidenceEncoder)

    /** Takes the rows of one member after another. */
    fun interface RowConsumer {
        fun accept(rows: SubjectResult)
    }

    /** Takes scores for the measures of the plan, in its order. */
    fun interface ScoreConsumer {
        /**
         * @param subjectId the member that they are about, or null if they are about all members
         */
        fun accept(subjectId: String?, scores: List<ScoredMeasure>)
    }

    /** Evaluates every measure for each member in turn. */
    fun evaluate(members: MemberResults, rows: RowConsumer) {
        members.forEach { subjectId, cqlResults -> rows.accept(toRows(subjectId, cqlResults)) }
    }

    /**
     * Takes the members through to scores, by the way out that the plan's kind of report needs.
     *
     * @param scored called once for each member if reports are individual, and otherwise once
     */
    fun run(members: MemberResults, scored: ScoreConsumer) {
        if (plan.isIndividual()) {
            individuals(members, scored)
        } else {
            scored.accept(null, total(members))
        }
    }

    /** Scores of all the members together, whatever kind of report the plan is for. */
    fun total(members: MemberResults): List<ScoredMeasure> =
        aggregate(members).map(MeasureScorer::score)

    private fun individuals(members: MemberResults, scored: ScoreConsumer) {
        // Errors that belong to no member, such as a library that cannot be used, concern every
        // member
        val shared = ArrayList<SubjectResult>()
        evaluate(members) { rows ->
            if (rows.subjectId == null) {
                shared += rows
            } else {
                val own = newAccumulators(plan)
                shared.forEach { add(own, it) }
                add(own, rows)
                scored.accept(rows.subjectId, own.map(MeasureScorer::score))
            }
        }
    }

    /** @return totals over all the members, for each measure of the plan in its order */
    fun aggregate(members: MemberResults): List<MeasureAccumulator> {
        val totals = newAccumulators(plan)
        evaluate(members) { add(totals, it) }
        return totals
    }

    private fun toRows(
        subjectId: String?,
        cqlResults: CompositeEvaluationResultsPerMeasure,
    ): SubjectResult =
        SubjectResult(
            subjectId,
            plan.measures.map { measure ->
                val errors = cqlResults.errorsFor(measure)
                val results = subjectId?.let { cqlResults.resultsFor(measure)[it] }
                if (results == null) MeasureResult(emptyList(), emptyList(), errors, null)
                else evaluator.evaluate(measure, subjectId, results, errors)
            },
        )

    companion object {
        /** Empty totals for each measure of the plan, in its order. */
        @JvmStatic
        fun newAccumulators(plan: EvaluationPlan): List<MeasureAccumulator> =
            plan.measures.map(::MeasureAccumulator)

        /** Adds a member's rows to the totals of the same plan. */
        @JvmStatic
        fun add(totals: List<MeasureAccumulator>, rows: SubjectResult) {
            totals.forEachIndexed { i, total -> total.add(rows.measures[i]) }
        }

        /** Adds totals to those of another part of the cohort. */
        @JvmStatic
        fun merge(
            into: List<MeasureAccumulator>,
            from: List<MeasureAccumulator>,
        ): List<MeasureAccumulator> {
            into.forEachIndexed { i, total -> total.merge(from[i]) }
            return into
        }
    }
}
