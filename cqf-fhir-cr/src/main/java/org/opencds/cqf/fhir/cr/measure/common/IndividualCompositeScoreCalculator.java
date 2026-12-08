package org.opencds.cqf.fhir.cr.measure.common;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Version-agnostic math for the individual-based composite scoring methods (FHIR CQM IG
 * composite-measures page, &sect;5.2&ndash;5.4): all-or-nothing, opportunity, and subject-level
 * linear. Unlike the weighted (component-based) method, these combine each subject's per-component
 * population membership rather than component summary scores.
 *
 * <p>Each component contributes, per subject, membership in its denominator, denominator exclusion,
 * denominator exception, numerator, and numerator exclusion. From these the IG defines
 * (Snippet 24):
 *
 * <ul>
 *   <li><b>denominator membership</b> of a component: {@code denominator and not denominatorExclusion
 *       and not (denominatorException and not numerator)} &mdash; i.e. a component for which the
 *       subject meets the denominator exclusion, or the denominator exception without meeting the
 *       numerator, does not count against the composite numerator.
 *   <li><b>numerator membership</b> of a component: {@code denominatorMembership implies (numerator
 *       and not numeratorExclusion)} &mdash; vacuously satisfied for a subject not in the component's
 *       denominator membership (so a component a subject is not eligible for never blocks the
 *       composite numerator).
 * </ul>
 *
 * <p>All-or-nothing and opportunity are then scored as standard proportion measures
 * ({@code numerator / (denominator - denominatorExclusion - denominatorException)}); they differ only
 * in <i>basis</i>: all-or-nothing counts subjects, opportunity counts (subject, component) care
 * opportunities. Subject-level linear is scored as a continuous-variable measure: each eligible
 * subject contributes an observation of {@code (numerators met) / (denominators the subject is a
 * member of)}, and the score is the average of those observations.
 *
 * <p>Mixed improvement notation across components (IG &sect;5.5) is not handled here: callers must
 * reverse the population criteria of decrease-notation components before building the memberships.
 */
public final class IndividualCompositeScoreCalculator {

    private IndividualCompositeScoreCalculator() {}

    /**
     * One component's per-subject population membership. Every set holds the subject ids appearing in
     * that component population; the numerator is a subset of the denominator, and the exclusion and
     * exception sets are subsets of the denominator.
     */
    public record ComponentMembership(
            Set<String> denominator,
            Set<String> denominatorExclusion,
            Set<String> denominatorException,
            Set<String> numerator,
            Set<String> numeratorExclusion) {

        public ComponentMembership {
            denominator = safeCopy(denominator);
            denominatorExclusion = safeCopy(denominatorExclusion);
            denominatorException = safeCopy(denominatorException);
            numerator = safeCopy(numerator);
            numeratorExclusion = safeCopy(numeratorExclusion);
        }

        /** Convenience factory for the common case of a component with no exclusions or exceptions. */
        public static ComponentMembership of(Set<String> denominator, Set<String> numerator) {
            return new ComponentMembership(denominator, Set.of(), Set.of(), numerator, Set.of());
        }

        private static Set<String> safeCopy(Set<String> values) {
            return values == null ? Set.of() : new TreeSet<>(values);
        }

        /**
         * Whether the subject counts as a member of this component's denominator for composite
         * purposes: in the denominator, not excluded, and not an exception that failed the numerator.
         */
        boolean denominatorMembership(String subject) {
            if (!denominator.contains(subject)) {
                return false;
            }
            if (denominatorExclusion.contains(subject)) {
                return false;
            }
            return !(denominatorException.contains(subject) && !numerator.contains(subject));
        }

        /** Whether the subject satisfies this component's numerator (and is not numerator-excluded). */
        boolean meetsNumerator(String subject) {
            return numerator.contains(subject) && !numeratorExclusion.contains(subject);
        }

        /**
         * Whether the subject satisfies this component's numerator-membership criteria: vacuously true
         * when the subject is not a denominator member, otherwise requires meeting the numerator.
         */
        boolean numeratorMembership(String subject) {
            return !denominatorMembership(subject) || meetsNumerator(subject);
        }
    }

    /**
     * The result of scoring a proportion-based composite (all-or-nothing or opportunity): the
     * population counts (subjects for all-or-nothing, care opportunities for opportunity) and the
     * resulting score, {@code numerator / (denominator - denominatorExclusion - denominatorException)}.
     */
    public record ProportionResult(
            long denominator, long denominatorExclusion, long denominatorException, long numerator, BigDecimal score) {}

    /**
     * The result of scoring a subject-level linear (continuous-variable) composite: the measure
     * population and exclusion counts, the per-subject observations, and the score (their average).
     */
    public record LinearResult(
            long measurePopulation, long measurePopulationExclusion, List<BigDecimal> observations, BigDecimal score) {

        public long measureObservation() {
            return observations.size();
        }
    }

    /**
     * All-or-nothing scoring on a subject basis: a subject is in the composite numerator only if they
     * meet the numerator of every component in whose denominator they are a (composite) member.
     */
    public static ProportionResult allOrNothing(List<ComponentMembership> components) {
        Set<String> denominator = compositeDenominator(components);
        requireNonEmptyDenominator(denominator);

        long exclusion = 0;
        long exception = 0;
        long numerator = 0;
        for (String subject : denominator) {
            if (isExcluded(components, subject)) {
                exclusion++;
            } else if (isException(components, subject)) {
                exception++;
            } else if (isNumerator(components, subject)) {
                // Effective denominator member (not excluded, not exception) meeting every component.
                numerator++;
            }
        }
        return new ProportionResult(
                denominator.size(),
                exclusion,
                exception,
                numerator,
                proportionScore(numerator, denominator.size(), exclusion, exception));
    }

