package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Listed
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue

class MeasureAccumulatorTest {

    private val perSubject = member("Encounter/1", false, "M")
    private val perItem = member("Encounter/2", true, "finished")

    private val definition =
        TestMeasure(MeasureScoring.COHORT, "Encounter")
            .populations(INITIALPOPULATION)
            .stratifier("Value")
            .definition()

    @Test
    fun membersWithoutValuesPerItemAreInStrataWhenNobodyHasThem() {
        assertEquals(setOf<String?>("M"), strata(totals().add(perSubject)))
    }

    /**
     * Which members are left out depends on the rest of the cohort, and so on parts not merged yet.
     */
    @Test
    fun membersWithoutValuesPerItemAreLeftOutOfStrataWhenAnyoneHasThem() {
        val expected = setOf<String?>("finished")
        assertEquals(expected, strata(totals().add(perSubject).add(perItem)))
        assertEquals(expected, strata(totals().add(perItem).add(perSubject)))
        assertEquals(expected, strata(totals().add(perSubject).merge(totals().add(perItem))))
        assertEquals(expected, strata(totals().add(perItem).merge(totals().add(perSubject))))
    }

    private fun totals() = MeasureAccumulator(definition)

    private fun strata(totals: MeasureAccumulator): Set<String?> =
        MeasureScorer.score(totals)
            .groups[0]
            .stratifiers[0]
            .strata
            .flatMap { it.values }
            .map { it.display }
            .toSet()

    private fun member(item: String, perItem: Boolean, value: String): MeasureResult {
        val stratum =
            StratumRow(
                setOf(StratumValue(0, value, value)),
                listOf(StratumPopulationRow(1, emptySet(), emptyList(), Listed.NONE)),
            )
        val group =
            GroupResult(
                listOf(ItemRow(item, setOf(INITIALPOPULATION))),
                emptyList(),
                listOf(StratifierResult(perItem, listOf(stratum))),
                emptyList(),
            )
        return MeasureResult(listOf(group), emptyList(), emptyList(), null)
    }

    /** The other part's count would look like that of the whole cohort. */
    @Test
    fun nobodyCountsWhenAnyPartCouldNotUseTheMeasure() {
        val error = EvaluationError(EvaluationError.Stage.BIND, null, "No terminology")
        fun failed() = MeasureAccumulator(CheckedMeasure(definition, error))
        for (merged in
            listOf(
                totals().add(perItem).merge(failed()),
                failed().merge(totals().add(perItem)),
                totals().add(perItem).add(MeasureResult.ofErrors(listOf(error))),
            )) {
            val scored = MeasureScorer.score(merged)
            assertEquals(0, scored.groups[0].populations[0].count)
            assertEquals(emptyList(), scored.groups[0].stratifiers[0].strata)
            assertEquals(listOf(error), scored.errors)
        }
    }

    @Test
    fun totalsOfAnotherMeasureCannotBeMerged() {
        val others =
            MeasureAccumulator(MeasureDef.fromIdAndUrl("Measure/m", "http://example.com/other"))
        assertFailsWith<IllegalArgumentException> { totals().merge(others) }
    }
}
