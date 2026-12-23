package org.opencds.cqf.fhir.cr.measure.common;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.opencds.cqf.fhir.cr.measure.r4.R4MeasureScoringTypePopulations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This class implements the core Measure evaluation logic that's defined in the
 * Quality Measure
 * implementation guide and HQMF specifications. There are a number of
 * model-independent concepts
 * such as "groups", "populations", and "stratifiers" that can be used across a
 * number of different
 * data models including FHIR, QDM, and QICore. To the extent feasible, this
 * class is intended to be
 * model-independent so that it can be used in any Java-based implementation of
 * Quality Measure
 * evaluation.
 *
 * @see <a href=
 *      "http://hl7.org/fhir/us/cqfmeasures/introduction.html">http://hl7.org/fhir/us/cqfmeasures/introduction.html</a>
 * @see <a href=
 *      "http://www.hl7.org/implement/standards/product_brief.cfm?product_id=97">http://www.hl7.org/implement/standards/product_brief.cfm?product_id=97</a>
 */
@SuppressWarnings({"squid:S1135", "squid:S3776"})
public class MeasureEvaluator {
    private static final Logger logger = LoggerFactory.getLogger(MeasureEvaluator.class);

    private final PopulationBasisValidator populationBasisValidator;

    public MeasureEvaluator(PopulationBasisValidator populationBasisValidator) {
        this.populationBasisValidator = populationBasisValidator;
    }

    public MeasureDef evaluate(
            MeasureDef measureDef,
            MeasureEvalType measureEvalType,
            String subjectType,
            String subjectId,
            CqlEvaluationResult evaluationResult,
            boolean applyScoring) {
        Objects.requireNonNull(measureDef, "measureDef is a required argument");
        Objects.requireNonNull(subjectId, "subjectIds is a required argument");

        return switch (measureEvalType) {
            case PATIENT, SUBJECT ->
                this.evaluateSubject(
                        measureDef,
                        subjectType,
                        subjectId,
                        MeasureReportType.INDIVIDUAL,
                        evaluationResult,
                        applyScoring);
            case SUBJECTLIST ->
                this.evaluateSubject(
                        measureDef,
                        subjectType,
                        subjectId,
                        MeasureReportType.SUBJECTLIST,
                        evaluationResult,
                        applyScoring);
            case PATIENTLIST ->
                // DSTU3 Only
                this.evaluateSubject(
                        measureDef,
                        subjectType,
                        subjectId,
                        MeasureReportType.PATIENTLIST,
                        evaluationResult,
                        applyScoring);
            case POPULATION ->
                this.evaluateSubject(
                        measureDef, subjectType, subjectId, MeasureReportType.SUMMARY, evaluationResult, applyScoring);
        };
    }

    protected MeasureDef evaluateSubject(
            MeasureDef measureDef,
            String subjectType,
            String subjectId,
            MeasureReportType reportType,
            CqlEvaluationResult evaluationResult,
            boolean applyScoring) {
        evaluateSdes(subjectId, measureDef.sdes(), evaluationResult);
        for (GroupDef groupDef : measureDef.groups()) {
            evaluateGroup(measureDef, groupDef, subjectType, subjectId, reportType, evaluationResult, applyScoring);
        }
        return measureDef;
    }

    @SuppressWarnings("unchecked")
    protected Iterable<Object> evaluateSupportingCriteria(CqlExpressionValue expressionResult) {

        // Case 1 — true null
        if (expressionResult == null || expressionResult.raw() == null) {
            return null; // need to preserve result
        }

        Object value = expressionResult.raw();

        // Case 2 — list
        if (value instanceof Iterable<?>) {
            return (Iterable<Object>) value; // may be empty or not
        }

        // Case 3 — scalar
        return List.of(value);
    }

