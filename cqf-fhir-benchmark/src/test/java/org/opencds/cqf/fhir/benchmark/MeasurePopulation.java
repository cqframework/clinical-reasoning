package org.opencds.cqf.fhir.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticCohort;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticMeasures;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticOptions;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticRepository;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePeriodValidator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.r4.R4MultiMeasureService;
import org.openjdk.jmh.annotations.AuxCounters;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Population {@code $evaluate-measure} over a synthetic cohort, end to end. The continuous-variable
 * measure excludes half of its encounters, so it also shows the cost of observing items that do not
 * count.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
public class MeasurePopulation {

    private static final int ENCOUNTERS_PER_MEMBER = 10;

    @Param({"SyntheticProportion0", SyntheticMeasures.CONTINUOUS_VARIABLE_ID})
    public String measure;

    @Param({"200"})
    public int members;

    private SyntheticRepository repository;
    private R4MultiMeasureService service;

    /** Chart searches per evaluation: exact, so unlike the timings it has no noise. */
    @State(Scope.Thread)
    @AuxCounters(AuxCounters.Type.EVENTS)
    public static class Counters {
        private long searches;
        private long evaluations;

        @Setup(Level.Iteration)
        public void reset() {
            searches = 0;
            evaluations = 0;
        }

        void record(long chartSearches) {
            searches += chartSearches;
            evaluations++;
        }

        public double searchesPerEvaluation() {
            return evaluations == 0 ? 0 : (double) searches / evaluations;
        }
    }

    @Setup(Level.Trial)
    public void setup() {
        repository = new SyntheticRepository(
                SyntheticMeasures.knowledge(1), SyntheticCohort.generate(members, ENCOUNTERS_PER_MEMBER));
        service = new R4MultiMeasureService(
                repository, SyntheticOptions.create(), "http://localhost", new MeasurePeriodValidator());
        // Fail here rather than benchmark an evaluation that only collects errors
        requireResults(evaluateOnce());
    }

    @Benchmark
    public MeasureReport evaluate(Counters counters) {
        var before = repository.chartSearches();
        var report = evaluateOnce();
        counters.record(repository.chartSearches() - before);
        return report;
    }

    private MeasureReport evaluateOnce() {
        return service.evaluate(
                new MeasureReference.ById(new IdType("Measure", measure)),
                SyntheticOptions.PERIOD_START,
                SyntheticOptions.PERIOD_END,
                "population",
                null,
                null,
                new Parameters(),
                null,
                null);
    }

    static void requireResults(MeasureReport report) {
        var populated = report.getGroup().stream()
                .flatMap(g -> g.getPopulation().stream())
                .filter(p -> p.getCount() > 0)
                .count();
        if (report.getStatus() != MeasureReport.MeasureReportStatus.COMPLETE || populated < 3) {
            throw new IllegalStateException("Unexpected report: status=%s, populations=%s, contained=%s"
                    .formatted(
                            report.getStatus(),
                            report.getGroup().stream()
                                    .flatMap(g -> g.getPopulation().stream())
                                    .map(p -> p.getId() + "=" + p.getCount())
                                    .toList(),
                            List.copyOf(report.getContained())));
        }
    }
}
