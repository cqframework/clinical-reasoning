package org.opencds.cqf.fhir.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.hl7.fhir.r4.model.Bundle;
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
    private R4MultiMeasureService service;
    private List<MeasureReference> references;

    @Setup(Level.Trial)
    public void setup() {
        repository = new SyntheticRepository(
                SyntheticMeasures.knowledge(measures), SyntheticCohort.generate(MEMBERS, ENCOUNTERS_PER_MEMBER));
        service = new R4MultiMeasureService(
                repository, SyntheticOptions.create(), "http://localhost", new MeasurePeriodValidator());
        references = IntStream.range(0, measures)
                .<MeasureReference>mapToObj(
                        i -> new MeasureReference.ById(new IdType("Measure", SyntheticMeasures.proportionId(i))))
                .toList();

        var bundle = (Bundle) evaluateOnce().getParameterFirstRep().getResource();
        if (bundle.getEntry().size() != measures) {
            throw new IllegalStateException("Expected %d reports but got %d"
                    .formatted(measures, bundle.getEntry().size()));
        }
        bundle.getEntry().forEach(e -> MeasurePopulation.requireResults((MeasureReport) e.getResource()));
    }

    @Benchmark
    public Parameters evaluate(MeasurePopulation.Counters counters) {
        var before = repository.chartSearches();
        var result = evaluateOnce();
        counters.record(repository.chartSearches() - before);
        return result;
    }

    private Parameters evaluateOnce() {
        return service.evaluate(
                references,
                SyntheticOptions.PERIOD_START,
                SyntheticOptions.PERIOD_END,
                "population",
                null,
                new Parameters(),
                null,
                null);
    }
}
