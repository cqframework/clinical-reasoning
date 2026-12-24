package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.apache.commons.lang3.SerializationUtils;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.HapiFhirModel;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvidenceEncoder;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureAccumulator;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureCollectors;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureScorer;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.pipeline.SubjectResult;

/**
 * However a cohort is split between processes, merging the parts gives the same report as the whole.
 * Results and totals are serialized on the way, as they are when the processes are on different
 * machines.
 */
class SplitInvarianceTest {

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();

    @ParameterizedTest
    @ValueSource(
            strings = {
                "MeasureStratifierTest/RatioStringCriteriaStratLowercase",
                "CohortBooleanSDEList",
                "CohortBooleanStratComponent",
                "CohortResourceAllPopulationsValueStrat",
                "CohortResourceValueStratListScalar",
                "ContinuousVariableResourceAllPopulations",
                "ProportionBooleanAllPopulations",
                "ProportionDatePopulationBasis",
                "ProportionResourceAllPopulations",
                "RatioContVarResourceAvg",
                "RatioContVarResourceCount",
                "RatioContVarResourceMax",
                "RatioContVarResourceMedian",
                "RatioContVarResourceMin",
                "RatioContVarResourceSumValueStrat"
            })
    void mergedPartsEqualTheWhole(String path) {
        var measureId = path.substring(path.indexOf('/') + 1);
        var repository = org.opencds.cqf.fhir.cr.measure.r4.Measure.given()
                .repositoryFor(path.contains("/") ? path.substring(0, path.indexOf('/')) : "MeasureTest")
                .getRepository();
        var options = MeasureEvaluationOptions.defaultOptions();
        var measure = repository.read(Measure.class, new IdType("Measure", measureId));
        var engine = Engines.forRepository(repository, options.getEvaluationSettings());
        var service = new MeasureService<>(new R4MeasureVersion(), repository, options);
        // All that a process needs is in the plan, so nothing else is taken from where it was made
        var plan = SerializationUtils.roundtrip(new EvaluationPlan(
                service.plan(List.of(measure), null, new Parameters()),
                MeasureEvalType.SUBJECTLIST,
                SupportingEvidenceMode.OFF));
        var session = new MeasureService<>(new R4MeasureVersion(), repository, options).open(plan.cql(), engine);

        var subjects = new R4RepositorySubjectProvider(options.getSubjectProviderOptions())
                .getSubjects(repository, (String) null)
                .toList();
        assertTrue(subjects.size() >= 5, "needs a cohort worth splitting");
        var results = new ArrayList<SubjectResult>();
        pipeline(plan)
                .evaluate(
                        MemberResults.evaluatedBy(session, subjects),
                        result -> results.add(SerializationUtils.roundtrip(result)));
        assertEquals(subjects.size(), results.size());

        var whole = report(plan, measure, total(plan, results));
        assertTrue(whole.getGroupFirstRep().getPopulationFirstRep().getCount() > 0, "nothing was counted");

        var random = new Random(42);
        for (int parts = 2; parts <= subjects.size(); parts++) {
            Collections.shuffle(results, random);
            var merged = new MeasureAccumulator(plan.measures().get(0));
            for (int part = 0; part < parts; part++) {
                var from = part * results.size() / parts;
                var to = (part + 1) * results.size() / parts;
                merged.merge(SerializationUtils.roundtrip(total(plan, results.subList(from, to))));
            }
            assertEquals(
                    CanonicalReports.canonical(List.of(whole)),
                    CanonicalReports.canonical(List.of(report(plan, measure, merged))),
                    parts + " parts");
        }
    }

    private static MeasureAccumulator total(EvaluationPlan plan, List<SubjectResult> results) {
        return results.stream().collect(MeasureCollectors.toAccumulators(plan)).get(0);
    }

    private static MeasurePipeline pipeline(EvaluationPlan plan) {
        return new MeasurePipeline(
                new HapiFhirModel(FHIR_CONTEXT), plan, new R4PopulationBasisValidator(), EvidenceEncoder.NONE);
    }

    private static MeasureReport report(EvaluationPlan plan, Measure measure, MeasureAccumulator totals) {
        return new R4MeasureReportBuilder()
                .build(measure, MeasureScorer.score(totals), MeasureReportType.SUBJECTLIST, null, null);
    }
}
