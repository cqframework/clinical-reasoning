package org.opencds.cqf.fhir.cr.measure.pipeline;

import ca.uhn.fhir.context.FhirContext;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvaluator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureMultiSubjectEvaluator;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MembershipRules;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.StratumPopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.StratumValueDef;
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumPopulationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratumValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns one member's CQL results for a measure into rows. The results are first evaluated into a
 * {@link MeasureDef} of the member's own, which is discarded once the rows have been read from it.
 */
final class SubjectEvaluator {
    private static final Logger logger = LoggerFactory.getLogger(SubjectEvaluator.class);

    private final FhirContext fhirContext;
    private final MeasureEvaluator evaluator;
    private final MembershipRules rules;

    SubjectEvaluator(FhirContext fhirContext, PopulationBasisValidator validator, MembershipRules rules) {
        this.fhirContext = fhirContext;
        this.evaluator = new MeasureEvaluator(validator);
        this.rules = rules;
    }

    /** @param memberDef made for this member; it can already hold errors from evaluating the CQL */
    MeasureResult evaluate(MeasureDef memberDef, String subjectId, CqlEvaluationResult results) {
        int separator = subjectId.indexOf('/');
        var type = subjectId.substring(0, separator);
        var id = subjectId.substring(separator + 1);
        try {
            evaluator.evaluate(memberDef, MeasureEvalType.POPULATION, type, id, results, rules);
        } catch (Exception e) {
            // What was evaluated before the failure still counts
            var error = "Exception for subjectId: %s, Message: %s".formatted(subjectId, e.getMessage());
            memberDef.addError(error);
            logger.error(error, e);
        }
        MeasureMultiSubjectEvaluator.postEvaluationMultiSubject(fhirContext, memberDef);

        return new MeasureResult(
                memberDef.groups().stream()
                        .map(group -> groupResult(group, type, id, results))
                        .toList(),
                sdeRows(memberDef),
                List.copyOf(memberDef.errors()));
    }

    private GroupResult groupResult(GroupDef group, String subjectType, String id, CqlEvaluationResult results) {
        return new GroupResult(
                itemRows(group, subjectType, id, results),
                observationRows(group),
                group.stratifiers().stream()
                        .map(stratifier -> stratifierResult(group, stratifier))
                        .toList());
    }

    private List<ItemRow> itemRows(GroupDef group, String subjectType, String id, CqlEvaluationResult results) {
        SubjectMembership membership;
        try {
            membership = SubjectMembership.classify(group, subjectType, results, rules);
        } catch (RuntimeException e) {
            // The evaluator failed on the same criteria, so the error is already recorded
            return List.of();
        }
        var rows = new ArrayList<ItemRow>();
        for (var item : membership.items()) {
            // From the def and not the rules, so that a group whose evaluation failed counts nothing
            var applied = EnumSet.noneOf(MeasurePopulationType.class);
            for (PopulationDef population : group.populations()) {
                if (item.applied().contains(population.type())
                        && population.getResourcesForSubject(id).contains(item.value())) {
                    applied.add(population.type());
                }
            }
            var key = group.isBooleanBasis()
                    ? subjectType + "/" + id
                    : MeasureMultiSubjectEvaluator.normalizePopulationKey(item.value());
            rows.add(new ItemRow(key, item.raw(), applied));
        }
        return rows;
    }

    private static List<ObservationRow> observationRows(GroupDef group) {
        var rows = new ArrayList<ObservationRow>();
        for (int i = 0; i < group.populations().size(); i++) {
            var population = group.populations().get(i);
            if (population.type() != MeasurePopulationType.MEASUREOBSERVATION) {
                continue;
            }
            for (CqlExpressionValue value : population.getAllSubjectResources()) {
                var accumulator = value.asObservationAccumulator().orElse(null);
                if (accumulator != null) {
                    for (var entry : accumulator.entries()) {
                        rows.add(new ObservationRow(
                                i,
                                MeasureMultiSubjectEvaluator.normalizePopulationKey(entry.inputResource()),
                                observed(entry.observation())));
                    }
                }
            }
        }
        return rows;
    }

    private static ObservedValue observed(QuantityDef quantity) {
        return new ObservedValue(quantity != null, quantity == null ? null : quantity.value());
    }

    private static StratifierResult stratifierResult(GroupDef group, StratifierDef stratifier) {
        boolean perItem = stratifier.components().stream()
                .flatMap(component -> component.getResults().values().stream())
                .anyMatch(
                        result -> result != null && (result.isFunctionResult() || result.raw() instanceof Iterable<?>));
        var strata = stratifier.getStratum().stream()
                .map(stratum -> new StratumRow(
                        stratum.valueDefs().stream()
                                .map(value -> stratumValue(stratifier, value))
                                .collect(Collectors.toCollection(LinkedHashSet::new)),
                        stratum.stratumPopulations().stream()
                                .map(population -> stratumPopulationRow(group, stratifier, population))
                                .toList()))
                .toList();
        return new StratifierResult(perItem, strata);
    }

    private static StratumValue stratumValue(StratifierDef stratifier, StratumValueDef value) {
        return new StratumValue(
                stratifier.components().indexOf(value.def()),
                value.value().getKey(),
                value.value().getValueAsString());
    }

    private static StratumPopulationRow stratumPopulationRow(
            GroupDef group, StratifierDef stratifier, StratumPopulationDef population) {
        Set<String> criteriaItems = Set.of();
        if (stratifier.isCriteriaStratifier() && !group.isBooleanBasis()) {
            criteriaItems = population.populationDefEvaluationResultIntersection().stream()
                    .map(MeasureMultiSubjectEvaluator::normalizePopulationKey)
                    .collect(Collectors.toCollection(HashSet::new));
        }
        List<ObservedValue> observations = population.populationDef().type() == MeasurePopulationType.MEASUREOBSERVATION
                ? population.observedQuantities().stream()
                        .map(SubjectEvaluator::observed)
                        .toList()
                : List.of();
        return new StratumPopulationRow(population.getCount(), criteriaItems, observations);
    }

    private List<SdeRow> sdeRows(MeasureDef memberDef) {
        if (memberDef.sdes().isEmpty()) {
            return List.of();
        }
        var evaluated = new HashSet<String>();
        memberDef.groups().stream()
                .flatMap(group -> group.populations().stream())
                .forEach(population -> addReferences(evaluated, population.getEvaluatedResources()));

        var rows = new ArrayList<SdeRow>();
        for (int i = 0; i < memberDef.sdes().size(); i++) {
            var sde = memberDef.sdes().get(i);
            addReferences(evaluated, sde.getAllEvaluatedResources());
            for (var entry : sde.getAccumulatedValues().entrySet()) {
                var value = entry.getKey();
                rows.add(new SdeRow(
                        i,
                        value.getKey(),
                        value.getValueAsString(),
                        entry.getValue(),
                        value.getValue() instanceof IBaseResource resource ? sdeResource(resource, evaluated) : null));
            }
        }
        return rows;
    }

    private SdeResource sdeResource(IBaseResource resource, Set<String> evaluated) {
        var reference = resource.fhirType() + "/" + resource.getIdElement().getIdPart();
        return new SdeResource(
                reference,
                evaluated.contains(reference)
                        ? null
                        : fhirContext.newJsonParser().encodeResourceToString(resource));
    }

    private static void addReferences(Set<String> references, Set<?> resources) {
        for (Object resource : resources) {
            if (resource instanceof ClassInstance classInstance) {
                references.add(ClassInstanceHelper.getId(classInstance));
            }
        }
    }
}
