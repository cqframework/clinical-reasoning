package org.opencds.cqf.fhir.cr.measure.r4;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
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
import java.util.function.Supplier;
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
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureProcessorTimeUtils;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.MultiLibraryIdMeasureEngineDetails;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureReports;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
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

    public R4MeasureProcessor(IRepository repository, MeasureEvaluationOptions measureEvaluationOptions) {

        this.repository = Objects.requireNonNull(repository);
        this.measureEvaluationOptions =
                measureEvaluationOptions != null ? measureEvaluationOptions : MeasureEvaluationOptions.defaultOptions();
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
     * Makes a report from CQL results that were calculated earlier.
     *
     * @param results the results by subject
     */
    public MeasureReport evaluateMeasureResults(
            Measure measure,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            String reportType,
            @Nonnull List<String> subjectIds,
            @Nonnull Map<String, CqlEvaluationResult> results) {

        checkMeasureLibrary(measure);
        return firstReport(
                measure,
                MeasureEvalType.getEvalType(null, reportType, subjectIds),
                () -> buildMeasurementPeriod(periodStart, periodEnd),
                subjectIds,
                CompositeEvaluationResultsPerMeasure.of(new R4MeasureDefBuilder().build(measure), results));
    }

    /**
     * Makes a report from CQL results that were calculated earlier.
     *
     * @param reportType the kind of report, unless evalType says it
     * @param compositeEvaluationResultsPerMeasure results that include those of this measure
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

        return firstReport(
                measure,
                MeasureEvalType.getEvalType(evalType, reportType, subjectIds),
                () -> MeasureProcessorTimeUtils.getMeasurementPeriod(periodStart, periodEnd, context),
                subjectIds,
                compositeEvaluationResultsPerMeasure);
    }

    private MeasureReport firstReport(
            Measure measure,
            MeasureEvalType evalType,
            Supplier<Interval> measurementPeriod,
            List<String> subjectIds,
            CompositeEvaluationResultsPerMeasure results) {
        return reports(List.of(measure), evalType, measurementPeriod)
                .first(MemberResults.of(results, subjectIds))
                .report();
    }

    /** Reports on several measures, for any batch of subjects. */
    MeasureReports<Measure, MeasureReport> reports(
            List<Measure> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            MeasureEvalType evalType,
            CqlEngine context) {
        return reports(
                measures,
                evalType,
                () -> MeasureProcessorTimeUtils.getMeasurementPeriod(periodStart, periodEnd, context));
    }

    private MeasureReports<Measure, MeasureReport> reports(
            List<Measure> measures, MeasureEvalType evalType, Supplier<Interval> measurementPeriod) {
        var reportType = r4EvalTypeToReportType(evalType, measures.get(0));
        var plan = new EvaluationPlan(definitionsOf(measures), evalType, supportingEvidenceMode());
        var pipeline = new MeasurePipeline(
                fhirContext, plan, new R4PopulationBasisValidator(), R4SupportingEvidenceExtension::encode);
        return new MeasureReports<>(measures, pipeline, new R4MeasureReportBuilder(), reportType, measurementPeriod);
    }

    private static List<MeasureDef> definitionsOf(List<Measure> measures) {
        return measures.stream()
                .map(measure -> new R4MeasureDefBuilder().build(measure))
                .toList();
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

        // Also before the libraries are looked up, so that an invalid measure is reported as such
        var definitions = definitionsOf(measures);
        var multiLibraryIdMeasureEngineDetails = getMultiLibraryIdMeasureEngineDetails(measures, definitions);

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
        MeasureSession sessionFor(CqlEngine engine) {
            if (session == null || session.engine() != engine) {
                session = new MeasureSession(
                        engine, multiLibraryIdMeasureEngineDetails, zonedMeasurementPeriod, parametersMap);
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

    private MultiLibraryIdMeasureEngineDetails getMultiLibraryIdMeasureEngineDetails(
            List<Measure> measures, List<MeasureDef> definitions) {

        var definitionsByLibrary = ImmutableListMultimap.<VersionedIdentifier, MeasureDef>builder();
        for (int i = 0; i < measures.size(); i++) {
            definitionsByLibrary.put(getLibraryVersionIdentifier(measures.get(i)), definitions.get(i));
        }

        var libraryEngine = new LibraryEngine(repository, this.measureEvaluationOptions.getEvaluationSettings());
        var builder = MultiLibraryIdMeasureEngineDetails.builder(libraryEngine);
        definitionsByLibrary
                .build()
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