    /** Records the subject's classified items, and the resources CQL used to find them, on each population. */
    private static void applyMembership(
            SubjectMembership membership,
            String subjectId,
            CqlEvaluationResult evaluationResult,
            PopulationDef... populations) {
        for (PopulationDef population : populations) {
            if (population == null) {
                continue;
            }
            var result = evaluationResult.get(population.expression());
            if (result != null) {
                population.getEvaluatedResources().addAll(result.evaluatedResources());
            }
            var items = membership.itemsIn(population);
            if (items != null) {
                population.getSubjectResources().put(subjectId, items);
            }
        }
    }

    /** Records the results of an observation function, which are stored under a generated name. */
    private static void addObservations(
            String subjectId, PopulationDef observation, CqlEvaluationResult evaluationResult, String expression) {
        var result = evaluationResult.get(expression);
        if (result == null) {
            return;
        }
        observation.getEvaluatedResources().addAll(result.evaluatedResources());
        for (Object value : result.asIterable()) {
            observation.addResource(subjectId, result.expressionName(), value);
        }
    }

    /**
     * This method will identify the PopulationDef MeasureObservation linked to the InclusionDef population by PopulationDef.id
     * If this method returns null, it is because MeasureObservation is not defined, or was incorrectly defined.
     * One example is MeasureObservation with criteriaDef value, that does not link to the correct PopulationDef (Numerator or Denominator)
     * @param groupDef the MeasureDef GroupDef object
     * @param populationType MeasurePopulationType like MeasureObservation
     * @param inclusionDef The PopulationDef linked to the criteriaReference
     * @return populationDef
     */
    @Nullable
    private PopulationDef getPopulationDefByCriteriaRef(
            GroupDef groupDef, MeasurePopulationType populationType, PopulationDef inclusionDef) {
        return groupDef.getPopulationDefs(populationType).stream()
                .filter(x -> {
                    if (x.getCriteriaReference() == null) {
                        throw new InvalidRequestException("Criteria reference is null on PopulationDef");
                    }
                    return x.getCriteriaReference().equals(inclusionDef.id());
                })
                .findFirst()
                .orElse(null);
    }

    /**
     * Check that Ratio Continuous Variable Measure has required definitions to proceed
     * @param groupDef GroupDef object of MeasureDef
     */
    protected void validateRatioContinuousVariable(GroupDef groupDef) {
        // must have 2 MeasureObservations defined
        if (!groupDef.getPopulationDefs(MEASUREOBSERVATION).isEmpty()
                && groupDef.getPopulationDefs(MEASUREOBSERVATION).size() != 2) {
            throw new InvalidRequestException(
                    "Ratio Continuous Variable requires 2 Measure Observations defined, you have: %s"
                            .formatted(groupDef.getPopulationDefs(MEASUREOBSERVATION)
                                    .size()));
        }
    }

