package org.opencds.cqf.fhir.cr.measure;

import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.NotImplementedOperationException;
import ca.uhn.fhir.rest.server.exceptions.PreconditionFailedException;
import ca.uhn.fhir.util.BundleBuilder;
import com.google.common.annotations.VisibleForTesting;
import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.LibraryEngine;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan.PlannedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.HapiFhirModel;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureProcessorTimeUtils;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSessions;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureReports;
import org.opencds.cqf.fhir.cr.measure.pipeline.MemberResults;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluates measures. It connects the operations of a server to the pipeline, and is the same for every
 * FHIR version and any number of measures and subjects:
 * <pre>
 * operation provider ─ {@link MeasureRequest} ─> MeasureService ─> {@link MeasurePipeline} ─> {@link MeasureReports}
 * </pre>
 * Whatever depends on the FHIR version comes from its {@link MeasureVersion}. A single measure or report
 * is the first of a batch.
 * <p>
 * {@link #evaluate} does everything for a request. A caller that has an engine of its own, or divides
 * the subjects between processes, takes the same steps with {@link #plan}, {@link #open} and
 * {@link #reports}.
 *
 * @param <M> the {@code Measure} of the FHIR version
 * @param <R> the {@code MeasureReport} of the FHIR version
 */
@SuppressWarnings("UnstableApiUsage")
public final class MeasureService<M extends IBaseResource, R extends IBaseResource> {

    private static final Logger logger = LoggerFactory.getLogger(MeasureService.class);

    private final MeasureVersion<M, R> version;
    private final IRepository repository;
    private final MeasureEvaluationOptions options;
    private final EngineFactoryProvider engines;

    public MeasureService(MeasureVersion<M, R> version, IRepository repository, MeasureEvaluationOptions options) {
        this(version, repository, options, new RepositoryEngineFactoryProvider());
    }

    /** @param engines creates the CQL engine for each request */
    public MeasureService(
            MeasureVersion<M, R> version,
            IRepository repository,
            MeasureEvaluationOptions options,
            EngineFactoryProvider engines) {
        this.version = Objects.requireNonNull(version);
        this.repository = Objects.requireNonNull(repository);
        this.options = options == null ? MeasureEvaluationOptions.defaultOptions() : options;
        this.engines = engines;
    }

    /**
     * @return for individual reports, one for each subject and measure, in that order, and otherwise one
     *     for each measure
     */
    public List<ScoredReport<R>> evaluate(MeasureRequest request) {
        var batch = prepare(request);
        var reports = batch.reports().all(batch.members());
        reports.forEach(report -> version.complete(report.report(), request));
        return reports;
    }

    /** The first report, or one that is about nobody if there are no subjects. */
    public ScoredReport<R> evaluateFirst(MeasureRequest request) {
        var batch = prepare(request);
        var report = batch.reports().first(batch.members());
        version.complete(report.report(), request);
        return report;
    }

    /** Members to go through the pipeline, and reports to come out of it. Nothing is evaluated yet. */
    private record Batch<M, R>(MemberResults members, MeasureReports<M, R> reports) {}

    private Batch<M, R> prepare(MeasureRequest request) {
        if (options.isEnsureSearchParameters()) {
            ensureSupplementalDataSearchParameter();
        }
        var measures = version.read(request.measures(), repository);
        var evalType = version.evalType(request.reportType(), request.members());
        var plan = plan(measures, request.period(), request.parameters());
        var engine = engines.engineFactory(repository, options.getEvaluationSettings(), null)
                .engineFor(null);
        var session = open(plan, engine);
        var subjects = version.subjectProvider(options.getSubjectProviderOptions())
                .getSubjects(repository, request.members())
                .toList();
        logger.debug("Evaluating {} measures for {} subjects", measures.size(), subjects.size());
        return new Batch<>(MemberResults.evaluatedBy(session, subjects), reports(measures, plan, evalType, engine));
    }

    /**
     * Finds the measures' libraries, and says what to evaluate for each subject.
     *
     * @param period null for the default of the CQL
     */
    public CqlPlan plan(List<M> measures, @Nullable Interval period, @Nullable IBaseParameters parameters) {
        if (measures.isEmpty()) {
            throw new InvalidRequestException("At least one Measure is required");
        }
        // Before the libraries are looked up, so that an invalid measure is reported as such
        var definitions = version.define(measures);
        var planned = new ArrayList<PlannedMeasure>();
        for (int i = 0; i < measures.size(); i++) {
            planned.add(new PlannedMeasure(definitions.get(i), version.libraryName(measures.get(i), repository)));
        }
        return MeasureSessions.plan(planned, period, (Serializable) parameters);
    }

    /**
     * Prepares the CQL of a plan on an engine, for any number of subjects.
     *
     * @param plan from a service like this one, which can be in another process
     */
    public MeasureSession open(CqlPlan plan, CqlEngine engine) {
        var libraryEngine = new LibraryEngine(repository, options.getEvaluationSettings());
        return MeasureSessions.open(plan, engine, libraryEngine, cqlParameters((IBaseParameters) plan.parameters()));
    }

    /**
     * Reports for any batch of members that are {@link MemberResults#evaluatedBy evaluated by} a session
     * of the same plan.
     *
     * @param measures those that the plan was made from
     * @param engine that of the session, which knows the default period
     */
    public MeasureReports<M, R> reports(List<M> measures, CqlPlan plan, MeasureEvalType evalType, CqlEngine engine) {
        var period = MeasureSessions.periodOf(plan);
        return reports(
                measures,
                new EvaluationPlan(plan, evalType, options.getSupportingEvidenceMode()),
                () -> MeasureProcessorTimeUtils.getDefaultMeasurementPeriod(period, engine));
    }

    /** Reports from CQL that was evaluated earlier, for members that are {@link MemberResults#of made of} it. */
    public MeasureReports<M, R> reports(List<M> measures, @Nullable Interval period, MeasureEvalType evalType) {
        var plan = new EvaluationPlan(version.define(measures), evalType, options.getSupportingEvidenceMode());
        return reports(measures, plan, () -> period);
    }

    private MeasureReports<M, R> reports(List<M> measures, EvaluationPlan plan, Supplier<Interval> period) {
        var pipeline = new MeasurePipeline(
                new HapiFhirModel(repository.fhirContext()),
                plan,
                version.populationBasisValidator(),
                version.evidenceEncoder());
        return new MeasureReports<>(measures, pipeline, version.reportBuilder(), reportTypeOf(plan.evalType()), period);
    }

    private static MeasureReportType reportTypeOf(MeasureEvalType evalType) {
        return switch (evalType) {
            case PATIENT, SUBJECT -> MeasureReportType.INDIVIDUAL;
            case PATIENTLIST -> MeasureReportType.PATIENTLIST;
            case SUBJECTLIST -> MeasureReportType.SUBJECTLIST;
            case POPULATION -> MeasureReportType.SUMMARY;
        };
    }

    /** Parameters with the same name become a list. */
    private Map<String, Object> cqlParameters(@Nullable IBaseParameters parameters) {
        var values = new HashMap<String, Object>();
        if (parameters == null) {
            return values;
        }
        // Cached because creating a resolver reads the whole FHIR model, which takes tens of milliseconds
        var modelResolver = FhirModelResolverCache.resolverForVersion(
                repository.fhirContext().getVersion().getVersion());
        for (var parameter : version.parameters(parameters)) {
            // TODO: handle Code, CodeableConcept, Quantity, etc
            Object value = parameter.value() instanceof IPrimitiveType<?> primitive
                    ? modelResolver.toSimpleCqlType(primitive)
                    : parameter.value();
            if (!values.containsKey(parameter.name())) {
                values.put(parameter.name(), value);
            } else if (values.get(parameter.name()) instanceof List<?> earlier) {
                if (value != null) {
                    var longer = new ArrayList<Object>(earlier);
                    longer.add(value);
                    values.put(parameter.name(), longer);
                }
            } else {
                var both = new ArrayList<Object>();
                both.add(values.get(parameter.name()));
                both.add(value);
                values.put(parameter.name(), both);
            }
        }
        return values;
    }

    @VisibleForTesting
    void ensureSupplementalDataSearchParameter() {
        var transaction = new BundleBuilder(repository.fhirContext());
        transaction
                .addTransactionCreateEntry(version.supplementalDataSearchParameter())
                .conditional("code=supplemental-data");
        try {
            repository.transaction(transaction.getBundle());
        } catch (NotImplementedOperationException e) {
            logger.warn(
                    "Error creating supplemental data search parameter. This may be due to the server not supporting transactions.",
                    e);
        } catch (PreconditionFailedException e) {
            // More than one SearchParameter with code supplemental-data already exists: it is there, so evaluation
            // can go on. Left as is; which copy to keep is the repository owner's call.
            logger.warn("More than one supplemental data search parameter exists; not creating another.", e);
        }
    }
}
