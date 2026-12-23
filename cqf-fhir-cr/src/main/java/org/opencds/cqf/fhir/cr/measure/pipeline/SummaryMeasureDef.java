package org.opencds.cqf.fhir.cr.measure.pipeline;

import ca.uhn.fhir.context.FhirContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureMultiSubjectEvaluator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportDefScorer;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.StratumDef;
import org.opencds.cqf.fhir.cr.measure.common.StratumPopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.StratumValueDef;
import org.opencds.cqf.fhir.cr.measure.common.StratumValueWrapper;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.GroupTotals;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.PopulationTotals;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.SdeTotal;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator.StratifierTotals;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureDefinition.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;

/**
 * Presents a cohort's totals as a scored {@link MeasureDef}, so that summaries are scored and rendered
 * by the same code as every other report. It has counts and scores but no subjects or resources, so
 * it can only be used for summary reports.
 */
final class SummaryMeasureDef {

    private SummaryMeasureDef() {}

    static MeasureDef of(FhirContext fhirContext, MeasureAccumulator totals) {
        var definition = totals.definition();
        var groups = new java.util.ArrayList<GroupDef>();
        for (int i = 0; i < definition.groups().size(); i++) {
            groups.add(groupDef(definition.groups().get(i), totals.groups().get(i)));
        }
        var def = definition.newDef(groups);
        for (int i = 0; i < def.sdes().size(); i++) {
            var sde = def.sdes().get(i);
            totals.sdes().get(i).forEach((key, total) -> {
                sde.getAccumulatedValues().put(sdeValue(fhirContext, key, total), total.count());
                if (total.resource() != null && total.resource().json() == null) {
                    sde.addEvaluatedReference(total.resource().reference());
                }
            });
        }
        totals.errors().forEach(def::addError);
        new MeasureReportDefScorer().score(def.url(), def);
        return def;
    }

    private static GroupDef groupDef(MeasureDefinition.Group group, GroupTotals totals) {
        var remaining = totals.populations().iterator();
        var def =
                MeasureDefinition.newGroupDef(group, population -> new SummaryPopulation(population, remaining.next()));
        for (int i = 0; i < def.stratifiers().size(); i++) {
            var stratifier = def.stratifiers().get(i);
            stratifier.addAllStratum(
                    strata(def, stratifier, totals.stratifiers().get(i)));
        }
        return def;
    }

    private static List<StratumDef> strata(GroupDef group, StratifierDef stratifier, StratifierTotals totals) {
        return totals.strata().entrySet().stream()
                .map(entry -> stratumDef(group, stratifier, entry))
                .toList();
    }

    private static StratumDef stratumDef(
            GroupDef group, StratifierDef stratifier, Map.Entry<Set<StratumValue>, List<PopulationTotals>> stratum) {
        var remaining = stratum.getValue().iterator();
        List<StratumPopulationDef> populations = group.populations().stream()
                .map(population -> (StratumPopulationDef)
                        new SummaryStratumPopulation(group, stratifier, population, remaining.next()))
                .toList();
        var values = stratum.getKey().stream()
                .map(value -> new StratumValueDef(
                        new KeyedValue(value.key(), value.display(), value.display()),
                        stratifier.components().get(value.component())))
                .collect(Collectors.toSet());
        return new StratumDef(
                populations,
                values,
                List.of(),
                MeasureMultiSubjectEvaluator.buildMeasureObservationCacheIfApplicable(group, populations));
    }

    private static KeyedValue sdeValue(FhirContext fhirContext, String key, SdeTotal total) {
        Object value = total.resource() == null ? total.display() : resource(fhirContext, total.resource());
        return new KeyedValue(key, total.display(), value);
    }

    private static IBaseResource resource(FhirContext fhirContext, SdeResource resource) {
        if (resource.json() != null) {
            return fhirContext.newJsonParser().parseResource(resource.json());
        }
        // Only referred to, so its identity is enough
        var type = resource.reference().substring(0, resource.reference().indexOf('/'));
        var stub = fhirContext.getResourceDefinition(type).newInstance();
        stub.setId(resource.reference());
        return stub;
    }

    /** A value whose key and text were worked out when its member was evaluated. */
    private static final class KeyedValue extends StratumValueWrapper {
        private final String key;
        private final String display;

        private KeyedValue(String key, String display, Object value) {
            super(value);
            this.key = key;
            this.display = display;
        }

        @Override
        public String getKey() {
            return key;
        }

        @Override
        public String getValueAsString() {
            return display;
        }
    }

    private static final class SummaryPopulation extends PopulationDef {
        private final PopulationTotals totals;

        private SummaryPopulation(Population population, PopulationTotals totals) {
            super(
                    population.id(),
                    population.code(),
                    population.type(),
                    population.expression(),
                    population.basis(),
                    population.criteriaReference(),
                    population.aggregateMethod(),
                    List.of());
            this.totals = totals;
        }

        @Override
        public int getCount() {
            return totals.count();
        }

        @Override
        public QuantityDef aggregateObservations() {
            return totals.observations().aggregate();
        }
    }

    private static final class SummaryStratumPopulation extends StratumPopulationDef {
        private final PopulationTotals totals;
        private final boolean countsDistinctItems;

        private SummaryStratumPopulation(
                GroupDef group, StratifierDef stratifier, PopulationDef population, PopulationTotals totals) {
            super(
                    population,
                    Set.of(),
                    Set.of(),
                    List.of(),
                    stratifier.getStratifierType(),
                    group.getPopulationBasis());
            this.totals = totals;
            this.countsDistinctItems =
                    stratifier.getStratifierType() == MeasureStratifierType.CRITERIA && !group.isBooleanBasis();
        }

        @Override
        public int getCount() {
            return countsDistinctItems ? totals.distinctCriteriaItems() : totals.count();
        }

        @Override
        public QuantityDef aggregateObservations() {
            return totals.observations().aggregate();
        }
    }
}
