package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Listed;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;

/**
 * Totals for one measure over any number of subjects. A cohort can be split, each part accumulated
 * separately, and the parts merged in any order: the totals are the same as for the whole.
 * <p>
 * One subject's rows are totals too, of a cohort of one.
 * <p>
 * Its size depends on the number of strata and distinct supplemental data values and not on the
 * number of subjects, except for subject lists, medians, and criteria stratifiers with a non-boolean basis.
 */
public final class MeasureAccumulator implements Serializable {

    private final MeasureDef definition;
    private final List<GroupTotals> groups;
    private final List<Map<String, SdeTotal>> sdes = new ArrayList<>();
    // Each part of a cohort finds the same error in a measure
    private final Set<EvaluationError> errors = new LinkedHashSet<>();

    @Nullable
    private IndividualDetails details;

    public MeasureAccumulator(MeasureDef definition) {
        this.definition = definition;
        this.groups = definition.groups().stream().map(GroupTotals::new).toList();
        definition.sdes().forEach(sde -> sdes.add(new LinkedHashMap<>()));
    }

    /** A measure with an error keeps it, however many subjects there are. */
    public MeasureAccumulator(CheckedMeasure measure) {
        this(measure.definition());
        if (measure.error() != null) {
            errors.add(measure.error());
        }
    }

    public MeasureAccumulator add(MeasureResult result) {
        for (int i = 0; i < result.groups().size(); i++) {
            groups.get(i).add(result.groups().get(i));
        }
        for (SdeRow row : result.sdes()) {
            sdes.get(row.sde()).merge(row.valueKey(), SdeTotal.of(row), SdeTotal::plus);
        }
        errors.addAll(result.errors());
        addDetails(result.details());
        return this;
    }

    private void addDetails(@Nullable IndividualDetails other) {
        if (other != null) {
            if (details != null) {
                throw new IllegalStateException("An individual report has only one subject");
            }
            details = other;
        }
    }

    /** Adds the other's totals to this one. The other must not be used afterwards. */
    public MeasureAccumulator merge(MeasureAccumulator other) {
        if (!definition.equals(other.definition)) {
            throw new IllegalArgumentException(
                    "Totals of %s cannot be merged into those of %s".formatted(other.definition, definition));
        }
        for (int i = 0; i < groups.size(); i++) {
            groups.get(i).merge(other.groups.get(i));
        }
        for (int i = 0; i < sdes.size(); i++) {
            var mine = sdes.get(i);
            other.sdes.get(i).forEach((key, total) -> mine.merge(key, total, SdeTotal::plus));
        }
        errors.addAll(other.errors);
        addDetails(other.details);
        return this;
    }

    public MeasureDef definition() {
        return definition;
    }

    public List<EvaluationError> errors() {
        return List.copyOf(errors);
    }

    @Nullable
    IndividualDetails details() {
        return details;
    }

    List<GroupTotals> groups() {
        return groups;
    }

    /** By value key, for each supplemental data element. */
    List<Map<String, SdeTotal>> sdes() {
        return sdes;
    }

    /** Totals for one population, of a group or a stratum. */
    static final class PopulationTotals implements Serializable {
        private int count = 0;
        private final Set<String> criteriaItems = new HashSet<>();
        private final ObservationTotals observations;
        private int observationCount = 0;
        private final Set<String> subjects = new LinkedHashSet<>();
        private final List<String> resources = new ArrayList<>();

        private PopulationTotals(PopulationDef population) {
            this.observations = new ObservationTotals(population.getAggregateMethod());
        }

        private void add(StratumPopulationRow row) {
            count += row.count();
            criteriaItems.addAll(row.criteriaItems());
            row.observations().forEach(observations::add);
            add(row.listed());
        }

        private void add(Listed listed) {
            subjects.addAll(listed.subjects());
            resources.addAll(listed.resources());
        }

        private void merge(PopulationTotals other) {
            count += other.count;
            criteriaItems.addAll(other.criteriaItems);
            observations.merge(other.observations);
            observationCount += other.observationCount;
            subjects.addAll(other.subjects);
            resources.addAll(other.resources);
        }

        int count() {
            return count;
        }

        /** The number of distinct criteria items, which can be the same for several subjects. */
        int distinctCriteriaItems() {
            return criteriaItems.size();
        }

        int observationCount() {
            return observationCount;
        }

        Set<String> subjects() {
            return subjects;
        }

