package org.opencds.cqf.fhir.cr.measure.r4;

import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupComponent;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.ComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureServiceUtils;

/**
 * Orchestrates evaluation of a composite measure's components (Phase 2 of composite support).
 *
 * <p>Given a composite {@link MeasureDef} (produced by {@link R4MeasureDefBuilder}), this resolves
 * each referenced component measure, evaluates every distinct component over the composite's
 * subjects in a single engine pass (reusing {@link R4MeasureProcessor}'s multi-measure machinery),
 * and pairs each component with its summary score.
 *
 * <p>This stage only produces the per-component {@link ComponentEvaluation}s; combining them into a
 * single composite score (weighted, all-or-nothing, opportunity, linear) is a later phase. A
 * composite measure still has no primary library of its own, so it is never evaluated through the
 * normal CQL path; its score is derived entirely from these component results.
 */
public class R4CompositeMeasureEvaluator {

    private final IRepository repository;
    private final MeasureEvaluationOptions evaluationOptions;
    private final R4MeasureProcessor processor;
    private final R4MeasureServiceUtils measureServiceUtils;
    private final R4RepositorySubjectProvider subjectProvider;

    public R4CompositeMeasureEvaluator(IRepository repository, MeasureEvaluationOptions evaluationOptions) {
        this.repository = repository;
        this.evaluationOptions = evaluationOptions;
        this.processor = new R4MeasureProcessor(repository, evaluationOptions);
        this.measureServiceUtils = new R4MeasureServiceUtils(repository);
        this.subjectProvider = new R4RepositorySubjectProvider(evaluationOptions.getSubjectProviderOptions());
    }

    /**
     * Resolves and evaluates every component of the given composite over the subjects identified by
     * {@code subjectId}, returning one {@link ComponentEvaluation} per component declaration (in
     * declaration order). A component measure referenced more than once (for example, selecting
     * different groups by {@code cqm-groupId}) is only evaluated once; each declaration then reads
     * its own group from that single evaluation.
     */
    public List<ComponentEvaluation> evaluateComponents(
            MeasureDef compositeDef,
            String subjectId,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters) {

        if (!compositeDef.isComposite()) {
            throw new InvalidRequestException("Measure is not a composite measure: %s".formatted(compositeDef.url()));
        }
        if (compositeDef.components().isEmpty()) {
            throw new InvalidRequestException("Composite measure has no components: %s".formatted(compositeDef.url()));
        }

        // Resolve the distinct component measures (preserving declaration order).
        var measuresByCanonical = new LinkedHashMap<String, Measure>();
        for (ComponentDef component : compositeDef.components()) {
            measuresByCanonical.computeIfAbsent(component.canonical(), this::resolveComponentMeasure);
        }
        var componentMeasures = new ArrayList<>(measuresByCanonical.values());

        var subjects = subjectProvider.getSubjects(repository, subjectId).toList();

        // Evaluate all component measures in a single engine pass, then build a summary report for each.
        var context = Engines.forRepository(repository, evaluationOptions.getEvaluationSettings(), null);
        var cqlResults = processor.evaluateMultiMeasuresWithCqlEngine(
                subjects, componentMeasures, periodStart, periodEnd, parameters, context);

        var capturedByCanonical = new LinkedHashMap<String, MeasureDefAndR4MeasureReport>();
        for (Map.Entry<String, Measure> entry : measuresByCanonical.entrySet()) {
            var captured = processor.evaluateMeasureCaptureDef(
                    entry.getValue(),
                    periodStart,
                    periodEnd,
                    MeasureEvalType.POPULATION.toCode(),
                    subjects,
                    MeasureEvalType.POPULATION,
                    context,
                    cqlResults);
            capturedByCanonical.put(entry.getKey(), captured);
        }

        var evaluations = new ArrayList<ComponentEvaluation>();
        for (ComponentDef component : compositeDef.components()) {
            var captured = capturedByCanonical.get(component.canonical());
            var report = captured.measureReport();
            var group = selectGroup(report, component.groupId(), compositeDef.url(), component.canonical());
            BigDecimal score = group != null && group.hasMeasureScore()
                    ? group.getMeasureScore().getValue()
                    : null;
            evaluations.add(new ComponentEvaluation(component, captured.measureDef(), report, score));
        }
        return evaluations;
    }

    private Measure resolveComponentMeasure(String canonical) {
        Measure measure;
        try {
            measure = measureServiceUtils.resolveByUrl(canonical);
        } catch (Exception e) {
            throw new InvalidRequestException(
                    "Unable to resolve composite component measure: %s".formatted(canonical), e);
        }
        if (measure == null) {
            throw new InvalidRequestException("Unable to resolve composite component measure: %s".formatted(canonical));
        }
        return measure;
    }

    /**
     * Selects the component report group identified by {@code groupId}, or the first group when no
     * group id is specified. Throws when a specified group id does not match any group in the
     * component report.
     */
    @Nullable
    private MeasureReportGroupComponent selectGroup(
            MeasureReport report, @Nullable String groupId, String compositeUrl, String componentCanonical) {
        if (groupId == null || groupId.isBlank()) {
            return report.getGroup().isEmpty() ? null : report.getGroupFirstRep();
        }
        return report.getGroup().stream()
                .filter(g -> groupId.equals(g.getId()))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException(
                        "Composite %s references group '%s' of component %s, which has no such group"
                                .formatted(compositeUrl, groupId, componentCanonical)));
    }
}
