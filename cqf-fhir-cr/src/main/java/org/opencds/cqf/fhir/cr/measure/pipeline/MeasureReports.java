package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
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
    private final Supplier<Interval> measurementPeriod;

    /**
     * @param measures in the order of the pipeline's plan
     * @param measurementPeriod only asked for after evaluation, because a default period comes from CQL
     */
    public MeasureReports(
            List<M> measures,
            MeasurePipeline pipeline,
            MeasureReportBuilder<M, R> builder,
            MeasureReportType reportType,
            Supplier<Interval> measurementPeriod) {
        this.measures = measures;
        this.pipeline = pipeline;
        this.builder = builder;
        this.reportType = reportType;
        this.measurementPeriod = measurementPeriod;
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

    private List<ScoredReport<R>> write(@Nullable String subjectId, List<ScoredMeasure> scored) {
        var period = measurementPeriod.get();
        var reports = new ArrayList<ScoredReport<R>>();
        for (int i = 0; i < measures.size(); i++) {
            reports.add(new ScoredReport<>(
                    scored.get(i), builder.build(measures.get(i), scored.get(i), reportType, period, subjectId)));
        }
        return reports;
    }
}
