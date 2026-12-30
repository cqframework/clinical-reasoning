package org.opencds.cqf.fhir.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticCohort;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticMeasures;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticOptions;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticRepository;
import org.opencds.cqf.fhir.cr.measure.MeasureRequest;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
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
 * Several measures over one cohort in a single request. The measures' libraries repeat each other's
 * retrieves, so the gap between chart searches and measures shows how much retrieved data is reused.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
public class MeasureMultiple {

    private static final int MEMBERS = 50;
    private static final int ENCOUNTERS_PER_MEMBER = 10;

    @Param({"1", "10"})
    public int measures;

    private SyntheticRepository repository;
    private MeasureService<Measure, MeasureReport> service;
    private MeasureRequest request;

    @Setup(Level.Trial)
    public void setup() {
        repository = new SyntheticRepository(
                SyntheticMeasures.knowledge(measures), SyntheticCohort.generate(MEMBERS, ENCOUNTERS_PER_MEMBER));
        service = new MeasureService<>(new R4MeasureVersion(), repository, SyntheticOptions.create());
        var references = IntStream.range(0, measures)
                .<MeasureReference>mapToObj(
                        i -> new MeasureReference.ById(new IdType("Measure", SyntheticMeasures.proportionId(i))))
                .toList();

        request = MeasureRequest.forMeasures(references)
                .period(SyntheticOptions.PERIOD_START, SyntheticOptions.PERIOD_END)
                .reportType("population")
                .build();

        var reports = service.evaluate(request);
        if (reports.size() != measures) {
            throw new IllegalStateException("Expected %d reports but got %d".formatted(measures, reports.size()));
        }
        reports.forEach(report -> MeasurePopulation.requireResults(report.report()));
    }

    @Benchmark
    public List<ScoredReport<MeasureReport>> evaluate(MeasurePopulation.Counters counters) {
        var before = repository.chartSearches();
        var result = service.evaluate(request);
        counters.record(repository.chartSearches() - before);
        return result;
    }
}
