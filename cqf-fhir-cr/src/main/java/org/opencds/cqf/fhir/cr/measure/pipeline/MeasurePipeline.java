package org.opencds.cqf.fhir.cr.measure.pipeline;

import ca.uhn.fhir.context.FhirContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collector;
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;

/**
 * Measure evaluation as a flow of rows. A batch of members goes in, and every member is evaluated
 * against every measure of the plan, one member at a time:
 * <pre>
 * members ─ evaluate ─ rows ─┬─ individuals ─────────── score ─ report for each member and measure
 *                            └─ aggregate ─ (merge) ─── score ─ report for each measure
 * </pre>
 * An individual report leaves the flow early, with only its member's rows. All other reports need
 * the rows of every member, but only as totals, and nothing is kept of a member once its rows have
 * been added to those. One member, or one measure, is a batch of one.
 * <p>
 * Rows and totals are serializable, so a cohort can be divided between processes.
 */
public final class MeasurePipeline {

    private final EvaluationPlan plan;
    private final MemberEvaluator evaluator;

    /**
     * @param fhirContext for the version of the CQL results, which are reduced to rows that no longer
     *     depend on it
     */
    public MeasurePipeline(
            FhirContext fhirContext,
            EvaluationPlan plan,
            PopulationBasisValidator validator,
            EvidenceEncoder evidenceEncoder) {
        this.plan = plan;
        this.evaluator = new MemberEvaluator(fhirContext, validator, plan, evidenceEncoder);
    }

    /** Evaluates every measure for each member in turn. */
    public void evaluate(MemberResults members, Consumer<SubjectResult> rows) {
        members.forEach((subjectId, cqlResults) -> rows.accept(toRows(subjectId, cqlResults)));
    }

    /**
     * Takes the members through to scores, by the way out that the plan's kind of report needs.
     *
     * @param scored takes the measures of the plan, in its order: once for each member with the
     *     member's reference if reports are individual, and otherwise once with null
     */
    public void run(MemberResults members, BiConsumer<String, List<ScoredMeasure>> scored) {
        if (plan.isIndividual()) {
            individuals(members, scored);
        } else {
            scored.accept(null, total(members));
        }
    }

    /** Scores of all the members together, whatever kind of report the plan is for. */
    List<ScoredMeasure> total(MemberResults members) {
        return score(aggregate(members));
    }

    private void individuals(MemberResults members, BiConsumer<String, List<ScoredMeasure>> scored) {
        // Errors that belong to no member, such as a library that cannot be used, concern every member
        var shared = new ArrayList<SubjectResult>();
        evaluate(members, rows -> {
            if (rows.subjectId() == null) {
                shared.add(rows);
                return;
            }
            var own = newAccumulators(plan);
            shared.forEach(errors -> add(own, errors));
            add(own, rows);
            scored.accept(rows.subjectId(), score(own));
        });
    }

    private static List<ScoredMeasure> score(List<MeasureAccumulator> totals) {
        return totals.stream().map(MeasureScorer::score).toList();
    }

    /** @return totals over all the members, for each measure of the plan in its order */
    public List<MeasureAccumulator> aggregate(MemberResults members) {
        var totals = newAccumulators(plan);
        evaluate(members, rows -> add(totals, rows));
        return totals;
    }

    /** Collects rows into totals for each measure of the plan, in its order. */
    public static Collector<SubjectResult, ?, List<MeasureAccumulator>> toAccumulators(EvaluationPlan plan) {
        return Collector.of(() -> newAccumulators(plan), MeasurePipeline::add, (left, right) -> {
            for (int i = 0; i < left.size(); i++) {
                left.get(i).merge(right.get(i));
            }
            return left;
        });
    }

    private static List<MeasureAccumulator> newAccumulators(EvaluationPlan plan) {
        return plan.measures().stream().map(MeasureAccumulator::new).toList();
    }

    private static void add(List<MeasureAccumulator> totals, SubjectResult rows) {
        for (int i = 0; i < totals.size(); i++) {
            totals.get(i).add(rows.measures().get(i));
        }
    }

    private SubjectResult toRows(String subjectId, CompositeEvaluationResultsPerMeasure cqlResults) {
        var rows = new ArrayList<MeasureResult>();
        for (MeasureDef measure : plan.measures()) {
            var errors = cqlResults.errorsFor(measure);
            var results =
                    subjectId == null ? null : cqlResults.resultsFor(measure).get(subjectId);
            rows.add(
                    results == null
                            ? MeasureResult.ofErrors(errors)
                            : evaluator.evaluate(measure, subjectId, results, errors));
        }
        return new SubjectResult(subjectId, rows);
    }
}
