package org.opencds.cqf.fhir.cr.measure.r4;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableListMultimap;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.hl7.elm.r1.VersionedIdentifier;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.LibraryEngine;
import org.opencds.cqf.fhir.cql.VersionedIdentifiers;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvaluationResultHandler;
import org.opencds.cqf.fhir.cr.measure.common.MeasureProcessorTimeUtils;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.MultiLibraryIdMeasureEngineDetails;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4DateHelper;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureServiceUtils;
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache;
import org.opencds.cqf.fhir.utility.search.Searches;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@SuppressWarnings("UnstableApiUsage")
public class R4MeasureProcessor {
    private static final Logger log = LoggerFactory.getLogger(R4MeasureProcessor.class);

    private final IRepository repository;
    private final MeasureEvaluationOptions measureEvaluationOptions;
    private final FhirContext fhirContext = FhirContext.forR4Cached();
    private final MeasureEvaluationResultHandler measureEvaluationResultHandler;

    public R4MeasureProcessor(IRepository repository, MeasureEvaluationOptions measureEvaluationOptions) {

        this.repository = Objects.requireNonNull(repository);
        this.measureEvaluationOptions =
                measureEvaluationOptions != null ? measureEvaluationOptions : MeasureEvaluationOptions.defaultOptions();
        this.measureEvaluationResultHandler =
                new MeasureEvaluationResultHandler(this.measureEvaluationOptions, new R4PopulationBasisValidator());
    }

    // Expose this so CQL measure evaluation can use the same Repository as the one passed to the
    // processor: this may be some sort of federated proxy repository initialized at runtime
    public IRepository getRepository() {
        return repository;
    }

    private SupportingEvidenceMode supportingEvidenceMode() {
        return measureEvaluationOptions.getSupportingEvidenceMode();
    }

    public MeasureReport evaluateMeasure(
            MeasureReference measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            List<String> subjectIds,
            MeasureEvalType evalType,
            CqlEngine context,
            CompositeEvaluationResultsPerMeasure compositeEvaluationResultsPerMeasure) {
        return this.evaluateMeasure(
                resolveMeasure(measure),
                periodStart,
                periodEnd,
                reportType,
                subjectIds,
                evalType,
                context,
                compositeEvaluationResultsPerMeasure);
    }

    /**
     * Evaluation method that consumes pre-calculated CQL results, Processes results, builds Measure Report
     * @param measure Measure resource
     * @param periodStart start date of Measurement Period
     * @param periodEnd end date of Measurement Period
     * @param reportType type of report
     * @param subjectIds the subjectIds to process
     * @param results the pre-calculated expression results
     * @return Measure Report Object
     */
    public MeasureReport evaluateMeasureResults(
            Measure measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            @Nonnull List<String> subjectIds,
            @Nonnull Map<String, CqlEvaluationResult> results) {

        return evaluateMeasureCaptureDef(measure, periodStart, periodEnd, reportType, subjectIds, results)
                .measureReport();
    }

    /**
     * Evaluation method that generates CQL results, Processes results, builds Measure Report
     * @param measure Measure resource
     * @param periodStart start date of Measurement Period
     * @param periodEnd end date of Measurement Period
     * @param reportType type of report that defines MeasureReport Type
     * @param subjectIds the subjectIds to process
     * @param evalType the type of evaluation to process, this is an output of reportType param
     * @return Measure Report resource
     */
    public MeasureReport evaluateMeasure(
            Measure measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            List<String> subjectIds,
            MeasureEvalType evalType,
            CqlEngine context,
            CompositeEvaluationResultsPerMeasure compositeEvaluationResultsPerMeasure) {

        return evaluateMeasureCaptureDef(
                        measure,
                        periodStart,
                        periodEnd,
                        reportType,
                        subjectIds,
                        evalType,
                        context,
                        compositeEvaluationResultsPerMeasure)
                .measureReport();
    }

