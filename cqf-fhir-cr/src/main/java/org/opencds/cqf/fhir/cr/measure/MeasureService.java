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
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.EngineFactoryProvider;
import org.opencds.cqf.fhir.cql.RepositoryEngineFactoryProvider;
import org.opencds.cqf.fhir.cr.measure.core.EvaluationPlan;
import org.opencds.cqf.fhir.cr.measure.core.EvaluationPlan.PlannedMeasure;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.MeasureRequests;
import org.opencds.cqf.fhir.cr.measure.core.MeasureSessions;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasurePipeline;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluates measures. It connects the operations of a server to the pipeline, and is the same for every
 * FHIR version and any number of measures and subjects:
 * <pre>
 * operation provider ─ {@link MeasureRequest} ─> MeasureService ─> {@link MeasureRun} ─> {@link MeasurePipeline}
 * </pre>
 * Whatever depends on the FHIR version comes from its {@link MeasureVersion}. A single measure or report
 * is the first of a batch.
 * <p>
 * {@link #evaluate} does everything for a request. A caller that has an engine of its own, or divides
 * the subjects between processes, takes the same steps with {@link #plan} and {@link #open}.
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
        this.options = Objects.requireNonNull(options, "options");
        this.engines = engines;
    }

    /**
     * @return for individual reports, one for each subject and measure, in that order, and otherwise one
     *     for each measure
     */
    public List<ScoredReport<R>> evaluate(MeasureRequest request) {
        var run = prepare(request);
        var reports = run.reports(subjectsOf(request));
        reports.forEach(report -> version.complete(report.report(), request));
        return reports;
    }

    /** The first report, or one that is about nobody if there are no subjects. */
    public ScoredReport<R> evaluateFirst(MeasureRequest request) {
        var run = prepare(request);
        var report = run.first(subjectsOf(request));
        version.complete(report.report(), request);
        return report;
    }

    /** Finds the measures and all that they need, for any subjects. */
    private MeasureRun<M, R> prepare(MeasureRequest request) {
        if (options.isEnsureSearchParameters()) {
            ensureSupplementalDataSearchParameter();
        }
        var measures = version.read(request.measures(), repository);
        var evalType = version.evalType(request.reportType(), request.members());
        var plan = plan(measures, request.period(), request.parameters(), evalType);
        var engine = engines.engineFactory(repository, options.getEvaluationSettings(), null)
                .engineFor(null);
        logger.debug("Evaluating {} measures", measures.size());
        return open(measures, plan, engine);
    }

    private List<String> subjectsOf(MeasureRequest request) {
        var subjects = version.subjectProvider(options.getSubjectProviderOptions())
                .getSubjects(repository, request.members())
                .toList();
        logger.debug("Evaluating {} subjects", subjects.size());
        return subjects;
    }

    /**
     * Finds the measures' libraries, and says what to evaluate for each subject.
     *
     * @param period null for the default of the CQL
     * @param evalType the kind of report
     */
    public EvaluationPlan plan(
            List<M> measures,
            @Nullable Interval period,
            @Nullable IBaseParameters parameters,
            MeasureEvalType evalType) {
        if (measures.isEmpty()) {
            throw new InvalidRequestException("At least one Measure is required");
        }
        // Before the libraries are looked up, so that an invalid measure is reported as such
        var definitions = version.define(measures);
        var planned = new ArrayList<PlannedMeasure>();
        for (int i = 0; i < measures.size(); i++) {
            planned.add(new PlannedMeasure(definitions.get(i), version.libraryName(measures.get(i), repository)));
        }
        return MeasureSessions.plan(
                planned, period, (Serializable) parameters, evalType, options.getSupportingEvidenceMode());
    }

    /**
     * Prepares a plan on an engine, for any number of subjects.
     *
     * @param measures those that the plan was made from
     * @param plan from a service like this one, which can be in another process
     */
    public MeasureRun<M, R> open(List<M> measures, EvaluationPlan plan, CqlEngine engine) {
        var parameters = cqlParameters((IBaseParameters) plan.parameters());
        var session = MeasureRequests.checked(() -> MeasureSessions.open(plan, engine, version.model(), parameters));
        return new MeasureRun<>(measures, plan, version, session, cql -> {});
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
