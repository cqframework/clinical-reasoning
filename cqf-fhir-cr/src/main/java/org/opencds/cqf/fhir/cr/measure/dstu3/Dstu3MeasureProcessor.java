package org.opencds.cqf.fhir.cr.measure.dstu3;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.hl7.elm.r1.VersionedIdentifier;
import org.hl7.fhir.dstu3.model.IdType;
import org.hl7.fhir.dstu3.model.Library;
import org.hl7.fhir.dstu3.model.Measure;
import org.hl7.fhir.dstu3.model.MeasureReport;
import org.hl7.fhir.dstu3.model.Parameters;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.LibraryEngine;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureProcessorTimeUtils;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.MultiLibraryIdMeasureEngineDetails;
import org.opencds.cqf.fhir.cr.measure.common.SubjectProvider;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvidenceEncoder;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureReports;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache;
import org.opencds.cqf.fhir.utility.repository.FederatedRepository;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

@SuppressWarnings("squid:S1135")
public class Dstu3MeasureProcessor {
    private final IRepository repository;
    private final EngineFactoryProvider engines;
    private final MeasureEvaluationOptions measureEvaluationOptions;
    private final SubjectProvider subjectProvider;
    private final FhirContext fhirContext = FhirContext.forDstu3Cached();

    public Dstu3MeasureProcessor(IRepository repository, MeasureEvaluationOptions measureEvaluationOptions) {
        this(repository, measureEvaluationOptions, new Dstu3RepositorySubjectProvider());
    }

    public Dstu3MeasureProcessor(
            IRepository repository,
            MeasureEvaluationOptions measureEvaluationOptions,
            SubjectProvider subjectProvider) {
        this(repository, measureEvaluationOptions, subjectProvider, new RepositoryEngineFactoryProvider());
    }

    /** @param engines creates the CQL engine for each evaluation */
    public Dstu3MeasureProcessor(
            IRepository repository,
            MeasureEvaluationOptions measureEvaluationOptions,
            SubjectProvider subjectProvider,
            EngineFactoryProvider engines) {
        this.engines = engines;
        this.repository = Objects.requireNonNull(repository);
        this.measureEvaluationOptions =
                measureEvaluationOptions != null ? measureEvaluationOptions : MeasureEvaluationOptions.defaultOptions();
        this.subjectProvider = subjectProvider;
    }

    public MeasureReport evaluateMeasure(
            IdType measureId,
            String periodStart,
            String periodEnd,
            String reportType,
            List<String> subjectIds,
            IBaseBundle additionalData,
            Parameters parameters) {
        var measure = this.repository.read(Measure.class, measureId);
        return this.evaluateMeasure(
                measure, periodStart, periodEnd, reportType, subjectIds, additionalData, parameters);
    }

    // NOTE: Do not make a top-level function that takes a Measure resource. This
    // ensures that
    // the repositories are set up correctly.
    protected MeasureReport evaluateMeasure(
            Measure measure,
            String periodStart,
            String periodEnd,
            String reportType,
            List<String> subjectIds,
            IBaseBundle additionalData,
            Parameters parameters) {

        return evaluateScored(measure, periodStart, periodEnd, reportType, subjectIds, additionalData, parameters)
                .report();
    }

    /** The first report, and what it was made from. */
    ScoredReport<MeasureReport> evaluateScored(
            Measure measure,
            String periodStart,
            String periodEnd,
            String reportType,
            List<String> subjectIds,
            IBaseBundle additionalData,
            Parameters parameters) {
        checkMeasureLibrary(measure);

        Interval measurementPeriodParams = MeasureProcessorTimeUtils.buildMeasurementPeriod(periodStart, periodEnd);

        var actualRepo = this.repository;
        if (additionalData != null) {
            actualRepo = new FederatedRepository(
                    this.repository, new InMemoryFhirRepository(this.repository.fhirContext(), additionalData));
        }
        var subjects = subjectProvider.getSubjects(actualRepo, subjectIds).toList();
        var evalType = getMeasureEvalType(reportType, subjects);
        var context = engines.engineFactory(
                        this.repository, this.measureEvaluationOptions.getEvaluationSettings(), additionalData)
                .engineFor(null);

        var measureDef = new Dstu3MeasureDefBuilder().build(measure);
        var measureLibraryIdEngineDetails = buildLibraryIdEngineDetails(measure, measureDef);

        var measureUrls = Optional.ofNullable(measure.getUrl()).map(List::of).orElse(List.of("Unknown Measure URL"));

        // Build parameters map: user params + measurement period
        final Map<String, Object> parametersMap =
                parameters != null ? new HashMap<>(resolveParameterMap(parameters)) : new HashMap<>();

        MeasureProcessorTimeUtils.resolveMeasurementPeriodIntoParameters(
                measurementPeriodParams,
                context,
                measureLibraryIdEngineDetails.getLibraryIdentifiers(),
                measureUrls,
                parametersMap);

        var zonedMeasurementPeriod = MeasureProcessorTimeUtils.getZonedTimeZoneForEval(
                MeasureProcessorTimeUtils.getDefaultMeasurementPeriod(measurementPeriodParams, context));

        var session = new MeasureSession(context, measureLibraryIdEngineDetails, zonedMeasurementPeriod, parametersMap);

        var plan =
                new EvaluationPlan(List.of(measureDef), evalType, measureEvaluationOptions.getSupportingEvidenceMode());
        var pipeline =
                new MeasurePipeline(fhirContext, plan, new Dstu3PopulationBasisValidator(), EvidenceEncoder.NONE);

        var reports = new MeasureReports<>(
                List.of(measure),
                pipeline,
                new Dstu3MeasureReportBuilder(),
                evalTypeToReportType(evalType),
                () -> MeasureProcessorTimeUtils.getDefaultMeasurementPeriod(measurementPeriodParams, context));
        return reports.first(MemberResults.evaluatedBy(session, subjects));
    }

