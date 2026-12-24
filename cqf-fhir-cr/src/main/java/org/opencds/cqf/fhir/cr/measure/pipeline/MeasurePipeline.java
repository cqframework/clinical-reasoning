package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.opencds.cqf.fhir.cr.measure.common.FhirModel;
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions;
import org.opencds.cqf.fhir.cr.measure.common.MeasureCql;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCqlSource;
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;

/**
 * Measure evaluation from end to end:
 * <pre>
 * check measures ─> subjects × measures ─> populations ─> aggregate ─> score
 * </pre>
 * {@link #evaluate(Iterable, BiConsumer)} is that line, and everything below it is one of its steps, in
 * order. {@link org.opencds.cqf.fhir.cr.measure.MeasureRun} has the scores written as reports.
 * <p>
 * One subject, or one measure, is a list of one. Subjects are taken one at a time, and nothing but rows is
 * kept of them, which are added to the totals right away. All measures are evaluated for a subject before the
 * next one, because they share what CQL has cached for it.
 */
public final class MeasurePipeline {

    private final SubjectCqlSource cql;
    private final MeasureEvalType evalType;
    private final SupportingEvidenceMode evidenceMode;
    private final FhirValues values;
    private final Consumer<SubjectCql> observer;

    /** @param model of the CQL results, which are reduced to rows that no longer depend on it */
    public MeasurePipeline(
            SubjectCqlSource cql, MeasureEvalType evalType, SupportingEvidenceMode evidenceMode, FhirModel model) {
        this(cql, evalType, evidenceMode, model, results -> {});
    }

    /**
     * @param observer sees what CQL returned for each subject, before it is decided which of it counts in
     *     which population. Use this to write raw results elsewhere, such as for comparing them with those
     *     of another system. It gets a subject again if a caller evaluates it again.
     */
    public MeasurePipeline(
            SubjectCqlSource cql,
            MeasureEvalType evalType,
            SupportingEvidenceMode evidenceMode,
            FhirModel model,
            Consumer<SubjectCql> observer) {
        this.cql = cql;
        this.evalType = evalType;
        this.evidenceMode = evidenceMode;
        this.values = new FhirValues(model);
        this.observer = observer;
    }

    /**
     * Evaluates every measure for every subject.
     *
     * @param subjects references to resources of any type, such as {@code Patient/123}
     * @param scored takes the measures in their order: once for each subject if reports are individual, and
     *     otherwise once for all of them, with null
     */
    public void evaluate(Iterable<String> subjects, BiConsumer<String, List<ScoredMeasure>> scored) {
        var measures = cql.check();
        cohorts(subjects).forEach(cohort -> {
            var populations = cohort.subjects().map(subject -> populationsOf(subject, measures));
            var totals = aggregate(measures, populations);
            scored.accept(cohort.subjectId(), score(totals));
        });
    }

    /** Who each report is about: one subject, or all of them. */
    private Stream<Cohort> cohorts(Iterable<String> subjects) {
        return evalType.isIndividual()
                ? stream(subjects).map(subject -> new Cohort(subject, Stream.of(subject)))
                : Stream.of(new Cohort(null, stream(subjects)));
    }

    /** @param subjectId null if it is not about one subject */
    private record Cohort(@Nullable String subjectId, Stream<String> subjects) {}

    /**
     * The same up to the totals, for a part of the subjects. The totals of all the parts are {@link
     * MeasureAccumulator#merge merged}, and then {@link #score scored}.
     */
    public List<MeasureAccumulator> totals(Iterable<String> subjects) {
        var measures = cql.check();
        return aggregate(measures, stream(subjects).map(subject -> populationsOf(subject, measures)));
    }

    /** One subject × every measure. Functions can be called until this returns. */
    private SubjectResult populationsOf(String subject, List<CheckedMeasure> measures) {
        return cql.evaluate(subject, measures, results -> {
            observer.accept(results);
            var rows = new ArrayList<MeasureResult>();
            for (int i = 0; i < measures.size(); i++) {
                rows.add(populationsOf(
                        subject,
                        measures.get(i).definition(),
                        results.measures().get(i)));
            }
            return new SubjectResult(subject, rows);
        });
    }

    /** One subject, one measure: which items count, what functions return for those, and rows of both. */
    private MeasureResult populationsOf(String subject, MeasureDef measure, MeasureCql cql) {
        var errors = new SubjectErrors(subject, cql.errors());
        if (cql.results() == null) {
            return MeasureResult.ofErrors(errors.all());
        }
        var current = new SubjectMeasure(subject, measure, cql.results(), errors);
        List<SubjectMembership> membership = classify(current);
        List<GroupFunctions> functions = callFunctions(current, membership, cql.functions());
        // Without its observations or strata, the subject would be counted wrongly
        return functions == null ? MeasureResult.ofErrors(errors.all()) : toRows(current, membership, functions);
    }

    /** Which items count in which populations, for each group. Nothing does if its criteria are wrong. */
    private List<SubjectMembership> classify(SubjectMeasure current) {
        var membership = new ArrayList<SubjectMembership>();
        for (var group : current.measure().groups()) {
            membership.add(current.errors().orElse(SubjectMembership.NONE, Stage.MEMBERSHIP, () -> {
                for (var population : group.populations()) {
                    values.types()
                            .checkItems(
                                    current.measure().url(),
                                    group,
                                    population,
                                    current.results().get(population.expression()));
                }
                return SubjectMembership.classify(group, current.subjectType(), current.results());
            }));
        }
        return membership;
    }

    /** What functions return for the items that count, for each group, or null if one failed. */
    @Nullable
    private static List<GroupFunctions> callFunctions(
            SubjectMeasure current, List<SubjectMembership> membership, @Nullable ItemFunctions functions) {
        return current.errors().orElse(null, Stage.CQL, () -> {
            var returned = new ArrayList<GroupFunctions>();
            for (int i = 0; i < membership.size(); i++) {
                returned.add(
                        GroupFunctions.call(current.measure().groups().get(i), current, membership.get(i), functions));
            }
            return returned;
        });
    }

    private MeasureResult toRows(
            SubjectMeasure current, List<SubjectMembership> membership, List<GroupFunctions> functions) {
        var groups = new ArrayList<GroupRows>();
        for (int i = 0; i < membership.size(); i++) {
            groups.add(new GroupRows(
                    current,
                    current.measure().groups().get(i),
                    membership.get(i),
                    functions.get(i),
                    values,
                    evalType.listsSubjects()));
        }
        var rows = groups.stream().map(GroupRows::rows).toList();
        var supplementalData = new SupplementalData(current, values);
        var sdes = supplementalData.rows(groups);
        var details = evalType.isIndividual()
                ? new IndividualDetails(
                        groups.stream()
                                .map(group -> group.details(evidenceMode))
                                .toList(),
                        supplementalData.references(),
                        supplementalData.undeclaredEvidence(evidenceMode))
                : null;
        return new MeasureResult(rows, sdes, current.errors().all(), details);
    }

    private static List<MeasureAccumulator> aggregate(List<CheckedMeasure> measures, Stream<SubjectResult> subjects) {
        var totals = measures.stream().map(MeasureAccumulator::new).toList();
        subjects.forEachOrdered(subject -> {
            for (int i = 0; i < totals.size(); i++) {
                totals.get(i).add(subject.measures().get(i));
            }
        });
        return totals;
    }

    public static List<ScoredMeasure> score(List<MeasureAccumulator> totals) {
        return totals.stream().map(MeasureScorer::score).toList();
    }

    private static Stream<String> stream(Iterable<String> subjects) {
        return StreamSupport.stream(subjects.spliterator(), false);
    }
}
