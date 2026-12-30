package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.FhirModel
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions
import org.opencds.cqf.fhir.cr.measure.common.MeasureCql
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql
import org.opencds.cqf.fhir.cr.measure.common.SubjectCqlSource
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode

/**
 * Measure evaluation from end to end:
 * ```
 * check measures ─> subjects × measures ─> rows ─> totals ─> score
 * ```
 *
 * The functions below are in that order. `MeasureRun` in the module `cqf-fhir-cr` has the scores
 * written as reports.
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
    private val source: SubjectCqlSource,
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
     * @param consumer called once for each subject if reports are individual, and otherwise once
     *   for all of them
     */
    fun evaluate(subjects: Iterable<String>, consumer: ScoreConsumer) {
        val measures = source.check()
        if (evalType.isIndividual) {
            for (subject in subjects) {
                val scores = measures.totalsFor(listOf(subject)).scored()
                consumer.accept(subject, scores)
            }
        } else {
            val scores = measures.totalsFor(subjects).scored()
            consumer.accept(null, scores)
        }
    }

    /** Only totals are kept: each subject is added before the next one is evaluated. */
    private fun List<CheckedMeasure>.totalsFor(subjects: Iterable<String>): List<MeasureTotals> {
        val measures = this
        val totals = measures.map(::MeasureTotals)
        for (subject in subjects) {
            val rows = evaluateSubject(subject, measures)
            totals.zip(rows.measures).forEach { (total, itsRows) -> total.add(itsRows) }
        }
        return totals
    }

    /** One subject × every measure. Functions can only be called inside the block. */
    private fun evaluateSubject(subject: String, measures: List<CheckedMeasure>): SubjectRows =
        source.evaluate(subject, measures) { cql ->
            observer.accept(cql)
            SubjectRows(
                subject,
                measures.zip(cql.measures) { measure, itsCql ->
                    evaluateMeasure(subject, measure, itsCql)
                },
            )
        }

    /** One subject × one measure: which items count, what functions return for those, and rows. */
    private fun evaluateMeasure(
        subject: String,
        measure: CheckedMeasure,
        cql: MeasureCql,
    ): MeasureRows {
        // Rows can be all that is kept of the measure, so they say what is wrong with it
        if (measure.error != null) return MeasureRows.ofErrors(listOf(measure.error))
        val results = cql.results ?: return MeasureRows.ofErrors(cql.errors)

        val current = SubjectMeasure(subject, measure.definition, results, cql.errors)

        // All of the criteria come before any function, so that their errors are always reported
        val memberships = current.measure.groups.map { membershipIn(it, current) }
        val groups =
            callFunctions(current, memberships, cql.functions)
                ?: return MeasureRows.ofErrors(current.errors)

        // What is kept of that: rows, without CQL values
        val rows = groups.map { GroupRows(it, values, evalType.listsSubjects).rows() }
        val sdes = SupplementalData(current, values).rows(groups)
        val details =
            if (evalType.isIndividual)
                IndividualEvidence(current, groups, values, evidenceMode).details()
            else null
        // The errors come last, because each of these can add some
        return MeasureRows(rows, sdes, current.errors, details)
    }

    /** Which items count in which populations, or null if the criteria are wrong: then none do. */
    private fun membershipIn(group: GroupDef, current: SubjectMeasure): SubjectMembership? =
        current.attempt(Stage.MEMBERSHIP, ifFailed = null) {
            for (population in group.populations) {
                val result = current.results[population.expression]
                values.types.checkItems(current.measure.url, group, population, result)
            }
            SubjectMembership.classify(group, current.subjectType, current.results)
        }

    /**
     * Adds what functions return for the items that count.
     *
     * @return null if one fails. The subject is then left out of the measure, because without its
     *   observations or strata it would be counted wrongly.
     */
    private fun callFunctions(
        current: SubjectMeasure,
        memberships: List<SubjectMembership?>,
        functions: ItemFunctions?,
    ): List<SubjectGroup>? =
        current.attempt(Stage.CQL, ifFailed = null) {
            current.measure.groups.zip(memberships) { group, membership ->
                val returned =
                    if (membership == null || functions == null) FunctionResults.NONE
                    else GroupFunctions(current, group, membership, functions).call()
                SubjectGroup(current, group, membership, returned)
            }
        }

    // Parts of the above, for whoever divides the subjects or stores their rows

    /**
     * [evaluate] up to the totals, for a part of the subjects. The totals of all the parts are
     * [merged][MeasureTotals.merge], and then [scored][score].
     */
    fun totals(subjects: Iterable<String>): List<MeasureTotals> = source.check().totalsFor(subjects)

    /**
     * [evaluate] up to the rows, for whoever stores them or adds them up elsewhere. Adding them to
     * a [MeasureTotals] of each measure's definition gives the same totals as [totals].
     *
     * @return for each subject, in their order
     */
    fun rows(subjects: Iterable<String>): List<SubjectRows> {
        val measures = source.check()
        return subjects.map { evaluateSubject(it, measures) }
    }

    companion object {
        private fun List<MeasureTotals>.scored(): List<ScoredMeasure> = map(MeasureScorer::score)

        @JvmStatic fun score(totals: List<MeasureTotals>): List<ScoredMeasure> = totals.scored()
    }
}
