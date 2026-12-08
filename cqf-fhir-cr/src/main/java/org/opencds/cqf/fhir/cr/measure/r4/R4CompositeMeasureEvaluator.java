package org.opencds.cqf.fhir.cr.measure.r4;

import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupComponent;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportStatus;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.common.ComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.CompositeMeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.CompositeScoreCalculator;
import org.opencds.cqf.fhir.cr.measure.common.CompositeScoreCalculator.WeightedComponent;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.IndividualCompositeScoreCalculator;
import org.opencds.cqf.fhir.cr.measure.common.IndividualCompositeScoreCalculator.ComponentMembership;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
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

    /**
     * Evaluates a composite measure end to end: resolves and evaluates its components, combines their
     * results per the composite scoring method, and assembles a composite summary {@link MeasureReport}
     * carrying the composite score. The weighted (component-based) method combines component summary
     * scores; the individual-based methods (all-or-nothing, opportunity, subject-level linear) combine
     * each subject's per-component membership.
     */
    public MeasureReport evaluate(
            Measure composite,
            MeasureDef compositeDef,
            String subjectId,
            @Nullable ZonedDateTime periodStart,
            @Nullable ZonedDateTime periodEnd,
            Parameters parameters) {

        var scoringMethod = compositeDef.compositeScoring();
        if (scoringMethod == null) {
            throw new InvalidRequestException(
                    "Composite measure has no composite scoring method: %s".formatted(compositeDef.url()));
        }

        var evaluations = evaluateComponents(compositeDef, subjectId, periodStart, periodEnd, parameters);

        return switch (scoringMethod) {
            case WEIGHTED ->
                buildCompositeReport(
                        composite, compositeDef, evaluations, weightedScore(evaluations), Map.of(), subjectId);
            case ALL_OR_NOTHING, OPPORTUNITY, LINEAR ->
                evaluateIndividualBased(composite, compositeDef, evaluations, scoringMethod, subjectId);
        };
    }

    /**
     * Combines per-subject component membership into an individual-based composite score
     * (all-or-nothing, opportunity, or subject-level linear) and assembles the composite report with
     * the corresponding population counts.
     */
    private MeasureReport evaluateIndividualBased(
            Measure composite,
            MeasureDef compositeDef,
            List<ComponentEvaluation> evaluations,
            CompositeMeasureScoring scoringMethod,
            @Nullable String subjectId) {

        var memberships = new ArrayList<ComponentMembership>();
        var initialPopulationUnion = new TreeSet<String>();
        int initialPopulationOpportunities = 0;
        for (ComponentEvaluation evaluation : evaluations) {
            var groupDef = selectGroupDef(
                    evaluation.componentDef(), evaluation.component().groupId());
            var canonical = evaluation.component().canonical();
            memberships.add(new ComponentMembership(
                    requiredPopulationSubjects(groupDef, MeasurePopulationType.DENOMINATOR, canonical),
                    optionalPopulationSubjects(groupDef, MeasurePopulationType.DENOMINATOREXCLUSION),
                    optionalPopulationSubjects(groupDef, MeasurePopulationType.DENOMINATOREXCEPTION),
                    requiredPopulationSubjects(groupDef, MeasurePopulationType.NUMERATOR, canonical),
                    optionalPopulationSubjects(groupDef, MeasurePopulationType.NUMERATOREXCLUSION)));
            var componentIp = optionalPopulationSubjects(groupDef, MeasurePopulationType.INITIALPOPULATION);
            initialPopulationUnion.addAll(componentIp);
            initialPopulationOpportunities += componentIp.size();
        }

        BigDecimal score;
        var populationCounts = new LinkedHashMap<MeasurePopulationType, Integer>();
        switch (scoringMethod) {
            case ALL_OR_NOTHING -> {
                var result = IndividualCompositeScoreCalculator.allOrNothing(memberships);
                score = result.score();
                // Subject basis: counts are numbers of patients.
                populationCounts.put(MeasurePopulationType.INITIALPOPULATION, initialPopulationUnion.size());
                populationCounts.put(MeasurePopulationType.DENOMINATOR, (int) result.denominator());
                populationCounts.put(MeasurePopulationType.DENOMINATOREXCLUSION, (int) result.denominatorExclusion());
                populationCounts.put(MeasurePopulationType.DENOMINATOREXCEPTION, (int) result.denominatorException());
                populationCounts.put(MeasurePopulationType.NUMERATOR, (int) result.numerator());
            }
            case OPPORTUNITY -> {
                var result = IndividualCompositeScoreCalculator.opportunity(memberships);
                score = result.score();
                // Opportunity basis: counts are (subject, component) care opportunities.
                populationCounts.put(MeasurePopulationType.INITIALPOPULATION, initialPopulationOpportunities);
                populationCounts.put(MeasurePopulationType.DENOMINATOR, (int) result.denominator());
                populationCounts.put(MeasurePopulationType.DENOMINATOREXCLUSION, (int) result.denominatorExclusion());
                populationCounts.put(MeasurePopulationType.DENOMINATOREXCEPTION, (int) result.denominatorException());
                populationCounts.put(MeasurePopulationType.NUMERATOR, (int) result.numerator());
            }
            default -> {
                // LINEAR: scored as a continuous-variable measure over per-subject observations.
                var result = IndividualCompositeScoreCalculator.linear(memberships);
                score = result.score();
                populationCounts.put(MeasurePopulationType.INITIALPOPULATION, initialPopulationUnion.size());
                populationCounts.put(MeasurePopulationType.MEASUREPOPULATION, (int) result.measurePopulation());
                populationCounts.put(
                        MeasurePopulationType.MEASUREPOPULATIONEXCLUSION, (int) result.measurePopulationExclusion());
                populationCounts.put(MeasurePopulationType.MEASUREOBSERVATION, (int) result.measureObservation());
            }
        }

        return buildCompositeReport(composite, compositeDef, evaluations, score, populationCounts, subjectId);
    }

    private Set<String> requiredPopulationSubjects(
            @Nullable GroupDef groupDef, MeasurePopulationType type, String componentCanonical) {
        if (groupDef == null) {
            throw new InvalidRequestException(
                    "Composite component %s has no evaluable group".formatted(componentCanonical));
        }
        var populationDef = groupDef.findPopulationByType(type);
        if (populationDef == null) {
            throw new InvalidRequestException(
                    "Composite component %s is missing a %s population; individual-based composites require proportion components"
                            .formatted(componentCanonical, type.toCode()));
        }
        return new TreeSet<>(populationDef.getSubjects());
    }

    private Set<String> optionalPopulationSubjects(@Nullable GroupDef groupDef, MeasurePopulationType type) {
        if (groupDef == null) {
            return Set.of();
        }
        var populationDef = groupDef.findPopulationByType(type);
        return populationDef == null ? Set.of() : new TreeSet<>(populationDef.getSubjects());
    }

    /**
     * Combines the component evaluations into a weighted composite score using
     * {@link CompositeScoreCalculator}. Each component's polarity is taken from the improvement
     * notation of the group that produced its score.
     */
    BigDecimal weightedScore(List<ComponentEvaluation> evaluations) {
        List<WeightedComponent> weightedComponents = new ArrayList<>();
        for (ComponentEvaluation evaluation : evaluations) {
            if (evaluation.score() == null) {
                throw new InvalidRequestException("Composite component produced no score: %s"
                        .formatted(evaluation.component().canonical()));
            }
            var component = evaluation.component();
            var groupDef = selectGroupDef(evaluation.componentDef(), component.groupId());
            weightedComponents.add(new WeightedComponent(
                    evaluation.score(),
                    component.scoreRangeLow() != null ? BigDecimal.valueOf(component.scoreRangeLow()) : null,
                    component.scoreRangeHigh() != null ? BigDecimal.valueOf(component.scoreRangeHigh()) : null,
                    BigDecimal.valueOf(component.weight()),
                    groupDef == null || groupDef.isIncreaseImprovementNotation()));
        }
        return CompositeScoreCalculator.weighted(weightedComponents);
    }

    private MeasureReport buildCompositeReport(
            Measure composite,
            MeasureDef compositeDef,
            List<ComponentEvaluation> evaluations,
            BigDecimal score,
            Map<MeasurePopulationType, Integer> populationCounts,
            @Nullable String subjectId) {

        var report = new MeasureReport();
        report.setStatus(MeasureReportStatus.COMPLETE);
        report.setType(MeasureReport.MeasureReportType.SUMMARY);
        if (subjectId != null && !subjectId.isBlank()) {
            report.setSubject(new Reference(subjectId));
        }
        // Reuse the measurement period already resolved on the component reports.
        evaluations.stream()
                .map(ComponentEvaluation::report)
                .filter(MeasureReport::hasPeriod)
                .findFirst()
                .ifPresent(componentReport -> report.setPeriod(componentReport.getPeriod()));
        report.setMeasure(measureUrl(composite));
        report.setDate(new Date());
        if (composite.hasImprovementNotation()) {
            report.setImprovementNotation(composite.getImprovementNotation());
        }

        var reportGroup = report.addGroup();
        if (!compositeDef.groups().isEmpty() && compositeDef.groups().get(0).id() != null) {
            reportGroup.setId(compositeDef.groups().get(0).id());
        }
        populationCounts.forEach((type, count) -> reportGroup
                .addPopulation()
                .setCode(new CodeableConcept()
                        .addCoding(new Coding()
                                .setSystem(MeasureConstants.URL_CODESYSTEM_MEASURE_POPULATION)
                                .setCode(type.toCode())
                                .setDisplay(type.getDisplay())))
                .setCount(count));
        // A null score means no effective denominator (as for any other measure): report no score.
        if (score != null) {
            reportGroup.setMeasureScore(new Quantity().setValue(score));
        }

        // Attach each component's report for traceability, and reference it as an evaluated resource.
        int index = 0;
        for (ComponentEvaluation evaluation : evaluations) {
            var componentReport = evaluation.report();
            if (componentReport.getIdElement() == null
                    || !componentReport.getIdElement().hasIdPart()) {
                componentReport.setId("component-" + index);
            }
            report.addContained(componentReport);
            report.addEvaluatedResource(
                    new Reference("#" + componentReport.getIdElement().getIdPart()));
            index++;
        }

        return report;
    }

    @Nullable
    private GroupDef selectGroupDef(MeasureDef componentDef, @Nullable String groupId) {
        if (componentDef.groups().isEmpty()) {
            return null;
        }
        if (groupId == null || groupId.isBlank()) {
            return componentDef.groups().get(0);
        }
        return componentDef.groups().stream()
                .filter(g -> groupId.equals(g.id()))
                .findFirst()
                .orElse(componentDef.groups().get(0));
    }

    private static String measureUrl(Measure composite) {
        if (composite.hasUrl() && !composite.getUrl().contains("|") && composite.hasVersion()) {
            return composite.getUrl() + "|" + composite.getVersion();
        }
        return composite.getUrl();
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
