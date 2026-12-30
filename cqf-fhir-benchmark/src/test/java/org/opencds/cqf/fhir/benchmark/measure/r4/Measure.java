package org.opencds.cqf.fhir.benchmark.measure.r4;

import static org.opencds.cqf.fhir.test.Resources.getResourcePath;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.repository.IRepository;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.function.Supplier;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.MeasureReport;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.SEARCH_FILTER_MODE;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.TERMINOLOGY_FILTER_MODE;
import org.opencds.cqf.fhir.cql.engine.terminology.TerminologySettings.VALUESET_EXPANSION_MODE;
import org.opencds.cqf.fhir.cr.measure.MeasureRequest;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEnvironment;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;

public class Measure {
    public static final String CLASS_PATH = "org/opencds/cqf/fhir/cr/measure/r4";

    interface SelectedOf<T> {
        T value();
    }

    protected static class Selected<T> implements SelectedOf<T> {
        private final T value;

        public Selected(T value) {
            this.value = value;
        }

        @Override
        public T value() {
            return value;
        }
    }

    public static Given given() {
        return new Given();
    }

    public static class Given {
        private IRepository repository;
        private MeasureEvaluationOptions evaluationOptions;

        public Given() {
            this.evaluationOptions = MeasureEvaluationOptions.defaultOptions();
            this.evaluationOptions
                    .getEvaluationSettings()
                    .getRetrieveSettings()
                    .setSearchParameterMode(SEARCH_FILTER_MODE.FILTER_IN_MEMORY)
                    .setTerminologyParameterMode(TERMINOLOGY_FILTER_MODE.FILTER_IN_MEMORY);

            this.evaluationOptions
                    .getEvaluationSettings()
                    .getTerminologySettings()
                    .setValuesetExpansionMode(VALUESET_EXPANSION_MODE.PERFORM_NAIVE_EXPANSION);
        }

        public Given repositoryFor(String repositoryPath) {
            this.repository = new IgRepository(
                    FhirContext.forR4Cached(),
                    Path.of(getResourcePath(this.getClass()) + "/" + CLASS_PATH + "/" + repositoryPath));

            return this;
        }

        public Given evaluationOptions(MeasureEvaluationOptions evaluationOptions) {
            this.evaluationOptions = evaluationOptions;
            return this;
        }

        public When when() {
            return new When(repository, evaluationOptions);
        }
    }

    public static class When {
        private final IRepository repository;
        private final MeasureEvaluationOptions evaluationOptions;

        When(IRepository repository, MeasureEvaluationOptions evaluationOptions) {
            this.repository = repository;
            this.evaluationOptions = evaluationOptions;
        }

        private String measureId;
        private ZonedDateTime periodStart;
        private ZonedDateTime periodEnd;
        private String subject;
        private String reportType;
        private Bundle additionalData;

        private Supplier<MeasureReport> operation;

        public When measureId(String measureId) {
            this.measureId = measureId;
            return this;
        }

        public When periodEnd(ZonedDateTime periodEnd) {
            this.periodEnd = periodEnd;
            return this;
        }

        public When periodStart(ZonedDateTime periodStart) {
            this.periodStart = periodStart;
            return this;
        }

        public When subject(String subjectId) {
            this.subject = subjectId;
            return this;
        }

        public When reportType(String reportType) {
            this.reportType = reportType;
            return this;
        }

        public When additionalData(Bundle additionalData) {
            this.additionalData = additionalData;
            return this;
        }

        public When evaluate() {
            // Federate any additional data with the base repository, as $evaluate-measure does
            var environment = new MeasureEnvironment(null, null, null, additionalData);
            var service =
                    new MeasureService<>(new R4MeasureVersion(), environment.resolve(repository), evaluationOptions);
            var request = MeasureRequest.forMeasure(new MeasureReference.ById(new IdType("Measure", measureId)))
                    .period(periodStart, periodEnd)
                    .reportType(reportType)
                    .subject(subject)
                    .build();
            this.operation = () -> service.evaluateFirst(request).report();
            return this;
        }

        public SelectedReport then() {
            if (this.operation == null) {
                throw new IllegalStateException(
                        "No operation was selected as part of 'when'. Choose an operation to invoke by adding one, such as 'evaluate' to the method chain.");
            }

            return new SelectedReport(this.operation.get());
        }
    }

    public static class SelectedReport extends Selected<MeasureReport> {
        public SelectedReport(MeasureReport report) {
            super(report);
        }

        public MeasureReport report() {
            return this.value();
        }
    }
}
