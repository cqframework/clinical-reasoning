package org.opencds.cqf.fhir.cr.measure.pipeline;

import ca.uhn.fhir.context.FhirContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collector;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;

/**
 * Measure evaluation from end to end. {@link org.opencds.cqf.fhir.cr.measure.MeasureService} connects it to
 * the operations of a server. A batch of members goes in, and every member is evaluated against every
 * measure of the plan, one member at a time:
 * <pre>
 *               one member's turn
 *           ┌───────────┴────────────┐
 * members ─ CQL ─ membership ─ functions ─ rows ─┬─ individuals ─────────── score ─ report for each member and measure
 *                                                └─ aggregate ─ (merge) ─── score ─ report for each measure
 * </pre>
 * <ol>
 *   <li><b>CQL</b>: {@link MemberResults} gives each member a turn, in which a
 *       {@link org.opencds.cqf.fhir.cr.measure.common.MeasureSession} evaluates the CQL of all measures at
 *       once.
 *   <li><b>Membership, functions, rows</b>: {@link MemberEvaluator#evaluate} decides which items count,
 *       calls the functions for those, and makes a {@link MeasureResult}. That ends the turn, and no CQL
 *       value gets further.
 *   <li><b>Aggregate</b>: {@link MeasureAccumulator} has the totals of rows, or of other totals.
 *   <li><b>Score</b>: {@link MeasureScorer} makes a {@link ScoredMeasure} of totals.
 *   <li><b>Report</b>: {@link MeasureReports} has it written in a FHIR version.
 * </ol>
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

    /** Evaluates every measure for each member in turn. */
    public void evaluate(MemberResults members, Consumer<SubjectResult> rows) {
        members.forEach(this::toRows, rows);
    }

    /** One member's turn: its CQL results become rows, and nothing else is kept of them. */
    private SubjectResult toRows(SubjectCql cql) {
        var rows = new ArrayList<MeasureResult>();
        for (int i = 0; i < plan.measures().size(); i++) {
            var measure = cql.measures().get(i);
            rows.add(
                    cql.subjectId() == null
                            ? MeasureResult.ofErrors(measure.errors())
                            : evaluator.evaluate(plan.measures().get(i), cql.subjectId(), measure));
        }
        return new SubjectResult(cql.subjectId(), rows);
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
}
