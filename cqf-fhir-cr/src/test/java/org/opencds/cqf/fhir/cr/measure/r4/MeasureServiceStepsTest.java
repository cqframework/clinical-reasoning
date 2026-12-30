package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.SubjectCql;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;

/** How a caller with an engine of its own takes subjects through the pipeline. */
class MeasureServiceStepsTest {

    private static final String SUBJECT_ID = "Patient/female-1914";

    @ParameterizedTest
    @CsvSource({"SUBJECT, INDIVIDUAL", "SUBJECTLIST, SUBJECTLIST", "POPULATION, SUMMARY"})
    void aRunEvaluatesWhatWasPlanned(MeasureEvalType evalType, MeasureReportType reportType) {
        var repository =
                MultiMeasure.given().repositoryFor("MinimalMeasureEvaluation").getRepository();
        var service =
                new MeasureService<>(new R4MeasureVersion(), repository, MeasureEvaluationOptions.defaultOptions());
        var engine = Engines.forRepository(repository);
        var measures =
                List.of(repository.read(Measure.class, new IdType("Measure", "MinimalCohortBooleanBasisSingleGroup")));

        var plan = service.plan(measures, null, null, evalType);
        var reports = service.open(measures, plan, engine).reports(List.of(SUBJECT_ID));

        assertEquals(1, reports.size());
        var report = reports.get(0).report();
        assertEquals(measures.get(0).getUrl(), report.getMeasure());
        assertEquals(reportType, report.getType());
        assertEquals(1, report.getGroupFirstRep().getPopulationFirstRep().getCount());
    }

    /** For comparing what CQL returned with another system, or writing it down. */
    @Test
    void anObserverSeesWhatCqlReturned() {
        var repository =
                MultiMeasure.given().repositoryFor("MinimalMeasureEvaluation").getRepository();
        var service =
                new MeasureService<>(new R4MeasureVersion(), repository, MeasureEvaluationOptions.defaultOptions());
        var engine = Engines.forRepository(repository);
        var measures =
                List.of(repository.read(Measure.class, new IdType("Measure", "MinimalCohortBooleanBasisSingleGroup")));

        var plan = service.plan(measures, null, null, MeasureEvalType.POPULATION);
        var seen = new ArrayList<SubjectCql>();
        service.open(measures, plan, engine).observedBy(seen::add).reports(List.of(SUBJECT_ID));

        assertEquals(1, seen.size());
        assertEquals(SUBJECT_ID, seen.get(0).subjectId());
        var cql = seen.get(0).measures().get(0);
        assertEquals(List.of(), cql.errors());
        var initialPopulation = cql.results().get("Initial Population");
        assertEquals(1, initialPopulation.evaluatedResources().size());
    }
}