    protected void evaluateProportion(
            GroupDef groupDef,
            String subjectType,
            String subjectId,
            MeasureReportType reportType,
            CqlEvaluationResult evaluationResult,
            boolean applyScoring) {
        // check populations
        R4MeasureScoringTypePopulations.validateScoringTypePopulations(
                groupDef.populations().stream().map(PopulationDef::type).toList(), groupDef.measureScoring());

        PopulationDef initialPopulation = groupDef.getSingle(INITIALPOPULATION);
        PopulationDef numerator = groupDef.getSingle(NUMERATOR);
        PopulationDef denominator = groupDef.getSingle(DENOMINATOR);
        PopulationDef denominatorExclusion = groupDef.getSingle(DENOMINATOREXCLUSION);
        PopulationDef denominatorException = groupDef.getSingle(DENOMINATOREXCEPTION);
        PopulationDef numeratorExclusion = groupDef.getSingle(NUMERATOREXCLUSION);
        PopulationDef dateOfCompliance = groupDef.getSingle(DATEOFCOMPLIANCE);
        // Ratio Continuous Variable ONLY

        PopulationDef observationNum = getPopulationDefByCriteriaRef(groupDef, MEASUREOBSERVATION, numerator);
        PopulationDef observationDen = getPopulationDefByCriteriaRef(groupDef, MEASUREOBSERVATION, denominator);
        validateRatioContinuousVariable(groupDef);
        applyMembership(
                SubjectMembership.classify(groupDef, subjectType, evaluationResult, applyScoring),
                subjectId,
                evaluationResult,
                initialPopulation,
                denominator,
                numerator,
                denominatorExclusion,
                denominatorException,
                numeratorExclusion);
        if (reportType.equals(MeasureReportType.INDIVIDUAL) && dateOfCompliance != null) {
            var doc = evaluateDateOfCompliance(dateOfCompliance, evaluationResult);
            dateOfCompliance.addResource(subjectId, null, doc);
        }
        for (PopulationDef p : groupDef.populations()) {
            populateSupportingEvidence(p, reportType, evaluationResult, subjectId);
        }
        // Ratio Cont Variable Scoring
        if (observationNum != null && observationDen != null) {
            // Num alignment
            var expressionNameNum = getCriteriaExpressionName(observationNum);
            // populate Measure observation function results
            addObservations(subjectId, observationNum, evaluationResult, expressionNameNum);
            // Align to Numerator
            retainObservationResourcesInPopulation(subjectId, numerator, observationNum);
            retainObservationSubjectResourcesInPopulation(subjectId, numerator, observationNum);
            // remove Numerator Exclusions
            if (numeratorExclusion != null) {
                removeObservationSubjectResourcesInPopulation(subjectId, numeratorExclusion, observationNum);
                MeasureObservationHandler.removeObservationResourcesInPopulation(
                        subjectId, numeratorExclusion, observationNum);
            }
            // Den alignment
            var expressionNameDen = getCriteriaExpressionName(observationDen);
            // populate Measure observation function results
            addObservations(subjectId, observationDen, evaluationResult, expressionNameDen);
            // align to Denominator Results
            retainObservationResourcesInPopulation(subjectId, denominator, observationDen);
            retainObservationSubjectResourcesInPopulation(subjectId, denominator, observationDen);
            // remove Denominator Exclusions
            if (denominatorExclusion != null) {
                removeObservationSubjectResourcesInPopulation(subjectId, denominatorExclusion, observationDen);
                MeasureObservationHandler.removeObservationResourcesInPopulation(
                        subjectId, denominatorExclusion, observationDen);
            }
        }
    }

    protected void populateSupportingEvidence(
            PopulationDef populationDef,
            MeasureReportType reportType,
            CqlEvaluationResult evaluationResult,
            String subjectId) {
        // only enabled for subject level reports
        if (reportType == MeasureReportType.INDIVIDUAL
                && !(populationDef.getSupportingEvidenceDefs() == null
                        || populationDef.getSupportingEvidenceDefs().isEmpty())) {
            var extDef = populationDef.getSupportingEvidenceDefs();
            for (SupportingEvidenceDef e : extDef) {
                var result = evaluationResult.get(e.getExpression());
                if (result == null) {
                    throw new InvalidRequestException(
                            "Supporting Evidence defined expression: '%s', is not found in Evaluation Results"
                                    .formatted(e.getExpression()));
                }
                var object = evaluateSupportingCriteria(result);
                e.addResource(subjectId, object);
            }
        }
    }

    protected String getCriteriaExpressionName(PopulationDef populationDef) {
        return populationDef.getCriteriaReference() + "-" + populationDef.expression();
    }

