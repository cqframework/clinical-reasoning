package org.opencds.cqf.fhir.cr.measure.r4;

import static org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureServiceUtils.getFullUrl;

import ca.uhn.fhir.repository.IRepository;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Resource;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePeriodValidator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureReports;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureServiceUtils;
import org.opencds.cqf.fhir.utility.Ids;
import org.opencds.cqf.fhir.utility.builder.BundleBuilder;

/**
 * Alternate MeasureService call to Process MeasureEvaluation for the selected population of subjects against n-number
 * of measure resources. The output of this operation would be a bundle of MeasureReports instead of MeasureReport.
 */
@SuppressWarnings({"squid:S107", "UnstableApiUsage"})
public class R4MultiMeasureService implements R4MeasureEvaluatorSingle, R4MeasureEvaluatorMultiple {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(R4MultiMeasureService.class);

    private final IRepository repository;
    private final EngineFactoryProvider engines;
    private final MeasureEvaluationOptions measureEvaluationOptions;
    private final MeasurePeriodValidator measurePeriodValidator;
    private final String serverBase;
    private final R4RepositorySubjectProvider subjectProvider;

    public R4MultiMeasureService(
            IRepository repository,
            MeasureEvaluationOptions measureEvaluationOptions,
            String serverBase,
            MeasurePeriodValidator measurePeriodValidator) {
        this(
                repository,
                measureEvaluationOptions,
                serverBase,
                measurePeriodValidator,
                new RepositoryEngineFactoryProvider());
    }

    /** @param engines creates the CQL engine for each request */
    public R4MultiMeasureService(
            IRepository repository,
            MeasureEvaluationOptions measureEvaluationOptions,
            String serverBase,
            MeasurePeriodValidator measurePeriodValidator,
            EngineFactoryProvider engines) {
        this.engines = engines;
        this.repository = repository;
        this.measureEvaluationOptions = measureEvaluationOptions;
        this.measurePeriodValidator = measurePeriodValidator;
        this.serverBase = serverBase;
        this.subjectProvider = new R4RepositorySubjectProvider(measureEvaluationOptions.getSubjectProviderOptions());
    }

    // We should eliminate this if/when we eliminate the Measure test class
    public IRepository getRepository() {
        return repository;
    }

    @Override
    public MeasureReport evaluate(
            MeasureReference measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            String subjectId,
            String lastReceivedOn,
            Parameters parameters,
            String productLine,
            String practitioner) {

        return evaluateSingleScored(
                        measure,
                        periodStart,
                        periodEnd,
                        reportType,
                        subjectId,
                        lastReceivedOn,
                        repository,
                        parameters,
                        productLine,
                        null)
                .report();
    }

    /** A batch of one measure, of which only the first report is wanted. */
    @VisibleForTesting
    ScoredReport<MeasureReport> evaluateSingleScored(
            MeasureReference measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            String subjectId,
            String lastReceivedOn,
            IRepository resolvedRepo,
            Parameters parameters,
            String productLine,
            String practitioner) {

        var members = subjectId;
        if (StringUtils.isNotBlank(practitioner)) {
            members = practitioner.contains("/") ? practitioner : "Practitioner/" + practitioner;
        }
        var batch = new Batch(List.of(measure), periodStart, periodEnd, reportType, members, resolvedRepo, parameters);
        var first = batch.reports.first(batch.members);
        complete(batch, first.report(), subjectId, productLine, null);
        return first;
    }

    @Override
    public Parameters evaluate(
            List<MeasureReference> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            String subject, // practitioner passed in here
            Parameters parameters,
            String productLine,
            String reporter) {

        return toParameters(evaluateScored(
                measures, periodStart, periodEnd, reportType, subject, repository, parameters, productLine, reporter));
    }

