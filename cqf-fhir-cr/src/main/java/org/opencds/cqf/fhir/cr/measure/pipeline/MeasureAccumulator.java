package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureDefinition.Group;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureDefinition.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureDefinition.Stratifier;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;

/**
 * Totals for one measure over any number of members. A cohort can be split, each part accumulated
 * separately, and the parts merged in any order: the totals are the same as for the whole.
 * <p>
 * Its size depends on the number of strata and distinct supplemental data values and not on the
 * number of members, except for medians and for criteria stratifiers with a non-boolean basis.
 */
public final class MeasureAccumulator implements Serializable {

    private final MeasureDefinition definition;
    private final List<GroupTotals> groups;
    private final List<Map<String, SdeTotal>> sdes = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    public MeasureAccumulator(MeasureDefinition definition) {
        this.definition = definition;
        this.groups = definition.groups().stream().map(GroupTotals::new).toList();
        definition.sdes().forEach(sde -> sdes.add(new LinkedHashMap<>()));
    }

    public MeasureAccumulator add(MeasureResult result) {
        for (int i = 0; i < result.groups().size(); i++) {
            groups.get(i).add(result.groups().get(i));
        }
        for (SdeRow row : result.sdes()) {
            sdes.get(row.sde()).merge(row.valueKey(), SdeTotal.of(row), SdeTotal::plus);
        }
        errors.addAll(result.errors());
        return this;
    }

    /** Adds the other's totals to this one. The other must not be used afterwards. */
    public MeasureAccumulator merge(MeasureAccumulator other) {
        for (int i = 0; i < groups.size(); i++) {
            groups.get(i).merge(other.groups.get(i));
        }
        for (int i = 0; i < sdes.size(); i++) {
            var mine = sdes.get(i);
            other.sdes.get(i).forEach((key, total) -> mine.merge(key, total, SdeTotal::plus));
        }
        errors.addAll(other.errors);
        return this;
    }

    public MeasureDefinition definition() {
        return definition;
    }

    public List<String> errors() {
        return errors;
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

        private PopulationTotals(Population population) {
            this.observations = new ObservationTotals(population.aggregateMethod());
        }

        private void add(StratumPopulationRow row) {
            count += row.count();
            criteriaItems.addAll(row.criteriaItems());
            row.observations().forEach(observations::add);
        }

        private void merge(PopulationTotals other) {
            count += other.count;
            criteriaItems.addAll(other.criteriaItems);
            observations.merge(other.observations);
        }

        int count() {
            return count;
        }

        /** The number of distinct criteria items, which can be the same for several members. */
        int distinctCriteriaItems() {
            return criteriaItems.size();
        }

        ObservationTotals observations() {
            return observations;
        }

        private static List<PopulationTotals> forEach(List<Population> populations) {
            return populations.stream().map(PopulationTotals::new).toList();
        }

        private static void merge(List<PopulationTotals> into, List<PopulationTotals> from) {
            for (int i = 0; i < into.size(); i++) {
                into.get(i).merge(from.get(i));
            }
        }
    }

    static final class GroupTotals implements Serializable {
        private final Group group;
        private final List<PopulationTotals> populations;
        private final List<StratifierTotals> stratifiers;

        private GroupTotals(Group group) {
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
                    if (item.applied().contains(type)) {
                        counted++;
                    }
                }
                for (var row : result.observations()) {
                    if (row.population() == i) {
                        populations.get(i).observations.add(row.observed());
                        counted++;
                    }
                }
                populations.get(i).count += group.isBooleanBasis() ? Math.min(counted, 1) : counted;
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
        private final Group group;
        private boolean anyPerItem = false;

        // Once any member has values per item, members that have none are left out of the stratifier.
        // That is only known when all members have been added, so their strata are kept apart.
        private final Map<Set<StratumValue>, List<PopulationTotals>> perItem = new LinkedHashMap<>();
        private final Map<Set<StratumValue>, List<PopulationTotals>> perSubject = new LinkedHashMap<>();

        private StratifierTotals(Group group, Stratifier stratifier) {
            this.group = group;
            if (stratifier.type() == MeasureStratifierType.CRITERIA) {
                // Always has its one stratum, even if no member is in it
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
            // A resource that any member's criteria used is referred to and not contained
            var merged = resource == null || resource.json() == null ? resource : other.resource;
            return new SdeTotal(display, count + other.count, merged);
        }
    }
}