    protected void evaluateContinuousVariable(
            GroupDef groupDef,
            String subjectType,
            String subjectId,
            CqlEvaluationResult evaluationResult,
            boolean applyScoring,
            MeasureReportType reportType) {
        PopulationDef initialPopulation = groupDef.getSingle(INITIALPOPULATION);
        PopulationDef measurePopulation = groupDef.getSingle(MEASUREPOPULATION);
        PopulationDef measurePopulationExclusion = groupDef.getSingle(MEASUREPOPULATIONEXCLUSION);
        PopulationDef measurePopulationObservation = groupDef.getSingle(MEASUREOBSERVATION);
        // Validate Required Populations are Present
        R4MeasureScoringTypePopulations.validateScoringTypePopulations(
                groupDef.populations().stream().map(PopulationDef::type).toList(), MeasureScoring.CONTINUOUSVARIABLE);

        applyMembership(
                SubjectMembership.classify(groupDef, subjectType, evaluationResult, applyScoring),
                subjectId,
                evaluationResult,
                initialPopulation,
                measurePopulation,
                measurePopulationExclusion);
        if (measurePopulationObservation != null) {
            // only Measure Population resources need to be removed
            var expressionName = measurePopulationObservation.getCriteriaReference() + "-"
                    + measurePopulationObservation.expression();
            // assumes only one population
            addObservations(subjectId, measurePopulationObservation, evaluationResult, expressionName);
            if (applyScoring && measurePopulation != null) {
                // only measureObservations that intersect with measureObservation should be retained
                retainObservationResourcesInPopulation(subjectId, measurePopulation, measurePopulationObservation);
                retainObservationSubjectResourcesInPopulation(
                        subjectId, measurePopulation, measurePopulationObservation);
                // measure observations also need to make sure they remove measure-population-exclusions
                if (measurePopulationExclusion != null) {

                    MeasureObservationHandler.removeObservationResourcesInPopulation(
                            subjectId, measurePopulationExclusion, measurePopulationObservation);
                    removeObservationSubjectResourcesInPopulation(
                            subjectId, measurePopulationExclusion, measurePopulationObservation);
                }
            }
        }
        for (PopulationDef p : groupDef.populations()) {
            populateSupportingEvidence(p, reportType, evaluationResult, subjectId);
        }
    }

    /**
     * Drops the subject's observations when any of their inputs is not in the population, and drops
     * the subject when that leaves no observations or the subject is not in the population.
     */
    private static void retainObservationSubjectResourcesInPopulation(
            String subjectId, PopulationDef population, PopulationDef observation) {

        final Set<CqlExpressionValue> observations =
                observation.getSubjectResources().get(subjectId);
        if (observations == null) {
            return;
        }

        final Set<CqlExpressionValue> populationValues = population.getResourcesForSubject(subjectId);
        if (!populationValues.isEmpty()) {
            observations.removeIf(obs -> obs != null
                    && obs.observationInputs().stream().anyMatch(input -> !populationValues.contains(input)));
        }

        if (populationValues.isEmpty() || observations.isEmpty()) {
            observation.getSubjectResources().remove(subjectId);
        }
    }

    protected void retainObservationResourcesInPopulation(
            String subjectId,
            //        MeasurePopulationType.MEASUREPOPULATION
            PopulationDef measurePopulationDef,
            //        MeasurePopulationType.MEASUREOBSERVATION
            PopulationDef measureObservationDef) {
        if (measurePopulationDef == null) {
            return;
        }
        // Each observation wrapper holds an ObservationAccumulator (or raw Map) of input -> value.
        // Copy first since we mutate the underlying set while iterating.
        final var observationResources =
                new HashSetForCqlExpressionValues(measureObservationDef.getResourcesForSubject(subjectId));
        final var measurePopulationResourcesForSubject = measurePopulationDef.getResourcesForSubject(subjectId);
        for (CqlExpressionValue populationResource : observationResources) {
            if (populationResource == null) {
                continue;
            }
            // Remove the whole accumulator if any of its input resources is absent from the measure
            // population (HashSetForCqlExpressionValues.contains unwraps + FHIR-identity-compares).
            boolean anyInputMissing = populationResource.observationInputs().stream()
                    .anyMatch(input -> !measurePopulationResourcesForSubject.contains(input));
            if (anyInputMissing) {
                measureObservationDef.getResourcesForSubject(subjectId).remove(populationResource);
            }
        }
    }