    /**
     * Test-visible evaluation method that captures both MeasureDef and MeasureReport.
     * <p>
     * <strong>TEST INFRASTRUCTURE ONLY - DO NOT USE IN PRODUCTION CODE</strong>
     * </p>
     * <p>
     * This method is package-private and annotated with @VisibleForTesting to support
     * test frameworks that need to assert on both pre-scoring state (MeasureDef) and
     * post-scoring state (MeasureReport).
     * </p>
     *
     * @param measure Measure resource
     * @param periodStart start date of Measurement Period
     * @param periodEnd end date of Measurement Period
     * @param reportType type of report
     * @param subjectIds the subjectIds to process
     * @param results the pre-calculated expression results
     * @return MeasureDefAndR4MeasureReport containing both MeasureDef and MeasureReport
     */
    @VisibleForTesting
    MeasureDefAndR4MeasureReport evaluateMeasureCaptureDef(
            Measure measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            @Nonnull List<String> subjectIds,
            @Nonnull Map<String, CqlEvaluationResult> results) {

        checkMeasureLibrary(measure);

        MeasureEvalType evaluationType = MeasureEvalType.getEvalType(null, reportType, subjectIds);
        // Measurement Period: operation parameter defined measurement period
        Interval measurementPeriod = buildMeasurementPeriod(periodStart, periodEnd);

        // setup MeasureDef
        var measureDef = new R4MeasureDefBuilder().build(measure);

        // Process Criteria Expression Results
        measureEvaluationResultHandler.processResults(fhirContext, results, measureDef, evaluationType);

        // Build Measure Report with Results
        MeasureReport measureReport = new R4MeasureReportBuilder(supportingEvidenceMode())
                .build(
                        measure,
                        measureDef,
                        r4EvalTypeToReportType(evaluationType, measure),
                        measurementPeriod,
                        subjectIds);

        return new MeasureDefAndR4MeasureReport(measureDef, measureReport, results);
    }

    /**
     * Test-visible evaluation method that captures both MeasureDef and MeasureReport.
     * <p>
     * <strong>TEST INFRASTRUCTURE ONLY - DO NOT USE IN PRODUCTION CODE</strong>
     * </p>
     * <p>
     * This overload accepts CompositeEvaluationResultsPerMeasure for multi-measure evaluation.
     * </p>
     *
     * @param measure Measure resource
     * @param periodStart start date of Measurement Period
     * @param periodEnd end date of Measurement Period
     * @param reportType type of report that defines MeasureReport Type
     * @param subjectIds the subjectIds to process
     * @param evalType the type of evaluation to process
     * @param context CQL engine context
     * @param compositeEvaluationResultsPerMeasure composite evaluation results
     * @return MeasureDefAndR4MeasureReport containing both MeasureDef and MeasureReport
     */
    @VisibleForTesting
    MeasureDefAndR4MeasureReport evaluateMeasureCaptureDef(
            Measure measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            List<String> subjectIds,
            MeasureEvalType evalType,
            CqlEngine context,
            CompositeEvaluationResultsPerMeasure compositeEvaluationResultsPerMeasure) {

        MeasureEvalType evaluationType = MeasureEvalType.getEvalType(evalType, reportType, subjectIds);

        // setup MeasureDef
        var measureDef = new R4MeasureDefBuilder().build(measure);

        final var resultForThisMeasure =
                compositeEvaluationResultsPerMeasure.processMeasureForSuccessOrFailure(measureDef);

        measureEvaluationResultHandler.processResults(fhirContext, resultForThisMeasure, measureDef, evaluationType);

        var measurementPeriod = MeasureProcessorTimeUtils.getMeasurementPeriod(periodStart, periodEnd, context);

        // Build Measure Report with Results
        MeasureReport measureReport = new R4MeasureReportBuilder(supportingEvidenceMode())
                .build(
                        measure,
                        measureDef,
                        r4EvalTypeToReportType(evaluationType, measure),
                        measurementPeriod,
                        subjectIds);

        return new MeasureDefAndR4MeasureReport(measureDef, measureReport, resultForThisMeasure);
    }

