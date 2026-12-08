package org.opencds.cqf.fhir.cr.measure.common;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Version-agnostic math for the individual-based composite scoring methods (FHIR CQM IG
 * composite-measures page): all-or-nothing, opportunity, and subject-level linear. Unlike the
 * weighted (component-based) method, these combine each subject's per-component membership rather
 * than component summary scores.
 *
 * <p>For each subject, let {@code applicable} be the number of components in whose denominator the
 * subject appears, and {@code met} the number of those components whose numerator the subject also
 * meets (a numerator is always a subset of its denominator). The composite denominator is the set of
 * subjects appearing in at least one component denominator.
 *
 * <ul>
 *   <li><b>all-or-nothing</b>: {@code count(subjects with met == applicable) / |denominator|}
 *   <li><b>opportunity</b>: {@code Σ met / Σ applicable} across subjects
 *   <li><b>linear</b>: {@code Σ (met / applicable) / |denominator|}
 * </ul>
 */
public final class IndividualCompositeScoreCalculator {

    private IndividualCompositeScoreCalculator() {}

    /**
     * One component's per-subject membership: the subjects in its (effective) denominator and the
     * subjects in its numerator.
     */
    public record ComponentMembership(Set<String> denominator, Set<String> numerator) {}

    public static BigDecimal allOrNothing(List<ComponentMembership> components) {
        Set<String> denominator = compositeDenominator(components);
        requireNonEmptyDenominator(denominator);
        long numerator = allOrNothingNumerator(components).size();
        return ratio(BigDecimal.valueOf(numerator), BigDecimal.valueOf(denominator.size()));
    }

    public static BigDecimal opportunity(List<ComponentMembership> components) {
        long numeratorOpportunities = 0;
        long denominatorOpportunities = 0;
        for (String subject : compositeDenominator(components)) {
            denominatorOpportunities += applicableCount(components, subject);
            numeratorOpportunities += metCount(components, subject);
        }
        if (denominatorOpportunities == 0) {
            throw new IllegalArgumentException("Composite has no denominator opportunities to score");
        }
        return ratio(BigDecimal.valueOf(numeratorOpportunities), BigDecimal.valueOf(denominatorOpportunities));
    }

    public static BigDecimal linear(List<ComponentMembership> components) {
        Set<String> denominator = compositeDenominator(components);
        requireNonEmptyDenominator(denominator);
        BigDecimal sumOfFractions = BigDecimal.ZERO;
        for (String subject : denominator) {
            long applicable = applicableCount(components, subject);
            long met = metCount(components, subject);
            if (applicable > 0) {
                sumOfFractions = sumOfFractions.add(ratio(BigDecimal.valueOf(met), BigDecimal.valueOf(applicable)));
            }
        }
        return ratio(sumOfFractions, BigDecimal.valueOf(denominator.size()));
    }

    /** The composite denominator: subjects appearing in at least one component denominator. */
    public static Set<String> compositeDenominator(List<ComponentMembership> components) {
        Set<String> denominator = new TreeSet<>();
        for (ComponentMembership component : components) {
            denominator.addAll(component.denominator());
        }
        return denominator;
    }

    /** The all-or-nothing composite numerator: subjects meeting the numerator of every applicable component. */
    public static Set<String> allOrNothingNumerator(List<ComponentMembership> components) {
        Set<String> numerator = new TreeSet<>();
        for (String subject : compositeDenominator(components)) {
            long applicable = applicableCount(components, subject);
            if (applicable > 0 && metCount(components, subject) == applicable) {
                numerator.add(subject);
            }
        }
        return numerator;
    }

    private static long applicableCount(List<ComponentMembership> components, String subject) {
        return components.stream()
                .filter(c -> c.denominator().contains(subject))
                .count();
    }

    private static long metCount(List<ComponentMembership> components, String subject) {
        return components.stream().filter(c -> c.numerator().contains(subject)).count();
    }

    private static BigDecimal ratio(BigDecimal numerator, BigDecimal denominator) {
        return numerator.divide(denominator, MathContext.DECIMAL64).stripTrailingZeros();
    }

    private static void requireNonEmptyDenominator(Set<String> denominator) {
        if (denominator.isEmpty()) {
            throw new IllegalArgumentException("Composite has an empty denominator and cannot be scored");
        }
    }
}