    /**
     * Drops the subject's observations when any of their inputs is in the exclusion, and drops the
     * subject when that leaves no observations.
     */
    private static void removeObservationSubjectResourcesInPopulation(
            String subjectId, PopulationDef exclusion, PopulationDef observation) {

        final Set<CqlExpressionValue> observations =
                observation.getSubjectResources().get(subjectId);
        final Set<CqlExpressionValue> excluded = exclusion.getResourcesForSubject(subjectId);
        if (observations == null || observations.isEmpty() || excluded.isEmpty()) {
            return;
        }

        observations.removeIf(
                obs -> obs != null && obs.observationInputs().stream().anyMatch(excluded::contains));

        if (observations.isEmpty()) {
            observation.getSubjectResources().remove(subjectId);
        }
    }

    protected void evaluateCohort(
            GroupDef groupDef,
            String subjectType,
            String subjectId,
            CqlEvaluationResult evaluationResult,
            MeasureReportType reportType) {
        PopulationDef initialPopulation = groupDef.getSingle(INITIALPOPULATION);
        // Validate Required Populations are Present
        R4MeasureScoringTypePopulations.validateScoringTypePopulations(
                groupDef.populations().stream().map(PopulationDef::type).toList(), MeasureScoring.COHORT);
        applyMembership(
                SubjectMembership.classify(groupDef, subjectType, evaluationResult, false),
                subjectId,
                evaluationResult,
                initialPopulation);

        // supporting evidence
        for (PopulationDef p : groupDef.populations()) {
            populateSupportingEvidence(p, reportType, evaluationResult, subjectId);
        }
    }

    protected void evaluateGroup(
            MeasureDef measureDef,
            GroupDef groupDef,
            String subjectType,
            String subjectId,
            MeasureReportType reportType,
            CqlEvaluationResult evaluationResult,
            boolean applyScoring) {

        populationBasisValidator.validateGroupPopulations(measureDef, groupDef, evaluationResult);
        populationBasisValidator.validateStratifiers(measureDef, groupDef, evaluationResult);

        evaluateStratifiers(subjectId, groupDef.stratifiers(), evaluationResult, groupDef);

        var scoring = groupDef.measureScoring();
        switch (scoring) {
            case PROPORTION, RATIO:
                evaluateProportion(groupDef, subjectType, subjectId, reportType, evaluationResult, applyScoring);
                break;
            case CONTINUOUSVARIABLE:
                evaluateContinuousVariable(
                        groupDef, subjectType, subjectId, evaluationResult, applyScoring, reportType);
                break;
            case COHORT:
                evaluateCohort(groupDef, subjectType, subjectId, evaluationResult, reportType);
                break;
        }
    }

    protected Object evaluateDateOfCompliance(PopulationDef populationDef, CqlEvaluationResult evaluationResult) {
        return evaluationResult.get(populationDef.expression()).raw();
    }

    protected void evaluateSdes(String subjectId, List<SdeDef> sdes, CqlEvaluationResult evaluationResult) {
        for (SdeDef sde : sdes) {
            var expressionResult = evaluationResult.get(sde.expression());
            if (expressionResult == null) {
                throw new ExpressionResultNotFoundException("SDE", sde.expression());
            }
            Object result = expressionResult.raw();
            // TODO: This is a hack-around for an cql engine bug. Need to investigate.
            if ((result instanceof List<?> list) && (list.size() == 1) && list.get(0) == null) {
                result = null;
            }

            sde.putResult(subjectId, sde.expression(), result, expressionResult.evaluatedResources());
        }
    }

    protected void evaluateStratifiers(
            String subjectId,
            List<StratifierDef> stratifierDefs,
            CqlEvaluationResult evaluationResult,
            GroupDef groupDef) {
        for (StratifierDef stratifierDef : stratifierDefs) {

            evaluateStratifier(subjectId, evaluationResult, stratifierDef, groupDef);
        }
    }