    /**
     * Test-visible evaluation method that captures both MeasureDef and MeasureReport.
     * <p>
     * <strong>TEST INFRASTRUCTURE ONLY - DO NOT USE IN PRODUCTION CODE</strong>
     * </p>
     * <p>
     * This overload accepts a MeasureReference for flexible measure resolution (by ID, identifier,
     * or canonical URL) and delegates to the Measure-based overload after resolution.
     * </p>
     *
     * @param measure a MeasureReference (ById, ByIdentifier, or ByCanonicalUrl)
     * @param periodStart start date of Measurement Period
     * @param periodEnd end date of Measurement Period
     * @param reportType type of report that defines MeasureReport Type
     * @param subjectIds the subjectIds to process
     * @param evalType the type of evaluation to process
     * @param context CQL engine context
     * @param compositeEvaluationResultsPerMeasure composite evaluation results
     * @return MeasureDefAndR4MeasureReport containing both MeasureDef and MeasureReport
     */
    @VisibleForTesting
    MeasureDefAndR4MeasureReport evaluateMeasureCaptureDef(
            MeasureReference measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            List<String> subjectIds,
            MeasureEvalType evalType,
            CqlEngine context,
            CompositeEvaluationResultsPerMeasure compositeEvaluationResultsPerMeasure) {

        return evaluateMeasureCaptureDef(
                resolveMeasure(measure),
                periodStart,
                periodEnd,
                reportType,
                subjectIds,
                evalType,
                context,
                compositeEvaluationResultsPerMeasure);
    }

    public CompositeEvaluationResultsPerMeasure evaluateMeasureWithCqlEngine(
            List<String> subjects,
            MeasureReference measureRef,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context) {

        return evaluateMultiMeasuresWithCqlEngine(
                subjects, List.of(resolveMeasure(measureRef)), periodStart, periodEnd, parameters, context);
    }

    private Measure resolveMeasure(MeasureReference ref) {
        var utils = new R4MeasureServiceUtils(this.repository);
        if (ref instanceof MeasureReference.ById byId) {
            return utils.resolveById((IdType) byId.id());
        } else if (ref instanceof MeasureReference.ByIdentifier byIdent) {
            return utils.resolveByIdentifier(byIdent.identifier());
        } else if (ref instanceof MeasureReference.ByCanonicalUrl byUrl) {
            return utils.resolveByUrl(byUrl.url());
        }
        throw new IllegalArgumentException("Unknown MeasureReference type: " + ref.getClass());
    }

    public CompositeEvaluationResultsPerMeasure evaluateMeasureIdWithCqlEngine(
            List<String> subjects,
            IIdType measureId,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context) {

        return evaluateMultiMeasuresWithCqlEngine(
                subjects,
                List.of(R4MeasureServiceUtils.resolveById(measureId, repository)),
                periodStart,
                periodEnd,
                parameters,
                context);
    }

    public CompositeEvaluationResultsPerMeasure evaluateMeasureWithCqlEngine(
            List<String> subjects,
            Measure measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context) {

        return evaluateMultiMeasuresWithCqlEngine(
                subjects, List.of(measure), periodStart, periodEnd, parameters, context);
    }

    public CompositeEvaluationResultsPerMeasure evaluateMultiMeasureIdsWithCqlEngine(
            List<String> subjects,
            List<IdType> measureIds,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context) {
        return evaluateMultiMeasuresWithCqlEngine(
                subjects,
                measureIds.stream()
                        .map(IIdType::toUnqualifiedVersionless)
                        .map(id -> R4MeasureServiceUtils.resolveById(id, repository))
                        .toList(),
                periodStart,
                periodEnd,
                parameters,
                context);
    }

    /**
     * Does the work that does not depend on the subject. Prepare once and pass the result to
     * {@link #preparedEvaluateMultiMeasuresWithCqlEngine} for each batch of subjects.
     */
    public MultiMeasuresPreparedContext prepareEvaluateMultiMeasuresWithCqlEngine(
            List<Measure> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context) {

        measures.forEach(this::checkMeasureLibrary);

        var measurementPeriodParams = buildMeasurementPeriod(periodStart, periodEnd);
        var zonedMeasurementPeriod = MeasureProcessorTimeUtils.getZonedTimeZoneForEval(
                MeasureProcessorTimeUtils.getDefaultMeasurementPeriod(measurementPeriodParams, context));

        // Do this to be backwards compatible with the previous single-library evaluation:
        // Trigger first-pass validation on measure scoring as well as other aspects of the Measures
        R4MeasureDefBuilder.triggerFirstPassValidation(measures);

        var multiLibraryIdMeasureEngineDetails = getMultiLibraryIdMeasureEngineDetails(measures);

        var measureUrls = measures.stream()
                .map(Measure::getUrl)
                .map(url -> Optional.ofNullable(url).orElse("Unknown Measure URL"))
                .toList();

        final Map<String, Object> parametersMap = new HashMap<>(resolveParameterMap(parameters));

        MeasureProcessorTimeUtils.resolveMeasurementPeriodIntoParameters(
                measurementPeriodParams,
                context,
                multiLibraryIdMeasureEngineDetails.getLibraryIdentifiers(),
                measureUrls,
                parametersMap);

        return new MultiMeasuresPreparedContext(
                zonedMeasurementPeriod, multiLibraryIdMeasureEngineDetails, parametersMap);
    }

