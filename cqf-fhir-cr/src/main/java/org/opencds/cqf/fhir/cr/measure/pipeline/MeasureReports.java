package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportBuilder;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureRequests;

/**
 * Takes members through a {@link MeasurePipeline} and has the results written as reports of a FHIR
 * version. Reports are always made for a batch, and a single report is the first of one.
 *
 * @param <M> the {@code Measure} of the FHIR version
 * @param <R> the {@code MeasureReport} of the FHIR version
 */
public final class MeasureReports<M, R> {

    private final List<M> measures;
    private final MeasurePipeline pipeline;
    private final MeasureReportBuilder<M, R> builder;
    private final MeasureReportType reportType;
    private final List<Interval> periods;

    /**
     * @param measures in the order of the pipeline's plan
     * @param periods for each measure, null where it has none
     */
    public MeasureReports(
            List<M> measures,
            MeasurePipeline pipeline,
            MeasureReportBuilder<M, R> builder,
            MeasureReportType reportType,
            List<Interval> periods) {
        this.measures = measures;
        this.pipeline = pipeline;
        this.builder = builder;
        this.reportType = reportType;
        this.periods = periods;
    }

    /**
     * @return for individual reports, one for each member and measure, in that order, and otherwise
     *     one for each measure
     */
    public List<ScoredReport<R>> all(MemberResults members) {
        var reports = new ArrayList<ScoredReport<R>>();
        return MeasureRequests.checked(() -> {
            pipeline.run(members, (subjectId, scored) -> reports.addAll(write(subjectId, scored)));
            return reports;
        });
    }

    /** The first report, or one that is about nobody if there are no members. */
    public ScoredReport<R> first(MemberResults members) {
        var reports = all(members);
        return reports.isEmpty()
                ? MeasureRequests.checked(() -> write(null, pipeline.total(members)))
                        .get(0)
                : reports.get(0);
    }

    /**
     * What some of the members add up to, for each measure. Use this with {@link #ofTotals} to divide a
     * cohort between processes: each sends back its totals, which are {@link MeasureAccumulator#merge
     * merged}, and the reports are written once.
     */
    public List<MeasureAccumulator> totals(MemberResults members) {
        return pipeline.aggregate(members);
    }

    /** One report for each measure, about all the members that are in the totals. */
    public List<ScoredReport<R>> ofTotals(List<MeasureAccumulator> totals) {
        return write(null, totals.stream().map(MeasureScorer::score).toList());
    }

    private List<ScoredReport<R>> write(@Nullable String subjectId, List<ScoredMeasure> scored) {
        var reports = new ArrayList<ScoredReport<R>>();
        for (int i = 0; i < measures.size(); i++) {
            reports.add(new ScoredReport<>(
                    scored.get(i),
                    builder.build(measures.get(i), scored.get(i), reportType, periods.get(i), subjectId)));
        }
        return reports;
    }
}
