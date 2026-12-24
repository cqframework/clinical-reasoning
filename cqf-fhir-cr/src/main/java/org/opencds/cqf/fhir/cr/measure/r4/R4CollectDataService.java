package org.opencds.cqf.fhir.cr.measure.r4;

import static org.opencds.cqf.fhir.utility.r4.Parameters.part;

import ca.uhn.fhir.repository.IRepository;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Resource;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.helper.DateHelper;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.utility.Ids;

@SuppressWarnings("squid:S107")
public class R4CollectDataService {
    private final IRepository repository;
    private final EngineFactoryProvider engines;
    private final MeasureEvaluationOptions measureEvaluationOptions;
    private final R4RepositorySubjectProvider subjectProvider;
    private final MeasureService<Measure, MeasureReport> measureService;

    public R4CollectDataService(IRepository repository, MeasureEvaluationOptions measureEvaluationOptions) {
        this(repository, measureEvaluationOptions, new RepositoryEngineFactoryProvider());
    }

    /** @param engines creates the CQL engine for each request */
    public R4CollectDataService(
            IRepository repository, MeasureEvaluationOptions measureEvaluationOptions, EngineFactoryProvider engines) {
        this.engines = engines;
        this.repository = repository;
        this.measureEvaluationOptions = measureEvaluationOptions;
        this.subjectProvider = new R4RepositorySubjectProvider(measureEvaluationOptions.getSubjectProviderOptions());
        this.measureService =
                new MeasureService<>(new R4MeasureVersion(), repository, measureEvaluationOptions, engines);
    }

    /**
     * Implements the <a href=
     * "http://hl7.org/fhir/R4/measure-operation-collect-data.html">$collect-data</a>
     * operation found in the
     * <a href="http://hl7.org/fhir/R4/clinicalreasoning-module.html">FHIR Clinical
     * Reasoning Module</a>.
     *
     * <p>
     * Returns a set of parameters with the generated MeasureReport and the
     * resources that were used during the Measure evaluation
     *
     * @param measureId         the measureId of the Measure to sub data for
     * @param periodStart       The start of the reporting period
     * @param periodEnd         The end of the reporting period
     * @param subject           the subject to use for the evaluation
     * @param practitioner      the practitioner to use for the evaluation
     *                          received.
     * @return Parameters the parameters containing the MeasureReport and the
     *         evaluated Resources
     */
    public Parameters collectData(
            IdType measureId,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String subject,
            String practitioner) {

        Parameters parameters = new Parameters();

        List<String> subjects = getSubjects(subject, practitioner, subjectProvider);

        var context = engines.engineFactory(
                        this.repository, this.measureEvaluationOptions.getEvaluationSettings(), null)
                .engineFor(null);

        var period = periodStart == null || periodEnd == null
                ? null
                : DateHelper.buildMeasurementPeriodInterval(periodStart, periodEnd);
        var measures = List.of(repository.read(Measure.class, measureId));
        var plan = measureService.plan(measures, period, null);
        var session = measureService.open(plan, context);
        var members = MemberResults.evaluatedBy(session, subjects);
        var reports = measureService.reports(measures, plan, MeasureEvalType.SUBJECT, session);

        if (subjects.isEmpty()) {
            addReport(reports.first(members).report(), "no-subjectId", parameters);
        } else {
            // One for each subject, in their order
            var reportsBySubject = reports.all(members);
            for (int i = 0; i < subjects.size(); i++) {
                addReport(reportsBySubject.get(i).report(), subjects.get(i).replace("Patient/", ""), parameters);
            }
        }
        return parameters;
    }

    private void addReport(MeasureReport report, String subjectId, Parameters parameters) {
        report.setType(MeasureReport.MeasureReportType.DATACOLLECTION);
        report.setGroup(null);
        parameters.addParameter(part("measureReport-" + subjectId, report));
        if (!report.getEvaluatedResource().isEmpty()) {
            populateEvaluatedResources(report, parameters, subjectId);
        }
    }

    private List<String> getSubjects(String subject, String practitioner, R4RepositorySubjectProvider subjectProvider) {
        if (StringUtils.isNotBlank(practitioner)) {
            if (!practitioner.contains("/")) {
                practitioner = "Practitioner/".concat(practitioner);
            }
            subject = practitioner;
        }

        return subjectProvider.getSubjects(repository, subject).collect(Collectors.toList());
    }

    protected void populateEvaluatedResources(MeasureReport measureReport, Parameters parameters, String subject) {
        measureReport.getEvaluatedResource().forEach(evaluatedResource -> {
            IIdType resourceId = evaluatedResource.getReferenceElement();
            if (resourceId.getResourceType() == null) {
                return;
            } else {
                Ids.simple(resourceId);
            }

            Class<? extends IBaseResource> resourceType = repository
                    .fhirContext()
                    .getResourceDefinition(resourceId.getResourceType())
                    .newInstance()
                    .getClass();
            IBaseResource resource = repository.read(resourceType, resourceId);

            if (resource instanceof Resource resourceBase) {
                parameters.addParameter(part("resource-" + subject, resourceBase));
            }
        });
    }
}