    public class MultiMeasuresPreparedContext {
        private final ZonedDateTime zonedMeasurementPeriod;

        public ZonedDateTime getZonedMeasurementPeriod() {
            return zonedMeasurementPeriod;
        }

        private final MultiLibraryIdMeasureEngineDetails multiLibraryIdMeasureEngineDetails;

        public MultiLibraryIdMeasureEngineDetails getMultiLibraryIdMeasureEngineDetails() {
            return multiLibraryIdMeasureEngineDetails;
        }

        private final Map<String, Object> parametersMap;

        public Map<String, Object> getParametersMap() {
            return parametersMap;
        }

        public MultiMeasuresPreparedContext(
                ZonedDateTime zonedMeasurementPeriod,
                MultiLibraryIdMeasureEngineDetails multiLibraryIdMeasureEngineDetails,
                Map<String, Object> parametersMap) {
            this.zonedMeasurementPeriod = zonedMeasurementPeriod;
            this.multiLibraryIdMeasureEngineDetails = multiLibraryIdMeasureEngineDetails;
            this.parametersMap = parametersMap;
        }

        private MeasureSession session;

        /** The session for this engine, kept so that evaluating subjects one call at a time stays cheap. */
        private MeasureSession sessionFor(CqlEngine engine) {
            if (session == null || session.engine() != engine) {
                session = new MeasureSession(
                        engine,
                        multiLibraryIdMeasureEngineDetails,
                        zonedMeasurementPeriod,
                        parametersMap,
                        measureEvaluationOptions.getMembershipRules());
            }
            return session;
        }
    }

    public CompositeEvaluationResultsPerMeasure evaluateMultiMeasuresWithCqlEngine(
            List<String> subjects,
            List<Measure> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context) {

        var preparedContext =
                prepareEvaluateMultiMeasuresWithCqlEngine(measures, periodStart, periodEnd, parameters, context);
        return preparedEvaluateMultiMeasuresWithCqlEngine(
                subjects, measures, periodStart, periodEnd, parameters, context, preparedContext);
    }

    public CompositeEvaluationResultsPerMeasure preparedEvaluateMultiMeasuresWithCqlEngine(
            List<String> subjects,
            List<Measure> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters,
            CqlEngine context,
            MultiMeasuresPreparedContext preparedContext) {

        log.info(
                "Evaluating CQL for SINGLE/MULITPLE: {} measure(s): {}, subjectCount: {}, periodStart: {}, periodEnd: {}",
                measures.size() > 1 ? "MULTIPLE" : "SINGLE",
                measures.stream()
                        .map(m -> "%s (id=%s)"
                                .formatted(
                                        m.getUrl() != null ? m.getUrl() : "unknown-url",
                                        m.getIdPart() != null ? m.getIdPart() : "unknown-id"))
                        .toList(),
                subjects.size(),
                periodStart,
                periodEnd);

        // populate results from Library $evaluate
        return preparedContext.sessionFor(context).evaluate(subjects);
    }

    /**
     * Summary reports for a cohort, evaluated one subject at a time. Only totals are kept, so memory
     * does not grow with the CQL results of the whole cohort.
     *
     * @return for each measure, its report and a def with the scores and counts but no subjects
     */
    List<MeasureDefAndR4MeasureReport> evaluateSummaries(
            Iterable<String> subjects,
            List<Measure> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            CqlEngine context,
            MultiMeasuresPreparedContext preparedContext) {

        var defs = measures.stream()
                .map(measure -> new R4MeasureDefBuilder().build(measure))
                .toList();
        var plan = EvaluationPlan.of(defs, measureEvaluationOptions.getMembershipRules());
        var totals = new MeasurePipeline(
                        fhirContext, preparedContext.sessionFor(context), plan, new R4PopulationBasisValidator())
                .summarize(subjects);
        var measurementPeriod = MeasureProcessorTimeUtils.getMeasurementPeriod(periodStart, periodEnd, context);

        var reports = new ArrayList<MeasureDefAndR4MeasureReport>();
        for (int i = 0; i < measures.size(); i++) {
            var scored = MeasurePipeline.score(fhirContext, totals.get(i));
            var report = new R4MeasureReportBuilder(supportingEvidenceMode())
                    .build(measures.get(i), scored, MeasureReportType.SUMMARY, measurementPeriod, List.of());
            reports.add(new MeasureDefAndR4MeasureReport(scored, report, Map.of()));
        }
        return reports;
    }

