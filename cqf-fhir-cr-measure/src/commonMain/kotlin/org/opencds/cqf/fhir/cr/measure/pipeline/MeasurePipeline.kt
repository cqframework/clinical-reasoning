package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.FhirModel
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions
import org.opencds.cqf.fhir.cr.measure.common.MeasureCql
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql
import org.opencds.cqf.fhir.cr.measure.common.SubjectCqlSource
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode

/**
 * Measure evaluation from end to end:
 * ```
 * check measures ─> subjects × measures ─> populations ─> aggregate ─> score
 * ```
 *
 * [evaluate] is that line, and everything below it is one of its steps, in order. `MeasureRun` in
 * the module `cqf-fhir-cr` has the scores written as reports.
 *
 * One subject, or one measure, is a list of one. Subjects are taken one at a time, and nothing but
 * rows is kept of them, which are added to the totals right away. All measures are evaluated for a
 * subject before the next one, because they share what CQL has cached for it.
 *
 * @param model of the CQL results, which are reduced to rows that no longer depend on it
 * @param observer sees what CQL returned for each subject, before it is decided which of it counts
 *   in which population. Use this to write raw results elsewhere, such as for comparing them with
 *   those of another system. It gets a subject again if a caller evaluates it again.
 */
class MeasurePipeline
@JvmOverloads
constructor(
    private val cql: SubjectCqlSource,
    private val evalType: MeasureEvalType,
    private val evidenceMode: SupportingEvidenceMode,
    model: FhirModel,
    private val observer: Observer = Observer {},
) {
    private val values = FhirValues(model)

    /** Sees what CQL returned for one subject after another. */
    fun interface Observer {
        fun accept(cql: SubjectCql)
    }

    /** Takes scores of the measures, in their order. */
    fun interface ScoreConsumer {
        /** @param subjectId who they are about, or null if they are about all subjects */
        fun accept(subjectId: String?, scores: List<ScoredMeasure>)
    }

    /**
     * Evaluates every measure for every subject.
     *
     * @param subjects references to resources of any type, such as `Patient/123`
     * @param scored called once for each subject if reports are individual, and otherwise once for
     *   all of them
     */
    fun evaluate(subjects: Iterable<String>, scored: ScoreConsumer) {
        val measures = cql.check()
        for (cohort in cohorts(subjects)) {
            val populations = cohort.subjects.map { populationsOf(it, measures) }
            val totals = aggregate(measures, populations)
            scored.accept(cohort.subjectId, score(totals))
        }
    }

    /** Who each report is about: one subject, or all of them. */
    private fun cohorts(subjects: Iterable<String>): Sequence<Cohort> =
        if (evalType.isIndividual) subjects.asSequence().map { Cohort(it, sequenceOf(it)) }
        else sequenceOf(Cohort(null, subjects.asSequence()))

    /** @param subjectId null if it is not about one subject */
    private class Cohort(val subjectId: String?, val subjects: Sequence<String>)

    /**
     * The same up to the totals, for a part of the subjects. The totals of all the parts are
     * [merged][MeasureAccumulator.merge], and then [scored][score].
     */
    fun totals(subjects: Iterable<String>): List<MeasureAccumulator> {
        val measures = cql.check()
        return aggregate(measures, subjects.asSequence().map { populationsOf(it, measures) })
    }

    /**
     * The same up to the rows, for whoever stores them or adds them up elsewhere. Adding them to a
     * [MeasureAccumulator] of each measure's definition gives the same totals as [totals].
     *
     * @return for each subject, in their order
     */
    fun rows(subjects: Iterable<String>): List<SubjectResult> {
        val measures = cql.check()
        return subjects.map { populationsOf(it, measures) }
    }

    /** One subject × every measure. Functions can be called until this returns. */
    private fun populationsOf(subject: String, measures: List<CheckedMeasure>): SubjectResult =
        cql.evaluate(subject, measures) { results ->
            observer.accept(results)
            SubjectResult(
                subject,
                measures.zip(results.measures) { measure, cql ->
                    // Rows can be all that is kept of the measure, so they say what is wrong with
                    // it
                    if (measure.error != null) MeasureResult.ofErrors(listOf(measure.error))
                    else populationsOf(subject, measure.definition, cql)
                },
            )
        }

    /**
     * One subject, one measure: which items count, what functions return for those, and rows of
     * both.
     */
    private fun populationsOf(
        subject: String,
        measure: MeasureDef,
        cql: MeasureCql,
    ): MeasureResult {
        val results = cql.results ?: return MeasureResult.ofErrors(cql.errors)
        val current = SubjectMeasure(subject, measure, results, SubjectErrors(subject, cql.errors))
        val membership = classify(current)
        // Without its observations or strata, the subject would be counted wrongly
        val functions =
            callFunctions(current, membership, cql.functions)
                ?: return MeasureResult.ofErrors(current.errors.all())
        return toRows(current, membership, functions)
    }

    /**
     * Which items count in which populations, for each group. Nothing does if its criteria are
     * wrong.
     */
    private fun classify(current: SubjectMeasure): List<SubjectMembership> =
        current.measure.groups.map { group ->
            current.errors.orElse(SubjectMembership.NONE, Stage.MEMBERSHIP) {
                group.populations.forEach {
                    values.types.checkItems(
                        current.measure.url,
                        group,
                        it,
                        current.results[it.expression],
                    )
                }
                SubjectMembership.classify(group, current.subjectType, current.results)
            }
        }

    /** What functions return for the items that count, for each group, or null if one failed. */
    private fun callFunctions(
        current: SubjectMeasure,
        membership: List<SubjectMembership>,
        functions: ItemFunctions?,
    ): List<GroupFunctions>? =
        current.errors.orElse(null, Stage.CQL) {
            current.measure.groups.zip(membership) { group, counted ->
                GroupFunctions.call(group, current, counted, functions)
            }
        }

    private fun toRows(
        current: SubjectMeasure,
        membership: List<SubjectMembership>,
        functions: List<GroupFunctions>,
    ): MeasureResult {
        val groups =
            current.measure.groups.mapIndexed { i, group ->
                GroupRows(
                    current,
                    group,
                    membership[i],
                    functions[i],
                    values,
                    evalType.listsSubjects,
                )
            }
        val rows = groups.map { it.rows() }
        val supplementalData = SupplementalData(current, values)
        val sdes = supplementalData.rows(groups)
        val details =
            if (evalType.isIndividual)
                IndividualDetails(
                    groups.map { it.details(evidenceMode) },
                    supplementalData.references(),
                    supplementalData.undeclaredEvidence(evidenceMode),
                )
            else null
        return MeasureResult(rows, sdes, current.errors.all(), details)
    }

    companion object {
        private fun aggregate(
            measures: List<CheckedMeasure>,
            subjects: Sequence<SubjectResult>,
        ): List<MeasureAccumulator> {
            val totals = measures.map(::MeasureAccumulator)
            for (subject in subjects) {
                totals.zip(subject.measures) { total, rows -> total.add(rows) }
            }
            return totals
        }

        @JvmStatic
        fun score(totals: List<MeasureAccumulator>): List<ScoredMeasure> =
            totals.map(MeasureScorer::score)
    }
}