    private void evaluateStratifier(
            String subjectId, CqlEvaluationResult evaluationResult, StratifierDef stratifierDef, GroupDef groupDef) {
        if (stratifierDef.isCriteriaStratifier()) {
            addCriteriaStratifierResult(subjectId, evaluationResult, stratifierDef);
        } else {
            addValueOrNonSubjectValueStratifierResult(
                    stratifierDef.components(), evaluationResult, subjectId, groupDef);
        }
    }

    /**
     * Modified by Claude: Changed visibility from private to package-private for testability.
     * Replaced Optional.ofNullable() pattern with explicit null checks and added logger.warn()
     * for better observability when stratifier component expressions return null.
     */
    void addValueOrNonSubjectValueStratifierResult(
            List<StratifierComponentDef> components,
            CqlEvaluationResult evaluationResult,
            String subjectId,
            GroupDef groupDef) {

        for (StratifierComponentDef component : components) {
            if (groupDef.isBooleanBasis()) {
                handleBooleanBasisComponent(component, evaluationResult, subjectId);
            } else {
                handleNonBooleanBasisComponent(component, evaluationResult, subjectId, groupDef);
            }
        }
    }

    private void handleBooleanBasisComponent(
            StratifierComponentDef component, CqlEvaluationResult evaluationResult, String subjectId) {

        var expressionResult = evaluationResult.get(component.expression());

        if (expressionResult == null || expressionResult.raw() == null) {
            logger.warn(
                    "Stratifier component expression '{}' returned null result for subject '{}'",
                    component.expression(),
                    subjectId);
            return; // short-circuit
        }

        component.putResult(subjectId, expressionResult);
    }

    private void handleNonBooleanBasisComponent(
            StratifierComponentDef component,
            CqlEvaluationResult evaluationResult,
            String subjectId,
            GroupDef groupDef) {

        // First: look for function results on INITIALPOPULATION
        for (PopulationDef popDef : groupDef.populations()) {
            if (popDef.type() != MeasurePopulationType.INITIALPOPULATION) {
                continue;
            }

            var expressionResult = evaluationResult.get(popDef.id() + "-" + component.expression());

            if (expressionResult != null && expressionResult.raw() != null) {
                component.putResult(subjectId, expressionResult);
                return; // short-circuit once function result is found
            }
        }

        // Fallback: scalar (non-function) expression
        var fallbackResult = evaluationResult.get(component.expression());
        if (fallbackResult == null || fallbackResult.raw() == null) {
            logger.warn(
                    "Stratifier component expression '{}' returned null result for subject '{}' (fallback)",
                    component.expression(),
                    subjectId);
            // Record an explicit null-valued result rather than dropping the subject. Skipping here
            // removed the subject from this component entirely; when every component was null for
            // every subject, buildSubjectResultsTable produced no rows and the stratifier collapsed
            // to zero strata (the reported empty "stratifier": [ { "id": "..." } ]). A null result
            // instead groups the subject into a "null" stratum, matching how a null-returning
            // function component already behaves.
            component.putResult(subjectId, component.expression(), null, Set.of());
            return; // short-circuit
        }

        component.putResult(subjectId, fallbackResult);
    }

    /**
     * Modified by Claude: Changed visibility from private to package-private for testability.
     * Replaced Optional.ofNullable() pattern with explicit null checks and added logger.warn()
     * for better observability when stratifier expressions return null.
     */
    void addCriteriaStratifierResult(
            String subjectId, CqlEvaluationResult evaluationResult, StratifierDef stratifierDef) {

        var expressionResult = evaluationResult.get(stratifierDef.expression());

        if (expressionResult == null || expressionResult.raw() == null) {
            logger.warn(
                    "Stratifier expression '{}' returned null result for subject '{}'",
                    stratifierDef.expression(),
                    subjectId);
            return;
        }

        stratifierDef.putResult(subjectId, expressionResult);
    }
}
