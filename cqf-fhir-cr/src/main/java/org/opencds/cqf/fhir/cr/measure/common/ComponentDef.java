package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.util.Objects;

/**
 * A single component of a composite measure, read from a {@code relatedArtifact} of type
 * {@code composed-of} on the composite {@link org.hl7.fhir.r4.model.Measure} (FHIR CQM IG,
 * Conformance Requirement 5.11).
 *
 * <p>A component is identified by its referenced Measure canonical URL together with an optional
 * {@code cqm-groupId}: the same component Measure may appear more than once in a composite, each
 * time selecting a different group (e.g. the Tobacco Use Screening component in the Preventive Care
 * examples). Equality is therefore defined on {@code (canonical, groupId)}.
 *
 * <p>{@code weight} (default 1.0) and {@code scoreRange} apply only to weighted (component-based)
 * composites: the score range normalizes a Ratio or Continuous Variable component score to the
 * 0..1 scale before weighting (FHIR CQM IG, Score Normalization). They are null/default for
 * individual-based composites.
 */
public final class ComponentDef {

    private final String canonical;

    @Nullable
    private final String groupId;

    private final double weight;

    @Nullable
    private final Double scoreRangeLow;

    @Nullable
    private final Double scoreRangeHigh;

    @Nullable
    private final String scoreRangeUnit;

    public ComponentDef(
            String canonical,
            @Nullable String groupId,
            double weight,
            @Nullable Double scoreRangeLow,
            @Nullable Double scoreRangeHigh,
            @Nullable String scoreRangeUnit) {
        this.canonical = Objects.requireNonNull(canonical, "component canonical is required");
        this.groupId = groupId;
        this.weight = weight;
        this.scoreRangeLow = scoreRangeLow;
        this.scoreRangeHigh = scoreRangeHigh;
        this.scoreRangeUnit = scoreRangeUnit;
    }

    /** The component Measure canonical URL (may include a {@code |version}). */
    public String canonical() {
        return this.canonical;
    }

    /** The {@code cqm-groupId} selecting a group within the component Measure, or null for the single group. */
    @Nullable
    public String groupId() {
        return this.groupId;
    }

    /** The {@code cqm-weight} for weighted composites; defaults to 1.0 when unspecified. */
    public double weight() {
        return this.weight;
    }

    /** True when a {@code cqm-scoreRange} was specified (required for Ratio/Continuous Variable components). */
    public boolean hasScoreRange() {
        return this.scoreRangeLow != null && this.scoreRangeHigh != null;
    }

    @Nullable
    public Double scoreRangeLow() {
        return this.scoreRangeLow;
    }

    @Nullable
    public Double scoreRangeHigh() {
        return this.scoreRangeHigh;
    }

    @Nullable
    public String scoreRangeUnit() {
        return this.scoreRangeUnit;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        ComponentDef that = (ComponentDef) other;
        return Objects.equals(canonical, that.canonical) && Objects.equals(groupId, that.groupId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(canonical, groupId);
    }

    @Override
    public String toString() {
        return "ComponentDef[canonical='%s', groupId='%s', weight=%s]".formatted(canonical, groupId, weight);
    }
}