    private MultiLibraryIdMeasureEngineDetails buildLibraryIdEngineDetails(Measure measure, MeasureDef measureDef) {

        var libraryVersionIdentifier = getLibraryVersionIdentifier(measure);

        final LibraryEngine libraryEngine = getLibraryEngine();

        return MultiLibraryIdMeasureEngineDetails.builder(libraryEngine)
                .addLibraryIdToMeasureId(new VersionedIdentifier().withId(libraryVersionIdentifier.getId()), measureDef)
                .build();
    }

    protected MeasureReportType evalTypeToReportType(MeasureEvalType measureEvalType) {
        return switch (measureEvalType) {
            case PATIENT, SUBJECT -> MeasureReportType.INDIVIDUAL;
            case PATIENTLIST, SUBJECTLIST -> MeasureReportType.PATIENTLIST;
            case POPULATION -> MeasureReportType.SUMMARY;
        };
    }

    protected LibraryEngine getLibraryEngine() {
        return new LibraryEngine(repository, this.measureEvaluationOptions.getEvaluationSettings());
    }

    private VersionedIdentifier getLibraryVersionIdentifier(Measure measure) {
        var reference = measure.getLibrary().get(0);

        var library = this.repository.read(Library.class, reference.getReferenceElement());

        return new VersionedIdentifier().withId(library.getName()).withVersion(library.getVersion());
    }

    private MeasureEvalType getMeasureEvalType(String reportType, List<String> subjectIds) {
        return MeasureEvalType.fromCode(reportType)
                .orElse(
                        subjectIds == null || subjectIds.isEmpty() || subjectIds.get(0) == null
                                ? MeasureEvalType.POPULATION
                                : MeasureEvalType.SUBJECT);
    }

    private void checkMeasureLibrary(Measure measure) {
        if (!measure.hasLibrary()) {
            throw new InvalidRequestException(
                    "Measure %s does not have a primary library specified".formatted(measure.getUrl()));
        }
    }

    private Map<String, Object> resolveParameterMap(Parameters parameters) {
        Map<String, Object> parameterMap = new HashMap<>();
        // Cached because creating a resolver reads the whole FHIR model, which takes tens of milliseconds
        var modelResolver = FhirModelResolverCache.resolverForVersion(FhirVersionEnum.DSTU3);
        parameters.getParameter().forEach(param -> {
            Object value;
            if (param.hasResource()) {
                value = param.getResource();
            } else {
                value = param.getValue();
                if (value instanceof IPrimitiveType<?> type) {
                    // TODO: handle Code, CodeableConcept, Quantity, etc
                    // resolves Date/Time values
                    value = modelResolver.toSimpleCqlType(type);
                }
            }
            if (parameterMap.containsKey(param.getName())) {
                if (parameterMap.get(param.getName()) instanceof List) {
                    if (value != null) {
                        @SuppressWarnings("unchecked")
                        var list = (List<Object>) parameterMap.get(param.getName());
                        list.add(value);
                    }
                } else {
                    // We need a mutable list here, otherwise, retrieving the list above will fail with
                    // UnsupportedOperationException
                    parameterMap.put(
                            param.getName(), new ArrayList<>(Arrays.asList(parameterMap.get(param.getName()), value)));
                }
            } else {
                parameterMap.put(param.getName(), value);
            }
        });
        return parameterMap;
    }
}
