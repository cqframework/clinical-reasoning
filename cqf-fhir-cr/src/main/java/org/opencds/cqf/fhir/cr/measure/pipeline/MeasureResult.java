package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;
import java.util.Set;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;

/**
 * One subject's results for one measure, as keys, flags and numbers. It holds no CQL values or FHIR
 * objects, so it can be stored, or sent to another process to be aggregated.
 * <p>
 * Lists are in the order of the measure's definition: a group result for each group, and a
 * stratifier result for each stratifier.
 *
 * @param details only for individual reports
 */
public record MeasureResult(
        List<GroupResult> groups,
        List<SdeRow> sdes,
        List<EvaluationError> errors,
        @Nullable IndividualDetails details) implements Serializable {

    static MeasureResult ofErrors(List<EvaluationError> errors) {
        return new MeasureResult(List.of(), List.of(), List.copyOf(errors), null);
    }

    /** @param listed for each population, only for subject lists, or else empty */
    public record GroupResult(
            List<ItemRow> items,
            List<ObservationRow> observations,
            List<StratifierResult> stratifiers,
            List<Listed> listed)
            implements Serializable {}

    /**
     * Who and what a subject list names in a population or stratum.
     *
     * @param resources references to the items that are resources
     */
    public record Listed(Set<String> subjects, List<String> resources) implements Serializable {
        static final Listed NONE = new Listed(Set.of(), List.of());
    }

    /**
     * An item that any population's criteria returned.
     *
     * @param itemKey the subject for a boolean basis, and otherwise the resource reference or value
     * @param populations those that it counts in, which can be none
     */
    public record ItemRow(String itemKey, Set<MeasurePopulationType> populations) implements Serializable {}

    /**
     * What an observation function returned for an item that counts.
     *
     * @param population the position of the measure-observation population in its group
     */
    public record ObservationRow(int population, @Nullable String itemKey, ObservedValue observed)
            implements Serializable {}

    /**
     * @param present false when the function returned nothing for the item. The item still counts, but
     *     it takes no part in the aggregate.
     */
    public record ObservedValue(boolean present, @Nullable Double value) implements Serializable {}

    /**
     * @param perItem whether any component gave a value for each item, or several for the subject,
     *     rather than one for the subject
     */
    public record StratifierResult(boolean perItem, List<StratumRow> strata) implements Serializable {}

    /** The subject's part of one stratum. */
    public record StratumRow(Set<StratumValue> values, List<StratumPopulationRow> populations)
            implements Serializable {}

    /**
     * @param count how many times the subject counts in the stratum's population
     * @param criteriaItems for a criteria stratifier, the items behind the count, or else empty
     * @param listed only for subject lists, or else empty
     */
    public record StratumPopulationRow(
            int count, Set<String> criteriaItems, List<ObservedValue> observations, Listed listed)
            implements Serializable {}

    /**
     * A component's value. The key alone decides which stratum it belongs to.
     *
     * @param component the position of the component in its stratifier
     */
    public record StratumValue(int component, String key, String display) implements Serializable {
        @Override
        public boolean equals(Object other) {
            return other instanceof StratumValue that && component == that.component && key.equals(that.key);
        }

        @Override
        public int hashCode() {
            return 31 * component + key.hashCode();
        }
    }

    /**
     * A distinct supplemental data value.
     *
     * @param sde the position of the supplemental data element in its measure
     * @param count how many times the subject has the value
     * @param resource set when the value is a resource
     */
    public record SdeRow(
            int sde,
            String valueKey,
            String display,
            long count,
            @Nullable SdeResource resource) implements Serializable {}

    /**
     * @param reference such as {@code Encounter/1}
     * @param json the resource, or null when the measure's criteria also used it, because a report
     *     then refers to it and does not contain it
     */
    public record SdeResource(String reference, @Nullable String json) implements Serializable {}
}
