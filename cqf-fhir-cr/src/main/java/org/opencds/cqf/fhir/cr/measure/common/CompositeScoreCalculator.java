package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/**
 * Version-agnostic math for combining component scores into a composite measure score, following the
 * FHIR CQM IG composite-measures "Score Normalization" section.
 *
 * <p>Each component score is first normalized to the {@code [0, 1]} interval using the component's
 * score range ({@code n = clamp((s - low) / (high - low), 0, 1)}; a range of {@code 0..1} is assumed
 * when none is given). The normalized score is then adjusted for polarity so that higher always
 * means better: {@code a = n} for an increase improvement notation, {@code a = 1 - n} for decrease.
 * The weighted composite is {@code Σ(wᵢ·aᵢ) / Σ(wᵢ)}.
 */
public final class CompositeScoreCalculator {

    private CompositeScoreCalculator() {}

    /**
     * One component's contribution to a weighted composite.
     *
     * @param score the component's summary score
     * @param rangeLow the score range low bound, or null to assume 0
     * @param rangeHigh the score range high bound, or null to assume 1
     * @param weight the component's weight
     * @param increaseImprovementNotation true when a higher component score is better (increase)
     */
    public record WeightedComponent(
            BigDecimal score,
            @Nullable BigDecimal rangeLow,
            @Nullable BigDecimal rangeHigh,
            BigDecimal weight,
            boolean increaseImprovementNotation) {}

    /**
     * Computes the weighted composite score. Throws {@link IllegalArgumentException} when there are no
     * components, a score range is degenerate ({@code high <= low}), or the weights sum to zero.
     */
    public static BigDecimal weighted(List<WeightedComponent> components) {
        if (components.isEmpty()) {
            throw new IllegalArgumentException("A weighted composite requires at least one component");
        }

        BigDecimal weightedSum = BigDecimal.ZERO;
        BigDecimal weightTotal = BigDecimal.ZERO;

        for (WeightedComponent component : components) {
            BigDecimal low = component.rangeLow() != null ? component.rangeLow() : BigDecimal.ZERO;
            BigDecimal high = component.rangeHigh() != null ? component.rangeHigh() : BigDecimal.ONE;
            if (high.compareTo(low) <= 0) {
                throw new IllegalArgumentException(
                        "Composite component score range high (%s) must be greater than low (%s)".formatted(high, low));
            }

            BigDecimal normalized = clampToUnitInterval(
                    component.score().subtract(low).divide(high.subtract(low), MathContext.DECIMAL64));
            // Polarity adjustment: the BigDecimal equivalent of
            // MeasureScoreCalculator.scoreGroupAccordingToIncreaseImprovementNotation (a = n for increase,
            // 1 - n for decrease), kept in BigDecimal so the weighted sum is not downgraded to double.
            BigDecimal adjusted =
                    component.increaseImprovementNotation() ? normalized : BigDecimal.ONE.subtract(normalized);

            weightedSum = weightedSum.add(component.weight().multiply(adjusted));
            weightTotal = weightTotal.add(component.weight());
        }

        if (weightTotal.signum() == 0) {
            throw new IllegalArgumentException("The sum of composite component weights must be greater than zero");
        }

        return weightedSum.divide(weightTotal, MathContext.DECIMAL64).stripTrailingZeros();
    }

    private static BigDecimal clampToUnitInterval(BigDecimal value) {
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value;
    }
}
