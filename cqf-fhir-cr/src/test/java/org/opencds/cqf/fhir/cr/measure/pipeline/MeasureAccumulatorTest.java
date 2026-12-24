package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;

class MeasureAccumulatorTest {

    private static final MeasureResult PER_SUBJECT = member("Encounter/1", false, "M");
    private static final MeasureResult PER_ITEM = member("Encounter/2", true, "finished");

    private final MeasureDef definition = new TestMeasure(MeasureScoring.COHORT, "Encounter")
            .populations(MeasurePopulationType.INITIALPOPULATION)
            .stratifier("Value")
            .definition();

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
        var group = MeasureScorer.score(totals).groups().get(0);
        return group.stratifiers().get(0).strata().stream()
                .flatMap(stratum -> stratum.values().stream())
                .map(StratumValue::display)
                .collect(Collectors.toSet());
    }

    private static MeasureResult member(String item, boolean perItem, String value) {
        var initialPopulation = EnumSet.of(MeasurePopulationType.INITIALPOPULATION);
        var stratum = new StratumRow(
                Set.of(new StratumValue(0, value, value)),
                List.of(new StratumPopulationRow(1, Set.of(), List.of(), MeasureResult.Members.NONE)));
        return new MeasureResult(
                List.of(new GroupResult(
                        List.of(new ItemRow(item, initialPopulation)),
                        List.of(),
                        List.of(new StratifierResult(perItem, List.of(stratum))),
                        List.of())),
                List.of(),
                List.of(),
                null);
    }

    @Test
    void totalsOfAnotherMeasureCannotBeMerged() {
        var totals = new MeasureAccumulator(definition);
        var others = new MeasureAccumulator(MeasureDef.fromIdAndUrl(definition.idType(), "http://example.com/other"));
        assertThrows(IllegalArgumentException.class, () -> totals.merge(others));
    }
}
