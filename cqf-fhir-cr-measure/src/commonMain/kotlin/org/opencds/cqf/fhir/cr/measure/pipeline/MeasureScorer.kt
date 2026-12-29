package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmStatic
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.GroupTotals
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.PopulationTotals
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.StratifierTotals
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Group
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Sde
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.SdeValue
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratifier
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratum

/**
 * Scores totals. The totals of one subject give an individual score, and those of a cohort give the
 * cohort's score. A cohort's score cannot be made from the scores of its subjects or parts.
 *
 * | Scoring                 | Score                                                |
 * |-------------------------|------------------------------------------------------|
 * | proportion, ratio       | (n - nx) / (d - dx - dex)                            |
 * | ratio with observations | numerator observations / denominator observations    |
 * | continuous variable     | the observations, combined by their aggregate method |
 * | cohort                  | none                                                 |
 *
 * A measure that could not be used counts nobody. When only some parts of a cohort found it so,
 * such as those that could not reach a terminology server, the counts of the others would look
 * complete.
 */
object MeasureScorer {

    @JvmStatic
    fun score(accumulated: MeasureAccumulator): ScoredMeasure {
        val measure = accumulated.definition
        val isUsable = accumulated.errors.none { it.stage == EvaluationError.Stage.BIND }
        val totals = if (isUsable) accumulated else MeasureAccumulator(measure)
        val groups =
            measure.groups.mapIndexed { i, group ->
                scoreGroup(group, totals.groups[i], totals.details?.groups?.get(i).orEmpty())
            }
        return ScoredMeasure(
            measure,
            groups,
            sdes(totals),
            accumulated.errors,
            totals.details?.expressions.orEmpty(),
        )
    }

    private fun scoreGroup(
        group: GroupDef,
        totals: GroupTotals,
        details: List<PopulationDetails>,
    ): Group {
        val populations =
            group.populations.mapIndexed { i, population ->
                val its = totals.populations[i]
                population(group, population, its, its.count, details.getOrNull(i))
            }
        val score =
            score(
                group,
                populations,
                count(populations, NUMERATOREXCLUSION),
                count(populations, DENOMINATOREXCLUSION) + count(populations, DENOMINATOREXCEPTION),
            )
        val followsNotation =
            group.measureScoring == MeasureScoring.PROPORTION ||
                (group.measureScoring == MeasureScoring.RATIO && isObserved(group))
        return Group(
            group,
            if (followsNotation)
                MeasureScoreCalculator.scoreGroupAccordingToIncreaseImprovementNotation(
                    score,
                    group.isIncreaseImprovementNotation,
                )
            else score,
            populations,
            group.stratifiers.mapIndexed { i, stratifier ->
                scoreStratifier(group, stratifier, totals.stratifiers[i])
            },
        )
    }

    private fun scoreStratifier(
        group: GroupDef,
        stratifier: StratifierDef,
        totals: StratifierTotals,
    ): Stratifier {
        // For these the same item can be in the stratum through several subjects, and counts once
        val countsDistinctItems = stratifier.isCriteriaStratifier && !group.isBooleanBasis
        return Stratifier(
            stratifier,
            totals.strata.map { (values, stratum) ->
                val populations =
                    stratum.mapIndexed { i, its ->
                        val count =
                            if (countsDistinctItems) its.distinctCriteriaItems else its.count
                        population(group, group.populations[i], its, count, null)
                    }
                // Subjects in an exclusion are not taken out here, as they are for the group
                Stratum(values, score(group, populations, 0, 0), populations)
            },
        )
    }

    private fun score(
        group: GroupDef,
        populations: List<Population>,
        notInNumerator: Int,
        notInDenominator: Int,
    ): Double? =
        when {
            isObserved(group) -> observationScore(group, populations)
            group.measureScoring == MeasureScoring.COHORT -> null
            else ->
                MeasureScoreCalculator.calculateProportionScore(
                    count(populations, NUMERATOR),
                    notInNumerator,
                    count(populations, DENOMINATOR),
                    notInDenominator,
                    0,
                )
        }

    /** Whether the score comes from observations rather than from counts. */
    private fun isObserved(group: GroupDef): Boolean =
        group.measureScoring == MeasureScoring.CONTINUOUSVARIABLE ||
            (group.measureScoring == MeasureScoring.RATIO &&
                group.hasPopulationType(MEASUREOBSERVATION))

    private fun observationScore(group: GroupDef, populations: List<Population>): Double? {
        if (group.measureScoring == MeasureScoring.CONTINUOUSVARIABLE) {
            return observationTotal(group.getSingle(MEASUREOBSERVATION), populations)
        }
        return MeasureScoreCalculator.calculateRatioScore(
            observationTotal(observationOf(group, NUMERATOR), populations),
            observationTotal(observationOf(group, DENOMINATOR), populations),
        )
    }

    private fun observationOf(group: GroupDef, type: MeasurePopulationType): PopulationDef? =
        group.findRatioObservationPopulationDef(group.getPopulationDefs(MEASUREOBSERVATION), type)

    private fun observationTotal(
        observation: PopulationDef?,
        populations: List<Population>,
    ): Double? = populations.firstOrNull { it.def === observation }?.observationTotal

    private fun count(populations: List<Population>, type: MeasurePopulationType): Int =
        populations.firstOrNull { it.def.type == type }?.count ?: 0

    private fun population(
        group: GroupDef,
        population: PopulationDef,
        totals: PopulationTotals,
        count: Int,
        details: PopulationDetails?,
    ): Population {
        // Proportions are not scored by their observations, even if they have any
        val isScored = population.type == MEASUREOBSERVATION && isObserved(group)
        return Population(
            population,
            count,
            totals.observationCount,
            if (isScored) totals.observations.aggregate() else null,
            totals.subjects,
            totals.resources,
            details?.evaluatedReferences.orEmpty(),
            details?.evidence.orEmpty(),
            details?.complianceDates,
        )
    }

    private fun sdes(totals: MeasureAccumulator): List<Sde> =
        totals.sdes.mapIndexed { i, values ->
            Sde(
                totals.definition.sdes[i],
                values.map { (key, total) ->
                    SdeValue(key, total.display, total.count, total.resource)
                },
                totals.details?.sdeReferences?.get(i)
                    ?: values.values
                        .mapNotNull { it.resource }
                        .filter { it.json == null }
                        .mapTo(LinkedHashSet()) { it.reference },
            )
        }
}