        List<String> resources() {
            return resources;
        }

        ObservationTotals observations() {
            return observations;
        }

        private static List<PopulationTotals> forEach(List<PopulationDef> populations) {
            return populations.stream().map(PopulationTotals::new).toList();
        }

        private static void merge(List<PopulationTotals> into, List<PopulationTotals> from) {
            for (int i = 0; i < into.size(); i++) {
                into.get(i).merge(from.get(i));
            }
        }
    }

    static final class GroupTotals implements Serializable {
        private final GroupDef group;
        private final List<PopulationTotals> populations;
        private final List<StratifierTotals> stratifiers;

        private GroupTotals(GroupDef group) {
            this.group = group;
            this.populations = PopulationTotals.forEach(group.populations());
            this.stratifiers = group.stratifiers().stream()
                    .map(stratifier -> new StratifierTotals(group, stratifier))
                    .toList();
        }

        private void add(GroupResult result) {
            for (int i = 0; i < populations.size(); i++) {
                var type = group.populations().get(i).type();
                int counted = 0;
                for (var item : result.items()) {
                    if (item.populations().contains(type)) {
                        counted++;
                    }
                }
                for (var row : result.observations()) {
                    if (row.population() == i) {
                        populations.get(i).observations.add(row.observed());
                        populations.get(i).observationCount++;
                        counted++;
                    }
                }
                populations.get(i).count += group.isBooleanBasis() ? Math.min(counted, 1) : counted;
            }
            for (int i = 0; i < result.listed().size(); i++) {
                populations.get(i).add(result.listed().get(i));
            }
            for (int i = 0; i < result.stratifiers().size(); i++) {
                stratifiers.get(i).add(result.stratifiers().get(i));
            }
        }

        private void merge(GroupTotals other) {
            PopulationTotals.merge(populations, other.populations);
            for (int i = 0; i < stratifiers.size(); i++) {
                stratifiers.get(i).merge(other.stratifiers.get(i));
            }
        }

        List<PopulationTotals> populations() {
            return populations;
        }

        List<StratifierTotals> stratifiers() {
            return stratifiers;
        }
    }

    static final class StratifierTotals implements Serializable {
        private final GroupDef group;
        private boolean anyPerItem = false;

        // Once any subject has values per item, subjects that have none are left out of the stratifier.
        // That is only known when all subjects have been added, so their strata are kept apart.
        private final Map<Set<StratumValue>, List<PopulationTotals>> perItem = new LinkedHashMap<>();
        private final Map<Set<StratumValue>, List<PopulationTotals>> perSubject = new LinkedHashMap<>();

        private StratifierTotals(GroupDef group, StratifierDef stratifier) {
            this.group = group;
            if (stratifier.isCriteriaStratifier()) {
                // Always has its one stratum, even if no subject is in it
                stratum(perSubject, Set.of());
            }
        }

        private List<PopulationTotals> stratum(
                Map<Set<StratumValue>, List<PopulationTotals>> strata, Set<StratumValue> values) {
            return strata.computeIfAbsent(values, k -> PopulationTotals.forEach(group.populations()));
        }

        private void add(StratifierResult result) {
            anyPerItem |= result.perItem();
            var strata = result.perItem() ? perItem : perSubject;
            for (StratumRow row : result.strata()) {
                var totals = stratum(strata, row.values());
                for (int i = 0; i < totals.size(); i++) {
                    totals.get(i).add(row.populations().get(i));
                }
            }
        }

        private void merge(StratifierTotals other) {
            anyPerItem |= other.anyPerItem;
            other.perItem.forEach((values, totals) -> PopulationTotals.merge(stratum(perItem, values), totals));
            other.perSubject.forEach((values, totals) -> PopulationTotals.merge(stratum(perSubject, values), totals));
        }

        Map<Set<StratumValue>, List<PopulationTotals>> strata() {
            return anyPerItem ? perItem : perSubject;
        }
    }

    record SdeTotal(String display, long count, @Nullable SdeResource resource) implements Serializable {
        private static SdeTotal of(SdeRow row) {
            return new SdeTotal(row.display(), row.count(), row.resource());
        }

        private SdeTotal plus(SdeTotal other) {
            // A resource that any subject's criteria used is referred to and not contained
            var merged = resource == null || resource.json() == null ? resource : other.resource;
            return new SdeTotal(display, count + other.count, merged);
        }
    }
}
