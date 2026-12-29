package org.opencds.cqf.fhir.cr.measure;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureRequests;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.cr.measure.pipeline.SubjectResult;

/**
 * Measures that are ready to be evaluated on an engine, for any subjects. It takes these through the
 * {@link MeasurePipeline} and has the scores written as reports of a FHIR version. From {@link
 * MeasureService#open}.
 *
 * @param <M> the {@code Measure} of the FHIR version
 * @param <R> the {@code MeasureReport} of the FHIR version
 */
public final class MeasureRun<M extends IBaseResource, R extends IBaseResource> {

    private final List<M> measures;
    private final EvaluationPlan plan;
    private final MeasureVersion<M, R> version;
    private final MeasureSession session;
    private final Consumer<SubjectCql> observer;
    private final MeasurePipeline pipeline;

    MeasureRun(
            List<M> measures,
            EvaluationPlan plan,
            MeasureVersion<M, R> version,
            MeasureSession session,
            Consumer<SubjectCql> observer) {
        this.measures = measures;
        this.plan = plan;
        this.version = version;
        this.session = session;
        this.observer = observer;
        this.pipeline =
                new MeasurePipeline(session, plan.evalType(), plan.evidenceMode(), version.model(), observer::accept);
    }

    /**
     * Also shows the observer what CQL returned for each subject, before it is decided which of it counts
     * in which population. Use this to write raw results elsewhere, such as for comparing them with those
     * of another system. It gets a subject again if that is evaluated again, such as by a repeated task.
     */
    public MeasureRun<M, R> observedBy(Consumer<SubjectCql> observer) {
        return new MeasureRun<>(measures, plan, version, session, observer);
    }

    /**
     * The same measures on another engine, without preparing and checking them again. For when each
     * subject comes with data of its own.
     *
     * @param engine with the same libraries and terminology, but other data
     */
    public MeasureRun<M, R> on(CqlEngine engine) {
        return new MeasureRun<>(measures, plan, version, session.on(engine), observer);
    }

    /**
     * @param subjects references to resources of any type, such as {@code Patient/123}
     * @return for individual reports, one for each subject and measure, in that order, and otherwise one
     *     for each measure
     */
    public List<ScoredReport<R>> reports(Iterable<String> subjects) {
        var reports = new ArrayList<ScoredReport<R>>();
        return MeasureRequests.checked(() -> {
            pipeline.evaluate(subjects, (subject, scored) -> reports.addAll(write(subject, scored)));
            return reports;
        });
    }

    /** The first report, or one that is about nobody if there are no subjects. */
    public ScoredReport<R> first(Iterable<String> subjects) {
        var reports = reports(subjects);
        return reports.isEmpty() ? reportsOf(totals(List.of())).get(0) : reports.get(0);
    }

    /**
     * The period that each measure is evaluated for, in their order. It is what was asked for, unless
     * the measure's CQL decides it. Null if there is none.
     */
    public List<Interval> periods() {
        return session.getReportPeriods();
    }

    /**
     * What some of the subjects add up to, for each measure. Use this with {@link #reportsOf} to divide a
     * cohort between processes: each sends back its totals, which are {@link MeasureAccumulator#merge
     * merged}, and the reports are written once.
     */
    public List<MeasureAccumulator> totals(Iterable<String> subjects) {
        return MeasureRequests.checked(() -> pipeline.totals(subjects));
    }

    /**
     * One subject's rows after another: what counts in which population, the observations and strata.
     * Use this to store them, or to aggregate them elsewhere. Adding the rows of a measure to a {@link
     * MeasureAccumulator} of its definition gives the same as {@link #totals}.
     *
     * @return for each subject, in their order
     */
    public List<SubjectResult> rows(Iterable<String> subjects) {
        return MeasureRequests.checked(() -> pipeline.rows(subjects));
    }

    /** One report for each measure, about all the subjects that are in the totals. */
    public List<ScoredReport<R>> reportsOf(List<MeasureAccumulator> totals) {
        return MeasureRequests.checked(() -> write(null, MeasurePipeline.score(totals)));
    }

    private List<ScoredReport<R>> write(@Nullable String subject, List<ScoredMeasure> scored) {
        var reports = new ArrayList<ScoredReport<R>>();
        for (int i = 0; i < measures.size(); i++) {
            reports.add(new ScoredReport<>(
                    scored.get(i),
                    version.reportBuilder()
                            .build(
                                    measures.get(i),
                                    scored.get(i),
                                    reportTypeOf(plan.evalType()),
                                    session.getReportPeriods().get(i),
                                    subject)));
        }
        return reports;
    }

    private static MeasureReportType reportTypeOf(MeasureEvalType evalType) {
        return switch (evalType) {
            case PATIENT, SUBJECT -> MeasureReportType.INDIVIDUAL;
            case PATIENTLIST -> MeasureReportType.PATIENTLIST;
            case SUBJECTLIST -> MeasureReportType.SUBJECTLIST;
            case POPULATION -> MeasureReportType.SUMMARY;
        };
    }
}
