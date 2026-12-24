package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.GroupTotals;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.PopulationTotals;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.SdeTotal;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.StratifierTotals;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Group;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Sde;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.SdeValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratifier;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratum;

/**
 * Scores totals. The totals of one subject give an individual score, and those of a cohort give the
 * cohort's score. A cohort's score cannot be made from the scores of its subjects or parts.
 * <table>
 * <caption>Scores by kind of scoring</caption>
 * <tr><td>proportion, ratio</td><td>(n - nx) / (d - dx - dex)</td></tr>
 * <tr><td>ratio with observations</td><td>numerator observations / denominator observations</td></tr>
 * <tr><td>continuous variable</td><td>the observations, combined by their aggregate method</td></tr>
 * <tr><td>cohort</td><td>none</td></tr>
 * </table>
 */
public final class MeasureScorer {

    private MeasureScorer() {}

    public static ScoredMeasure score(MeasureAccumulator totals) {
        var measure = totals.definition();
        var details = totals.details();
        var groups = new ArrayList<Group>();
        for (int i = 0; i < measure.groups().size(); i++) {
            var group = measure.groups().get(i);
            if (group.measureScoring() == null) {
                throw new InvalidRequestException(
                        "Measure does not have a scoring methodology defined. Add a \"scoring\" property to the measure definition or the group definition for measure: "
                                + measure.url());
            }
            groups.add(scoreGroup(
                    group,
                    totals.groups().get(i),
                    details == null ? List.of() : details.groups().get(i)));
        }
        return new ScoredMeasure(
                measure,
                groups,
                sdes(totals),
                List.copyOf(totals.errors()),
                Collections.unmodifiableSortedMap(details == null ? new TreeMap<>() : details.expressions()));
    }

    private static Group scoreGroup(GroupDef group, GroupTotals totals, List<PopulationDetails> details) {
        var populations = new ArrayList<Population>();
        for (int i = 0; i < group.populations().size(); i++) {
            var population = totals.populations().get(i);
            populations.add(population(
                    group,
                    group.populations().get(i),
                    population,
                    population.count(),
                    details.isEmpty() ? null : details.get(i)));
        }
        var score = score(
                group,
                populations,
                count(populations, NUMERATOREXCLUSION),
                count(populations, DENOMINATOREXCLUSION) + count(populations, DENOMINATOREXCEPTION));
        if (group.measureScoring() == MeasureScoring.PROPORTION
                || group.measureScoring() == MeasureScoring.RATIO && isObserved(group)) {
            score = MeasureScoreCalculator.scoreGroupAccordingToIncreaseImprovementNotation(
                    score, group.isIncreaseImprovementNotation());
        }
        var stratifiers = new ArrayList<Stratifier>();
        for (int i = 0; i < group.stratifiers().size(); i++) {
            stratifiers.add(scoreStratifier(
                    group, group.stratifiers().get(i), totals.stratifiers().get(i)));
        }
        return new Group(group, score, List.copyOf(populations), List.copyOf(stratifiers));
    }

    private static Stratifier scoreStratifier(GroupDef group, StratifierDef stratifier, StratifierTotals totals) {
        // For these the same item can be in the stratum through several subjects, and counts once
        boolean countsDistinctItems = stratifier.isCriteriaStratifier() && !group.isBooleanBasis();
        var strata = new ArrayList<Stratum>();
        totals.strata().forEach((values, stratum) -> {
            var populations = new ArrayList<Population>();
            for (int i = 0; i < stratum.size(); i++) {
                var population = stratum.get(i);
                populations.add(population(
                        group,
                        group.populations().get(i),
                        population,
                        countsDistinctItems ? population.distinctCriteriaItems() : population.count(),
                        null));
            }
            // Subjects in an exclusion are not taken out here, as they are for the group
            var score = score(group, populations, 0, 0);
            strata.add(new Stratum(values, score, List.copyOf(populations)));
        });
        return new Stratifier(stratifier, List.copyOf(strata));
    }

    @Nullable
    private static Double score(
            GroupDef group, List<Population> populations, int notInNumerator, int notInDenominator) {
        if (isObserved(group)) {
            return observationScore(group, populations);
        }
        return switch (group.measureScoring()) {
            case PROPORTION, RATIO ->
                MeasureScoreCalculator.calculateProportionScore(
                        count(populations, NUMERATOR),
                        notInNumerator,
                        count(populations, DENOMINATOR),
                        notInDenominator,
                        0);
            default -> null;
        };
    }

    /** Whether the score comes from observations rather than from counts. */
    private static boolean isObserved(GroupDef group) {
        return group.measureScoring() == MeasureScoring.CONTINUOUSVARIABLE
                || group.measureScoring() == MeasureScoring.RATIO && group.hasPopulationType(MEASUREOBSERVATION);
    }

    @Nullable
    private static Double observationScore(GroupDef group, List<Population> populations) {
        if (group.measureScoring() == MeasureScoring.CONTINUOUSVARIABLE) {
            return observationTotal(group.getSingle(MEASUREOBSERVATION), populations);
        }
        return MeasureScoreCalculator.calculateRatioScore(
                observationTotal(observationOf(group, NUMERATOR), populations),
                observationTotal(observationOf(group, DENOMINATOR), populations));
    }

    @Nullable
    private static PopulationDef observationOf(GroupDef group, MeasurePopulationType type) {
        return group.findRatioObservationPopulationDef(group.getPopulationDefs(MEASUREOBSERVATION), type);
    }

    @Nullable
    private static Double observationTotal(@Nullable PopulationDef observation, List<Population> populations) {
        for (var population : populations) {
            if (population.def() == observation) {
                return population.observationTotal();
            }
        }
        return null;
    }

    private static int count(List<Population> populations, MeasurePopulationType type) {
        return populations.stream()
                .filter(population -> population.def().type() == type)
                .findFirst()
                .map(Population::count)
                .orElse(0);
    }

    private static Population population(
            GroupDef group,
            PopulationDef population,
            PopulationTotals totals,
            int count,
            @Nullable PopulationDetails details) {
        // Proportions are not scored by their observations, even if they have any
        var total = population.type() == MEASUREOBSERVATION && isObserved(group)
                ? totals.observations().aggregate()
                : null;
        return new Population(
                population,
                count,
                totals.observationCount(),
                total == null ? null : total.value(),
                Collections.unmodifiableSet(totals.subjects()),
                Collections.unmodifiableList(totals.resources()),
                details == null ? Set.of() : details.evaluatedReferences(),
                details == null ? List.of() : details.evidence(),
                details == null ? null : details.complianceDates());
    }

    private static List<Sde> sdes(MeasureAccumulator totals) {
        var sdes = new ArrayList<Sde>();
        for (int i = 0; i < totals.sdes().size(); i++) {
            var values = totals.sdes().get(i);
            var references = new LinkedHashSet<String>();
            if (totals.details() != null) {
                references.addAll(totals.details().sdeReferences().get(i));
            } else {
                values.values().stream()
                        .map(SdeTotal::resource)
                        .filter(resource -> resource != null && resource.json() == null)
                        .forEach(resource -> references.add(resource.reference()));
            }
            sdes.add(new Sde(
                    totals.definition().sdes().get(i),
                    values.entrySet().stream()
                            .map(value -> new SdeValue(
                                    value.getKey(),
                                    value.getValue().display(),
                                    value.getValue().count(),
                                    value.getValue().resource()))
                            .toList(),
                    Collections.unmodifiableSet(references)));
        }
        return List.copyOf(sdes);
    }
}
