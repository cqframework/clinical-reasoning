package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.apache.commons.lang3.SerializationUtils;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Parameters;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureTotals;

/**
 * However a cohort is split between processes, merging the parts gives the same report as the whole.
 * Totals are serialized on the way, as they are when the processes are on different
 * machines.
 */
class SplitInvarianceTest {

    /** Its stratifier returns resources. */
    private static final String INVALID = "MeasureStratifierTest/CohortBooleanStratValueNonBoolean";

    @ParameterizedTest
    @ValueSource(
            strings = {
                "MeasureStratifierTest/RatioStringCriteriaStratLowercase",
                INVALID,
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
        var plan = SerializationUtils.roundtrip(
                service.plan(List.of(measure), null, new Parameters(), MeasureEvalType.SUBJECTLIST));
        var run =
                new MeasureService<>(new R4MeasureVersion(), repository, options).open(List.of(measure), plan, engine);

        var subjects = new ArrayList<>(new R4RepositorySubjectProvider(options.getSubjectProviderOptions())
                .getSubjects(repository, (String) null)
                .toList());
        assertTrue(subjects.size() >= 5, "needs a cohort worth splitting");
        var whole = run.first(subjects).report();
        if (path.equals(INVALID)) {
            assertEquals(1, whole.getContained().size(), "each part finds the same error");
        } else {
            assertTrue(whole.getGroupFirstRep().getPopulationFirstRep().getCount() > 0, "nothing was counted");
        }

        // Rows can be stored, and added up without what made them
        var fromRows = new MeasureTotals(plan.measures().get(0).definition());
        SerializationUtils.roundtrip(new ArrayList<>(run.rows(subjects)))
                .forEach(subject -> fromRows.add(subject.measures().get(0)));
        assertEquals(
                CanonicalReports.canonical(List.of(whole)),
                CanonicalReports.canonical(
                        List.of(run.reportsOf(List.of(fromRows)).get(0).report())),
                "from rows");

        var random = new Random(42);
        for (int parts = 2; parts <= subjects.size(); parts++) {
            Collections.shuffle(subjects, random);
            var totals = new ArrayList<MeasureTotals>();
            for (int part = 0; part < parts; part++) {
                var from = part * subjects.size() / parts;
                var to = (part + 1) * subjects.size() / parts;
                totals.add(SerializationUtils.roundtrip(
                        run.totals(subjects.subList(from, to)).get(0)));
            }
            var merged = totals.stream().reduce(MeasureTotals::merge).orElseThrow();
            assertEquals(
                    CanonicalReports.canonical(List.of(whole)),
                    CanonicalReports.canonical(
                            List.of(run.reportsOf(List.of(merged)).get(0).report())),
                    parts + " parts");
        }
    }
}
