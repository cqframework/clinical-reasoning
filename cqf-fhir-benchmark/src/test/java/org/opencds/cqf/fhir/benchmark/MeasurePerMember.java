package org.opencds.cqf.fhir.benchmark;

import ca.uhn.fhir.repository.IRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticCohort;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticMeasures;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticOptions;
import org.opencds.cqf.fhir.benchmark.measure.synthetic.SyntheticRepository;
import org.opencds.cqf.fhir.cql.CqlEngineFactory;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.EvaluationSettings;
import org.opencds.cqf.fhir.cql.KnowledgeEnvironment;
import org.opencds.cqf.fhir.cql.SubjectDataSource;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveCachingDataProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.cr.measure.r4.R4MeasureProcessor;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Individual reports for members whose charts arrive one Bundle at a time, as in a batch or Spark
 * job. Both benchmarks produce the same reports and share the settings' library, model and value set
 * caches; they differ in what is rebuilt for each member.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
public class MeasurePerMember {

    private static final int MEMBERS = 20;
    private static final int MEASURES = 5;

    private List<SyntheticRepository> charts;
    private SyntheticRepository knowledgeRepository;
    private List<Measure> measures;
    private MeasureEvaluationOptions options;

    @Setup(Level.Trial)
    public void setup() {
        var knowledge = SyntheticMeasures.knowledge(MEASURES);
        options = SyntheticOptions.create();
        knowledgeRepository = new SyntheticRepository(knowledge, List.of());
        charts = SyntheticCohort.generate(MEMBERS, 10).stream()
                .map((Bundle chart) -> new SyntheticRepository(knowledge, List.of(chart)))
                .toList();
        measures = IntStream.range(0, MEASURES)
                .mapToObj(i -> knowledgeRepository.read(
                        Measure.class, new IdType("Measure", SyntheticMeasures.proportionId(i))))
                .toList();
        if (!counts(rebuiltPerMeasure()).equals(counts(sharedKnowledge()))) {
            throw new IllegalStateException("The two approaches produced different reports");
        }
    }

    /** A new engine and a new plan for each member and measure. */
    @Benchmark
    public List<MeasureReport> rebuiltPerMeasure() {
        var reports = new ArrayList<MeasureReport>();
        for (int i = 0; i < MEMBERS; i++) {
            var subjects = List.of("Patient/" + SyntheticCohort.memberId(i));
            for (Measure measure : measures) {
                var processor = new R4MeasureProcessor(charts.get(i), options);
                var engine = Engines.forRepository(charts.get(i), options.getEvaluationSettings());
                reports.addAll(
                        reports(processor, List.of(measure), plan(processor, List.of(measure)), subjects, engine));
            }
        }
        return reports;
    }

    /** One plan and one knowledge environment for the run, and one engine for each member. */
    @Benchmark
    public List<MeasureReport> sharedKnowledge() {
        var processor = new R4MeasureProcessor(knowledgeRepository, options);
        var settings = options.getEvaluationSettings();
        var knowledge = KnowledgeEnvironment.forRepository(knowledgeRepository, settings);
        var plan = plan(processor, measures);

        var reports = new ArrayList<MeasureReport>();
        for (int i = 0; i < MEMBERS; i++) {
            var subjects = List.of("Patient/" + SyntheticCohort.memberId(i));
            reports.addAll(
                    reports(processor, measures, plan, subjects, engineOver(charts.get(i), knowledge, settings)));
        }
        return reports;
    }

    private static CqlPlan plan(R4MeasureProcessor processor, List<Measure> measures) {
        return processor.plan(measures, SyntheticOptions.PERIOD_START, SyntheticOptions.PERIOD_END, new Parameters());
    }

    private static CqlEngine engineOver(IRepository data, KnowledgeEnvironment knowledge, EvaluationSettings settings) {
        var source = SubjectDataSource.forRepository(
                data, knowledge.getTerminologyProvider(), settings.getRetrieveSettings());
        return new CqlEngineFactory(knowledge, source, List.of(RetrieveCachingDataProvider::new)).engineFor(null);
    }

    private static List<MeasureReport> reports(
            R4MeasureProcessor processor,
            List<Measure> measures,
            CqlPlan plan,
            List<String> subjects,
            CqlEngine engine) {
        return processor
                .reports(
                        measures,
                        plan,
                        SyntheticOptions.PERIOD_START,
                        SyntheticOptions.PERIOD_END,
                        MeasureEvalType.SUBJECT,
                        engine)
                .all(MemberResults.evaluatedBy(processor.open(plan, engine), subjects))
                .stream()
                .map(ScoredReport::report)
                .toList();
    }

    private static List<String> counts(List<MeasureReport> reports) {
        return reports.stream()
                .map(r -> r.getStatus() + " "
                        + r.getGroupFirstRep().getPopulation().stream()
                                .map(p -> p.getId() + "=" + p.getCount())
                                .toList())
                .toList();
    }
}
