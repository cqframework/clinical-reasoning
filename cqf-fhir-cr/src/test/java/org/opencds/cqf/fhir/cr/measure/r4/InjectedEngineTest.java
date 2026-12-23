package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.cql.engine.data.DataProvider;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePeriodValidator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;

/** The measure services use the engines they are given. */
class InjectedEngineTest {

    private static final Measure.Given GIVEN = Measure.given().repositoryFor("MinimalMeasureEvaluation");

    private final List<DataProvider> decorated = new ArrayList<>();
    private final RepositoryEngineFactoryProvider engines = new RepositoryEngineFactoryProvider(List.of(inner -> {
        decorated.add(inner);
        return inner;
    }));

    @Test
    void evaluateMeasure() {
        var service = new R4MultiMeasureService(
                GIVEN.getRepository(),
                MeasureEvaluationOptions.defaultOptions(),
                "http://localhost",
                new MeasurePeriodValidator(),
                engines);

        var report = service.evaluate(
                new MeasureReference.ById(new IdType("Measure", "MinimalCohortBooleanBasisSingleGroup")),
                null,
                null,
                "population",
                null,
                null,
                new Parameters(),
                null,
                null);

        assertFalse(report.getGroup().isEmpty());
        assertEquals(1, decorated.size(), "one engine for the request");
    }

    @Test
    void collectData() {
        new R4CollectDataService(GIVEN.getRepository(), MeasureEvaluationOptions.defaultOptions(), engines)
                .collectData(
                        new IdType("Measure", "MinimalCohortBooleanBasisSingleGroup"),
                        null,
                        null,
                        "Patient/female-1988",
                        null);

        assertEquals(1, decorated.size(), "one engine for the request");
    }
}