    /**
     * Opportunity scoring on a (subject, component) basis: each appearance of a subject in a
     * component denominator is one care opportunity, and each component numerator met is one completed
     * opportunity.
     */
    public static ProportionResult opportunity(List<ComponentMembership> components) {
        long denominator = 0;
        long exclusion = 0;
        long exception = 0;
        long numerator = 0;
        for (ComponentMembership component : components) {
            for (String subject : component.denominator()) {
                denominator++;
                if (component.denominatorExclusion().contains(subject)) {
                    exclusion++;
                } else if (component.denominatorException().contains(subject)
                        && !component.numerator().contains(subject)) {
                    exception++;
                }
                if (component.meetsNumerator(subject)) {
                    numerator++;
                }
            }
        }
        if (denominator == 0) {
            throw new IllegalArgumentException("Composite has no denominator opportunities to score");
        }
        return new ProportionResult(
                denominator,
                exclusion,
                exception,
                numerator,
                proportionScore(numerator, denominator, exclusion, exception));
    }

    /**
     * Subject-level linear scoring as a continuous-variable measure: each subject in the measure
     * population (excluding those excluded in every component they are a member of) contributes an
     * observation of {@code metComponents / applicableComponents}, and the score is the average.
     */
    public static LinearResult linear(List<ComponentMembership> components) {
        Set<String> measurePopulation = compositeDenominator(components);
        requireNonEmptyDenominator(measurePopulation);

        long exclusion = 0;
        List<BigDecimal> observations = new ArrayList<>();
        for (String subject : measurePopulation) {
            if (isExcluded(components, subject)) {
                exclusion++;
                continue;
            }
            // "the number of component numerators the patient meets, divided by the number of component
            // denominators of which the patient is a member" (IG). Membership accounts for each
            // component's exclusions and exceptions, so components the subject is excluded from do not
            // dilute the observation.
            long applicable = applicableCount(components, subject);
            if (applicable == 0) {
                continue;
            }
            observations.add(BigDecimal.valueOf(metCount(components, subject))
                    .divide(BigDecimal.valueOf(applicable), MeasureScoreCalculator.DIVISION_PRECISION));
        }
        // Scored as a continuous-variable measure: average the per-subject observations, reusing the
        // shared continuous-variable aggregation so composites score like every other CV measure.
        BigDecimal score = MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                observations, ContinuousVariableObservationAggregateMethod.AVG);
        return new LinearResult(measurePopulation.size(), exclusion, observations, score);
    }

    /** The composite denominator: subjects appearing in at least one component denominator. */
    public static Set<String> compositeDenominator(List<ComponentMembership> components) {
        Set<String> denominator = new TreeSet<>();
        for (ComponentMembership component : components) {
            denominator.addAll(component.denominator());
        }
        return denominator;
    }

    /**
     * A subject is a composite denominator exclusion only if, for every component in whose denominator
     * they appear, they meet that component's denominator exclusion.
     */
    private static boolean isExcluded(List<ComponentMembership> components, String subject) {
        boolean inAnyDenominator = false;
        for (ComponentMembership component : components) {
            if (component.denominator().contains(subject)) {
                inAnyDenominator = true;
                if (!component.denominatorExclusion().contains(subject)) {
                    return false;
                }
            }
        }
        return inAnyDenominator;
    }

    /**
     * A subject is a composite denominator exception only if they are not excluded and are not a
     * (composite) denominator member of any component.
     */
    private static boolean isException(List<ComponentMembership> components, String subject) {
        if (isExcluded(components, subject)) {
            return false;
        }
        return components.stream().noneMatch(c -> c.denominatorMembership(subject));
    }

    /** A subject is in the all-or-nothing numerator if they satisfy every component's numerator membership. */
    private static boolean isNumerator(List<ComponentMembership> components, String subject) {
        return components.stream().allMatch(c -> c.numeratorMembership(subject));
    }

    /** The number of components of whose denominator the subject is a (composite) member. */
    private static long applicableCount(List<ComponentMembership> components, String subject) {
        return components.stream().filter(c -> c.denominatorMembership(subject)).count();
    }

    /** The number of components of whose denominator the subject is a member and whose numerator they meet. */
    private static long metCount(List<ComponentMembership> components, String subject) {
        return components.stream()
                .filter(c -> c.denominatorMembership(subject) && c.meetsNumerator(subject))
                .count();
    }

    /**
     * The proportion score {@code numerator / (denominator - exclusion - exception)}, delegated to the
     * shared {@link MeasureScoreCalculator} so composites score identically to every other proportion
     * measure (the numerator is already net of numerator exclusions, so 0 is passed for that term).
     * Returns {@code null} when the effective denominator is 0 (no score), as for any other measure.
     */
    private static BigDecimal proportionScore(long numerator, long denominator, long exclusion, long exception) {
        Double score = MeasureScoreCalculator.calculateProportionScore(
                Math.toIntExact(numerator),
                0,
                Math.toIntExact(denominator),
                Math.toIntExact(exclusion),
                Math.toIntExact(exception));
        return score == null ? null : BigDecimal.valueOf(score);
    }

    private static void requireNonEmptyDenominator(Set<String> denominator) {
        if (denominator.isEmpty()) {
            throw new IllegalArgumentException("Composite has an empty denominator and cannot be scored");
        }
    }
}
