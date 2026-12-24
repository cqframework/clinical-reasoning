package org.opencds.cqf.fhir.cr.measure.pipeline

import java.util.stream.Collector

/** The pipeline's aggregation for Java streams. */
object MeasureCollectors {

    /** Collects rows into totals for each measure of the plan, in its order. */
    @JvmStatic
    fun toAccumulators(
        plan: EvaluationPlan
    ): Collector<SubjectResult, *, List<MeasureAccumulator>> =
        Collector.of(
            { MeasurePipeline.newAccumulators(plan) },
            MeasurePipeline::add,
            MeasurePipeline::merge,
        )
}