    /** Every report of the batch, and what each was made from. */
    @VisibleForTesting
    List<ScoredReport<MeasureReport>> evaluateScored(
            List<MeasureReference> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            String subject,
            IRepository resolvedRepo,
            Parameters parameters,
            String productLine,
            String reporter) {

        var batch = new Batch(measures, periodStart, periodEnd, reportType, subject, resolvedRepo, parameters);
        var reports = batch.reports.all(batch.members);
        reports.forEach(report -> complete(batch, report.report(), subject, productLine, reporter));
        return reports;
    }

    /** Several measures and all the members that a request is about, ready to be evaluated. */
    private final class Batch {
        private final R4MeasureServiceUtils utils;
        private final MeasureReports<Measure, MeasureReport> reports;
        private final MemberResults members;

        private Batch(
                List<MeasureReference> measureRefs,
                @Nullable ZonedDateTime periodStart,
                @Nullable ZonedDateTime periodEnd,
                String reportType,
                @Nullable String subject,
                IRepository resolvedRepo,
                Parameters parameters) {

            measurePeriodValidator.validatePeriodStartAndEnd(periodStart, periodEnd);

            utils = new R4MeasureServiceUtils(resolvedRepo);
            if (measureEvaluationOptions.isEnsureSearchParameters()) {
                utils.ensureSupplementalDataElementSearchParameter();
            }

            var measures = utils.getMeasures(measureRefs);
            log.debug("measures to evaluate: {}", measures.size());

            var processor = new R4MeasureProcessor(resolvedRepo, measureEvaluationOptions);
            var evalType = utils.getMeasureEvalType(reportType, subject);
            var engine = engines.engineFactory(resolvedRepo, measureEvaluationOptions.getEvaluationSettings(), null)
                    .engineFor(null);
            var session = processor
                    .prepareEvaluateMultiMeasuresWithCqlEngine(measures, periodStart, periodEnd, parameters, engine)
                    .sessionFor(engine);
            var subjects = subjectProvider.getSubjects(resolvedRepo, subject).toList();

            members = MemberResults.evaluatedBy(session, subjects);
            reports = processor.reports(measures, periodStart, periodEnd, evalType, engine);
        }
    }

    /** Adds what comes from the request and not from the evaluation. */
    private void complete(
            Batch batch, MeasureReport report, String subject, String productLine, @Nullable String reporter) {
        if (report.getType() == MeasureReport.MeasureReportType.INDIVIDUAL) {
            batch.utils.addProductLineExtension(report, productLine);
        } else {
            batch.utils.addSubjectReference(report, null, subject);
        }
        addReporterAndId(batch.utils, report, reporter);
    }

    private void addReporterAndId(
            R4MeasureServiceUtils r4MeasureServiceUtils, MeasureReport measureReport, String reporter) {
        if (reporter != null && !reporter.isEmpty()) {
            measureReport.setReporter(
                    r4MeasureServiceUtils.getReporter(reporter).orElse(null));
        }
        initializeReport(measureReport);
    }

    /** One bundle for each subject, with its reports in the order of the measures. */
    @VisibleForTesting
    Parameters toParameters(List<ScoredReport<MeasureReport>> reports) {

        final Parameters parameters = new Parameters();
        final Map<String, Bundle> bundleBySubject = new HashMap<>();

        for (var report : reports) {
            var measureReport = report.report();
            var bundle =
                    bundleBySubject.computeIfAbsent(measureReport.getSubject().getReference(), subject -> {
                        Bundle created = new BundleBuilder<>(Bundle.class)
                                .withType(BundleType.SEARCHSET.toString())
                                .build();
                        parameters.addParameter().setName("return").setResource(created);
                        return created;
                    });
            bundle.addEntry(getBundleEntry(serverBase, measureReport));
        }

        return parameters;
    }

    protected void initializeReport(MeasureReport measureReport) {
        if (Strings.isNullOrEmpty(measureReport.getId())) {
            IIdType id = Ids.newId(MeasureReport.class, UUID.randomUUID().toString());
            measureReport.setId(id);
        }
    }

    protected Bundle.BundleEntryComponent getBundleEntry(String serverBase, Resource resource) {
        return new Bundle.BundleEntryComponent().setResource(resource).setFullUrl(getFullUrl(serverBase, resource));
    }
}
