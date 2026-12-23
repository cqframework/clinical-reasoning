package org.opencds.cqf.fhir.cr.measure.pipeline;

import ca.uhn.fhir.context.FhirContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collector;
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;

/**
 * Evaluates measures one member at a time, keeping nothing of a member once its rows have been handed
 * on. To summarize a cohort, fold the rows into a {@link MeasureAccumulator} for each measure:
 * <pre>
 * var totals = pipeline.summarize(subjectIds);
 * var scored = MeasurePipeline.score(fhirContext, totals.get(0));
 * </pre>
 * Parts of a cohort can be summarized in different processes and merged before scoring.
 * <p>
 * Not thread-safe, like the engine it uses.
 */
public final class MeasurePipeline {

    private final MeasureSession session;
    private final EvaluationPlan plan;
    private final SubjectEvaluator evaluator;

    /**
     * @param session evaluates the CQL. It must cover the plan's measures and use the same
     *     membership rules.
     */
    public MeasurePipeline(
            FhirContext fhirContext, MeasureSession session, EvaluationPlan plan, PopulationBasisValidator validator) {
        this.session = session;
        this.plan = plan;
        this.evaluator = new SubjectEvaluator(fhirContext, validator, plan.rules());
    }

    /**
     * Evaluates every measure for each subject in turn.
     *
     * @param subjectIds subject references, such as {@code Patient/123}, read as they are needed
     */
    public void evaluate(Iterable<String> subjectIds, Consumer<SubjectResult> results) {
        session.evaluateEach(subjectIds, (subjectId, cqlResults) -> results.accept(toRows(subjectId, cqlResults)));
    }

    /** @return totals for each measure of the plan, in its order */
    public List<MeasureAccumulator> summarize(Iterable<String> subjectIds) {
        var totals = newAccumulators(plan);
        evaluate(subjectIds, result -> add(totals, result));
        return totals;
    }

    /** Collects results into totals for each measure of the plan, in its order. */
    public static Collector<SubjectResult, ?, List<MeasureAccumulator>> toAccumulators(EvaluationPlan plan) {
        return Collector.of(() -> newAccumulators(plan), MeasurePipeline::add, (left, right) -> {
            for (int i = 0; i < left.size(); i++) {
                left.get(i).merge(right.get(i));
            }
            return left;
        });
    }

    /** A scored def with the totals' counts, for building a summary report. It has no subjects or resources. */
    public static MeasureDef score(FhirContext fhirContext, MeasureAccumulator totals) {
        return SummaryMeasureDef.of(fhirContext, totals);
    }

    private static List<MeasureAccumulator> newAccumulators(EvaluationPlan plan) {
        return plan.measures().stream().map(MeasureAccumulator::new).toList();
    }

    private static void add(List<MeasureAccumulator> totals, SubjectResult result) {
        for (int i = 0; i < totals.size(); i++) {
            totals.get(i).add(result.measures().get(i));
        }
    }

    private SubjectResult toRows(String subjectId, CompositeEvaluationResultsPerMeasure cqlResults) {
        var rows = new ArrayList<MeasureResult>();
        for (MeasureDefinition definition : plan.measures()) {
            var memberDef = definition.newDef();
            var resultsBySubject = cqlResults.processMeasureForSuccessOrFailure(memberDef);
            var results = subjectId == null ? null : resultsBySubject.get(subjectId);
            rows.add(
                    results == null
                            ? MeasureResult.ofErrors(memberDef.errors())
                            : evaluator.evaluate(memberDef, subjectId, results));
        }
        return new SubjectResult(subjectId, rows);
    }
}
