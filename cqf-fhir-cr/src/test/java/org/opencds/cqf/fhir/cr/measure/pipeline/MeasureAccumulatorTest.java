package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ca.uhn.fhir.context.FhirContext;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.IdType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.opencds.cqf.fhir.cr.measure.common.CodeDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;

class MeasureAccumulatorTest {

    private static final CodeDef ENCOUNTER = new CodeDef(null, "Encounter");
    private static final MeasureResult PER_SUBJECT = member("Encounter/1", false, "M");
    private static final MeasureResult PER_ITEM = member("Encounter/2", true, "finished");

    private final MeasureDefinition definition = new MeasureDefinition(
            new IdType("Measure/m"),
            "http://example.com/Measure/m",
            null,
            List.of(new MeasureDefinition.Group(
                    "group",
                    null,
                    MeasureScoring.COHORT,
                    false,
                    null,
                    ENCOUNTER,
                    List.of(new MeasureDefinition.Population(
                            "ip",
                            null,
                            MeasurePopulationType.INITIALPOPULATION,
                            "Encounters",
                            ENCOUNTER,
                            null,
                            null,
                            List.of())),
                    List.of(new MeasureDefinition.Stratifier(
                            "stratifier",
                            null,
                            null,
                            MeasureStratifierType.NON_SUBJECT_VALUE,
                            List.of(new MeasureDefinition.Component("component", null, "Value")))))),
            List.of());

    @Test
    void membersWithoutValuesPerItemAreInStrataWhenNobodyHasThem() {
        assertEquals(Set.of("M"), strata(totals().add(PER_SUBJECT)));
    }

    /** Which members are left out depends on the rest of the cohort, and so on parts not merged yet. */
    @Test
    void membersWithoutValuesPerItemAreLeftOutOfStrataWhenAnyoneHasThem() {
        assertEquals(Set.of("finished"), strata(totals().add(PER_SUBJECT).add(PER_ITEM)));
        assertEquals(Set.of("finished"), strata(totals().add(PER_ITEM).add(PER_SUBJECT)));
        assertEquals(Set.of("finished"), strata(totals().add(PER_SUBJECT).merge(totals().add(PER_ITEM))));
        assertEquals(Set.of("finished"), strata(totals().add(PER_ITEM).merge(totals().add(PER_SUBJECT))));
    }

    private MeasureAccumulator totals() {
        return new MeasureAccumulator(definition);
    }

    private static Set<String> strata(MeasureAccumulator totals) {
        var group = MeasurePipeline.score(FhirContext.forR4Cached(), totals)
                .groups()
                .get(0);
        return group.stratifiers().get(0).getStratum().stream()
                .flatMap(stratum -> stratum.valueDefs().stream())
                .map(value -> value.value().getValueAsString())
                .collect(Collectors.toSet());
    }

    private static MeasureResult member(String item, boolean perItem, String value) {
        var initialPopulation = EnumSet.of(MeasurePopulationType.INITIALPOPULATION);
        var stratum = new StratumRow(
                Set.of(new StratumValue(0, value, value)), List.of(new StratumPopulationRow(1, Set.of(), List.of())));
        return new MeasureResult(
                List.of(new GroupResult(
                        List.of(new ItemRow(item, initialPopulation, initialPopulation)),
                        List.of(),
                        List.of(new StratifierResult(perItem, List.of(stratum))))),
                List.of(),
                List.of());
    }
}