    private MultiLibraryIdMeasureEngineDetails getMultiLibraryIdMeasureEngineDetails(List<Measure> measures) {

        var libraryIdentifiersToMeasureIds = measures.stream()
                .collect(ImmutableListMultimap.toImmutableListMultimap(
                        this::getLibraryVersionIdentifier, // key function
                        measure -> new R4MeasureDefBuilder().build(measure) // value function
                        ));

        var libraryEngine = new LibraryEngine(repository, this.measureEvaluationOptions.getEvaluationSettings());

        var builder = MultiLibraryIdMeasureEngineDetails.builder(libraryEngine);

        libraryIdentifiersToMeasureIds
                .entries()
                .forEach(entry -> builder.addLibraryIdToMeasureId(
                        new VersionedIdentifier().withId(entry.getKey().getId()), entry.getValue()));

        return builder.build();
    }

    /**
     * method used to extract appropriate Measure Report type from operation defined Evaluation Type
     * @param measureEvalType operation evaluation type
     * @param measure resource used for evaluation
     * @return report type for Measure Report
     */
    protected MeasureReportType r4EvalTypeToReportType(MeasureEvalType measureEvalType, Measure measure) {
        return switch (measureEvalType) {
            case SUBJECT -> MeasureReportType.INDIVIDUAL;
            case SUBJECTLIST -> MeasureReportType.SUBJECTLIST;
            case POPULATION -> MeasureReportType.SUMMARY;
            default ->
                throw new InvalidRequestException("Unsupported MeasureEvalType: %s for Measure: %s"
                        .formatted(measureEvalType.toCode(), measure.getUrl()));
        };
    }

    /**
     * method to extract Library version defined on the Measure resource
     * @param measure resource that has desired Library
     * @return version identifier of Library
     */
    public VersionedIdentifier getLibraryVersionIdentifier(Measure measure) {

        if (measure == null) {
            throw new InvalidRequestException("Measure provided is null");
        }

        if (!measure.hasLibrary() || measure.getLibrary().isEmpty()) {
            throw new InvalidRequestException(
                    "Measure %s does not have a primary library specified".formatted(measure.getUrl()));
        }

        var url = measure.getLibrary().get(0).asStringValue();

        Bundle b = this.repository.search(Bundle.class, Library.class, Searches.byCanonical(url), null);
        if (b.getEntry().isEmpty()) {
            var errorMsg = "Unable to find Library with url: %s".formatted(url);
            throw new ResourceNotFoundException(errorMsg);
        }
        return VersionedIdentifiers.forUrl(url);
    }

    protected void checkMeasureLibrary(Measure measure) {
        if (!measure.hasLibrary()) {
            throw new InvalidRequestException(
                    "Measure %s does not have a primary library specified".formatted(measure.getUrl()));
        }
    }

    /**
     * convert Parameters resource for injection into format for cql evaluation
     * @param parameters resource used to store cql parameters
     * @return mapped parameters
     */
    public static Map<String, Object> resolveParameterMap(Parameters parameters) {
        if (parameters == null) {
            return Map.of();
        }

        Map<String, Object> parameterMap = new HashMap<>();
        // Cached because creating a resolver reads the whole FHIR model, which takes tens of milliseconds
        var modelResolver = FhirModelResolverCache.resolverForVersion(FhirVersionEnum.R4);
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

    public static Interval buildMeasurementPeriod(ZonedDateTime periodStart, ZonedDateTime periodEnd) {
        Interval measurementPeriod = null;
        if (periodStart != null && periodEnd != null) {
            // Operation parameter defined measurementPeriod
            var helper = new R4DateHelper();
            measurementPeriod = helper.buildMeasurementPeriodInterval(periodStart, periodEnd);
        }
        return measurementPeriod;
    }
}
