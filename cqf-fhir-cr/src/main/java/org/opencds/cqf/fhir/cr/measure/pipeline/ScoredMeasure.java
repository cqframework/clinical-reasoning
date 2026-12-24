package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.SdeDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;

/**
 * Everything that a report says about a measure, for one subject or for a cohort, in terms that are the
 * same for every FHIR version. {@link MeasureScorer} makes it, and the report builder of a FHIR
 * version only has to write it down. Everything is in the order of the definition.
 *
 * @param undeclaredEvidence encoded results of expressions that the measure does not declare, by name.
 *     Only individual reports have it.
 */
public record ScoredMeasure(
        MeasureDef def,
        List<Group> groups,
        List<Sde> sdes,
        List<EvaluationError> errors,
        SortedMap<String, String> undeclaredEvidence) {

    public record Group(
            GroupDef def, @Nullable Double score, List<Population> populations, List<Stratifier> stratifiers) {

        /** The first population of the type, or null. */
        @Nullable
        public Population population(MeasurePopulationType type) {
            return populations.stream()
                    .filter(population -> population.def().type() == type)
                    .findFirst()
                    .orElse(null);
        }

        @Nullable
        public Population population(@Nullable String id) {
            return populations.stream()
                    .filter(population ->
                            id != null && id.equals(population.def().id()))
                    .findFirst()
                    .orElse(null);
        }
    }

    /**
     * A population of a group or of a stratum.
     *
     * @param observationCount how many observations count, for a measure observation
     * @param observationTotal the observations combined by the aggregate method, for a measure observation
     * @param subjects references to the subjects, only for subject lists
     * @param resources references to the items, only for subject lists
     * @param evaluatedReferences the resources that the criteria used, only for individual reports
     * @param evidence encoded results of supporting evidence, only for individual reports
     */
    public record Population(
            PopulationDef def,
            int count,
            int observationCount,
            @Nullable Double observationTotal,
            Set<String> subjects,
            List<String> resources,
            Set<String> evaluatedReferences,
            List<String> evidence,
            @Nullable ComplianceDates complianceDates) {}

    public record Stratifier(StratifierDef def, List<Stratum> strata) {}

    /** @param values one for each component, or none for a criteria stratifier */
    public record Stratum(
            Set<StratumValue> values, @Nullable Double score, List<Population> populations) {}

    /**
     * @param evaluatedReferences the resources that the expression used. Reports about several subjects
     *     have only those that are themselves a value.
     */
    public record Sde(SdeDef def, List<SdeValue> values, Set<String> evaluatedReferences) {}

    public record SdeValue(
            String key,
            String display,
            long count,
            @Nullable SdeResource resource) {}
}
