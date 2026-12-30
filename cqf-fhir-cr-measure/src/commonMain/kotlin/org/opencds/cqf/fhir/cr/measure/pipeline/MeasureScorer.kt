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
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureTotals.GroupTotals
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureTotals.PopulationTotals
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureTotals.StratifierTotals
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
    fun score(totals: MeasureTotals): ScoredMeasure {
        val measure = totals.definition
        val isUsable = totals.errors.none { it.stage == EvaluationError.Stage.BIND }
        val counted = if (isUsable) totals else MeasureTotals(measure)
        val groups =
            measure.groups.mapIndexed { i, group ->
                scoreGroup(group, counted.groups[i], counted.details?.groups?.get(i).orEmpty())
            }
        return ScoredMeasure(
            measure,
            groups,
            sdes(counted),
            totals.errors,
            counted.details?.expressions.orEmpty(),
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
        return Group(
            group,
            groupScore(group, populations),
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
                Stratum(values, stratumScore(group, populations), populations)
            },
        )
    }

    /** A ratio of counts does not follow the notation, unlike a ratio of observations. */
    private fun groupScore(group: GroupDef, populations: List<Population>): Double? =
        when (group.measureScoring) {
            MeasureScoring.PROPORTION -> byNotation(group, proportionLessExclusions(populations))
            MeasureScoring.RATIO ->
                if (isObserved(group)) byNotation(group, observedRatio(group, populations))
                else proportionLessExclusions(populations)
            MeasureScoring.CONTINUOUSVARIABLE -> continuousVariable(group, populations)
            MeasureScoring.COHORT -> null
        }

    /** Unlike for the group, exclusions are not taken out, and the notation has no effect. */
    private fun stratumScore(group: GroupDef, populations: List<Population>): Double? =
        when (group.measureScoring) {
            MeasureScoring.PROPORTION -> plainProportion(populations)
            MeasureScoring.RATIO ->
                if (isObserved(group)) observedRatio(group, populations)
                else plainProportion(populations)
            MeasureScoring.CONTINUOUSVARIABLE -> continuousVariable(group, populations)
            MeasureScoring.COHORT -> null
        }

    /** `(n - nx) / (d - dx - dex)` */
    private fun proportionLessExclusions(populations: List<Population>): Double? =
        MeasureScoreCalculator.calculateProportionScore(
            count(populations, NUMERATOR),
            count(populations, NUMERATOREXCLUSION),
            count(populations, DENOMINATOR),
            count(populations, DENOMINATOREXCLUSION),
            count(populations, DENOMINATOREXCEPTION),
        )

    /** `n / d` */
    private fun plainProportion(populations: List<Population>): Double? =
        MeasureScoreCalculator.calculateProportionScore(
            count(populations, NUMERATOR),
            0,
            count(populations, DENOMINATOR),
            0,
            0,
        )

    private fun observedRatio(group: GroupDef, populations: List<Population>): Double? =
        MeasureScoreCalculator.calculateRatioScore(
            observationTotal(observationOf(group, NUMERATOR), populations),
            observationTotal(observationOf(group, DENOMINATOR), populations),
        )

    private fun continuousVariable(group: GroupDef, populations: List<Population>): Double? =
        observationTotal(group.getSingle(MEASUREOBSERVATION), populations)

    /** With a notation of "decrease", a lower share is better, and the score is the rest. */
    private fun byNotation(group: GroupDef, score: Double?): Double? =
        MeasureScoreCalculator.scoreGroupAccordingToIncreaseImprovementNotation(
            score,
            group.isIncreaseImprovementNotation,
        )

    /** Whether the score comes from observations rather than from counts. */
    private fun isObserved(group: GroupDef): Boolean =
        group.measureScoring == MeasureScoring.CONTINUOUSVARIABLE ||
            (group.measureScoring == MeasureScoring.RATIO &&
                group.hasPopulationType(MEASUREOBSERVATION))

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

    private fun sdes(totals: MeasureTotals): List<Sde> =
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
