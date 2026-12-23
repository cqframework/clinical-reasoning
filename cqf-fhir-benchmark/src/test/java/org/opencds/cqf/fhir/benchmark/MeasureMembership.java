package org.opencds.cqf.fhir.benchmark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.opencds.cqf.cql.engine.execution.EvaluationExpressionRef;
import org.opencds.cqf.cql.engine.execution.EvaluationResult;
import org.opencds.cqf.cql.engine.execution.ExpressionResult;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticCohort;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticMeasures;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticOptions;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticRepository;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.r4.R4MeasureProcessor;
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
 * Turns already-computed CQL results into a scored population report, with no CQL evaluation. Compare
 * the scores across cohort sizes: the time should grow in line with the number of members.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
public class MeasureMembership {

    @Param({"1000", "4000", "16000"})
    public int members;

    private R4MeasureProcessor processor;
    private Measure measure;
    private List<String> subjects;
    private Map<String, CqlEvaluationResult> results;

    @Setup(Level.Trial)
    public void setup() {
        var repository = new SyntheticRepository(SyntheticMeasures.knowledge(1), List.of());
        processor = new R4MeasureProcessor(repository, SyntheticOptions.create());
        measure = repository.read(Measure.class, new IdType("Measure", SyntheticMeasures.proportionId(0)));

        subjects = new ArrayList<>();
        results = new LinkedHashMap<>();
        for (int i = 0; i < members; i++) {
            var subject = "Patient/" + SyntheticCohort.memberId(i);
            subjects.add(subject);
            results.put(subject, result(i));
        }
        MeasurePopulation.requireResults(evaluate());
    }

    @Benchmark
    public MeasureReport evaluate() {
        return processor.evaluateMeasureResults(
                measure, SyntheticOptions.PERIOD_START, SyntheticOptions.PERIOD_END, "population", subjects, results);
    }

    private static CqlEvaluationResult result(int index) {
        var result = new EvaluationResult();
        // Stands in for the Patient resource: membership only needs its identity
        put(result, "Patient", new org.opencds.cqf.cql.engine.runtime.String(SyntheticCohort.memberId(index)));
        put(result, "Initial Population", bool(index % 10 != 0));
        put(result, "Denominator", bool(index % 5 != 0));
        put(result, "Denominator Exclusion", bool(index % 7 == 0));
        put(result, "Numerator", bool(index % 2 == 0));
        return new CqlEvaluationResult(result);
    }

    private static org.opencds.cqf.cql.engine.runtime.Boolean bool(boolean value) {
        return new org.opencds.cqf.cql.engine.runtime.Boolean(value);
    }

    private static void put(EvaluationResult result, String name, org.opencds.cqf.cql.engine.runtime.Value value) {
        result.set(new EvaluationExpressionRef(name), new ExpressionResult(value, null));
    }
}
