package org.opencds.cqf.fhir.cr.measure.r4;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.hl7.elm.r1.VersionedIdentifier;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.LibraryEngine;
import org.opencds.cqf.fhir.cql.VersionedIdentifiers;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan.PlannedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.MeasureCql;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureProcessorTimeUtils;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureReports;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4DateHelper;
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache;
import org.opencds.cqf.fhir.utility.search.Searches;

@SuppressWarnings("UnstableApiUsage")
public class R4MeasureProcessor {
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
        var measures = List.of(measure);
        var plan = new EvaluationPlan(
                definitionsOf(measures),
                MeasureEvalType.getEvalType(null, reportType, subjectIds),
                supportingEvidenceMode());
        // Whoever has no results still is one of the subjects
        var subjects = new LinkedHashSet<>(subjectIds);
        subjects.addAll(results.keySet());
        return reports(measures, plan, () -> buildMeasurementPeriod(periodStart, periodEnd))
                .first(MemberResults.of(subjects.stream()
                        .map(subject -> new SubjectCql(subject, List.of(MeasureCql.ofResults(results.get(subject)))))
                        .toList()))
                .report();
    }

    /**
     * Reports on several measures, for any batch of subjects. The subjects come from a session that was
     * {@link #open opened} for the same plan.
     *
     * @param measures those that the plan was made from
     */
    public MeasureReports<Measure, MeasureReport> reports(
            List<Measure> measures,
            CqlPlan plan,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            MeasureEvalType evalType,
            CqlEngine context) {
        return reports(
                measures,
                new EvaluationPlan(plan, evalType, supportingEvidenceMode()),
                () -> MeasureProcessorTimeUtils.getMeasurementPeriod(periodStart, periodEnd, context));
    }

    private MeasureReports<Measure, MeasureReport> reports(
            List<Measure> measures, EvaluationPlan plan, Supplier<Interval> measurementPeriod) {
        var reportType = r4EvalTypeToReportType(plan.evalType(), measures.get(0));
        var pipeline = new MeasurePipeline(
                fhirContext, plan, new R4PopulationBasisValidator(), R4SupportingEvidenceExtension::encode);
        return new MeasureReports<>(measures, pipeline, new R4MeasureReportBuilder(), reportType, measurementPeriod);
    }

    private static List<MeasureDef> definitionsOf(List<Measure> measures) {
        return measures.stream()
                .map(measure -> new R4MeasureDefBuilder().build(measure))
                .toList();
    }

    /** Finds the measures' libraries, and says what to evaluate for each subject. */
    public CqlPlan plan(
            List<Measure> measures,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            @Nullable Parameters parameters) {

        if (measures.isEmpty()) {
            throw new InvalidRequestException("At least one Measure is required");
        }
        measures.forEach(this::checkMeasureLibrary);

        // Do this to be backwards compatible with the previous single-library evaluation:
        // Trigger first-pass validation on measure scoring as well as other aspects of the Measures
        R4MeasureDefBuilder.triggerFirstPassValidation(measures);

        // Also before the libraries are looked up, so that an invalid measure is reported as such
        var definitions = definitionsOf(measures);
        var planned = new ArrayList<PlannedMeasure>();
        for (int i = 0; i < measures.size(); i++) {
            var library = getLibraryVersionIdentifier(measures.get(i));
            planned.add(new PlannedMeasure(definitions.get(i), library.getId()));
        }
        return CqlPlan.of(planned, buildMeasurementPeriod(periodStart, periodEnd), parameters);
    }

    /** @param plan from a processor like this one, which can be in another process */
    public MeasureSession open(CqlPlan plan, CqlEngine engine) {
        var libraryEngine = new LibraryEngine(repository, measureEvaluationOptions.getEvaluationSettings());
        return new MeasureSession(plan, engine, libraryEngine, resolveParameterMap((Parameters) plan.parameters()));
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
