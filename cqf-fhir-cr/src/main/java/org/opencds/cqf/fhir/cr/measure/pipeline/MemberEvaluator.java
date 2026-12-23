package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.EXT_SUPPORTING_EVIDENCE_URL;

import ca.uhn.fhir.context.FhirContext;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.ExpressionResultNotFoundException;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceValueFilter;
import org.opencds.cqf.fhir.cr.measure.pipeline.FhirValues.Described;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns one member's CQL results for a measure into rows. Nothing is kept from one member to the next. */
final class MemberEvaluator {

    private static final Logger logger = LoggerFactory.getLogger(MemberEvaluator.class);

    private final FhirValues values;
    private final PopulationBasisValidator validator;
    private final EvaluationPlan plan;
    private final EvidenceEncoder evidenceEncoder;

    MemberEvaluator(
            FhirContext fhirContext,
            PopulationBasisValidator validator,
            EvaluationPlan plan,
            EvidenceEncoder evidenceEncoder) {
        this.values = new FhirValues(fhirContext);
        this.validator = validator;
        this.plan = plan;
        this.evidenceEncoder = evidenceEncoder;
    }

    /**
     * @param subjectId such as {@code Patient/123}
     * @param cqlErrors what went wrong while evaluating the CQL
     */
    MeasureResult evaluate(MeasureDef measure, String subjectId, CqlEvaluationResult results, List<String> cqlErrors) {
        var errors = new ArrayList<>(cqlErrors);
        var sdeResults = new ArrayList<CqlExpressionValue>();
        var groups = measure.groups().stream()
                .map(group -> new GroupEvaluation(plan, values, evidenceEncoder, group, subjectId, results))
                .toList();
        try {
            for (var sde : measure.sdes()) {
                var result = results.get(sde.expression());
                if (result == null) {
                    throw new ExpressionResultNotFoundException("SDE", sde.expression());
                }
                sdeResults.add(result);
            }
            for (var group : groups) {
                group.evaluate(measure, validator);
            }
        } catch (Exception e) {
            // What was evaluated before the failure still counts
            var error = "Exception for subjectId: %s, Message: %s".formatted(subjectId, e.getMessage());
            errors.add(error);
            logger.error(error, e);
        }

        return new MeasureResult(
                groups.stream().map(GroupEvaluation::rows).toList(),
                sdeRows(sdeResults, groups),
                List.copyOf(errors),
                plan.isIndividual()
                        ? new IndividualDetails(
                                groups.stream().map(GroupEvaluation::details).toList(),
                                measure.sdes().stream()
                                        .map(sde -> GroupEvaluation.references(results.get(sde.expression())))
                                        .toList(),
                                undeclaredEvidence(measure, results))
                        : null);
    }

    private List<SdeRow> sdeRows(List<CqlExpressionValue> sdeResults, List<GroupEvaluation> groups) {
        if (sdeResults.isEmpty()) {
            return List.of();
        }
        var evaluated = new HashSet<String>();
        for (var group : groups) {
            group.group().populations().forEach(population -> evaluated.addAll(group.evaluatedReferences(population)));
        }
        var rows = new ArrayList<SdeRow>();
        for (int i = 0; i < sdeResults.size(); i++) {
            evaluated.addAll(GroupEvaluation.references(sdeResults.get(i)));
            var valuesByKey = new LinkedHashMap<String, Described>();
            var counts = new LinkedHashMap<String, Long>();
            for (Object value : sdeResults.get(i).nonNullValues()) {
                var described = values.describe(value);
                valuesByKey.putIfAbsent(described.key(), described);
                counts.merge(described.key(), 1L, Long::sum);
            }
            for (var value : valuesByKey.values()) {
                rows.add(new SdeRow(
                        i, value.key(), value.text(), counts.get(value.key()), sdeResource(value, evaluated)));
            }
        }
        return rows;
    }

    @Nullable
    private SdeResource sdeResource(Described value, Set<String> evaluated) {
        var resource = value.resource();
        if (resource == null) {
            return null;
        }
        var reference = resource.fhirType() + "/" + resource.getIdElement().getIdPart();
        return new SdeResource(reference, evaluated.contains(reference) ? null : values.toJson(resource));
    }

    /** Results of the expressions that the measure does not declare as evidence, if the plan wants them. */
    private TreeMap<String, String> undeclaredEvidence(MeasureDef measure, CqlEvaluationResult results) {
        var evidence = new TreeMap<String, String>();
        if (plan.evidenceMode() != SupportingEvidenceMode.ALL_EXPRESSIONS) {
            return evidence;
        }
        var declared = measure.groups().stream()
                .flatMap(group -> group.populations().stream())
                .flatMap(population -> population.getSupportingEvidenceDefs().stream())
                .map(SupportingEvidenceDef::getExpression)
                .collect(Collectors.toSet());
        for (var entry : firstByName(results).entrySet()) {
            var name = entry.getKey();
            var result = entry.getValue().raw();
            if (!declared.contains(name) && SupportingEvidenceValueFilter.isSupported(result, values.version())) {
                // Nobody has written a description, language or code for these
                var encoded = evidenceEncoder.encode(
                        new SupportingEvidenceDef(name, EXT_SUPPORTING_EVIDENCE_URL, null, name, null, null), result);
                if (encoded != null) {
                    evidence.put(name, encoded);
                }
            }
        }
        return evidence;
    }

    private static Map<String, CqlExpressionValue> firstByName(CqlEvaluationResult results) {
        var byName = new LinkedHashMap<String, CqlExpressionValue>();
        for (var result : results.getExpressionResults()) {
            if (result.expressionName() != null && !result.expressionName().isBlank()) {
                byName.putIfAbsent(result.expressionName(), result);
            }
        }
        return byName;
    }
}
