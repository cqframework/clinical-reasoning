package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.EXT_SUPPORTING_EVIDENCE_URL;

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
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.opencds.cqf.fhir.cr.measure.common.SdeDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceValueFilter;
import org.opencds.cqf.fhir.cr.measure.pipeline.FhirValues.Described;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow;

/** What one subject's CQL returned that is reported besides groups. It has no influence on what counts. */
final class SupplementalData {

    private final SubjectMeasure current;
    private final FhirValues values;

    SupplementalData(SubjectMeasure current, FhirValues values) {
        this.current = current;
        this.values = values;
    }

    /** @param groups whose criteria used resources that a report refers to, and so does not contain */
    List<SdeRow> rows(List<GroupRows> groups) {
        var sdes = current.measure().sdes();
        if (sdes.isEmpty()) {
            return List.of();
        }
        var evaluated = new HashSet<String>();
        for (var group : groups) {
            group.definition().populations().forEach(each -> evaluated.addAll(group.evaluatedReferences(each)));
        }
        var rows = new ArrayList<SdeRow>();
        for (int i = 0; i < sdes.size(); i++) {
            var result = resultOf(sdes.get(i));
            if (result != null) {
                evaluated.addAll(GroupRows.references(result));
                int sde = i;
                rows.addAll(current.errors()
                        .orElse(List.of(), Stage.SUPPLEMENTAL_DATA, () -> rowsOf(sde, result, evaluated)));
            }
        }
        return rows;
    }

    /** The resources that each element used. */
    List<Set<String>> references() {
        return current.measure().sdes().stream()
                .map(sde -> GroupRows.references(resultOf(sde)))
                .toList();
    }

    @Nullable
    private CqlExpressionValue resultOf(SdeDef sde) {
        return current.results().get(sde.expression());
    }

    private List<SdeRow> rowsOf(int sde, CqlExpressionValue result, Set<String> evaluated) {
        var valuesByKey = new LinkedHashMap<String, Described>();
        var counts = new LinkedHashMap<String, Long>();
        for (Object value : result.nonNullValues()) {
            var described = values.describe(value);
            valuesByKey.putIfAbsent(described.key(), described);
            counts.merge(described.key(), 1L, Long::sum);
        }
        return valuesByKey.values().stream()
                .map(value ->
                        new SdeRow(sde, value.key(), value.text(), counts.get(value.key()), resource(value, evaluated)))
                .toList();
    }

    @Nullable
    private SdeResource resource(Described value, Set<String> evaluated) {
        var resource = value.resource();
        if (resource == null) {
            return null;
        }
        var reference = resource.fhirType() + "/" + resource.getIdElement().getIdPart();
        return new SdeResource(reference, evaluated.contains(reference) ? null : values.toJson(resource));
    }

    /** Results of the expressions that the measure does not declare as evidence, if they are wanted. */
    TreeMap<String, String> undeclaredEvidence(SupportingEvidenceMode evidenceMode) {
        return evidenceMode == SupportingEvidenceMode.ALL_EXPRESSIONS
                ? current.errors().orElse(new TreeMap<>(), Stage.EVIDENCE, this::encodeUndeclared)
                : new TreeMap<>();
    }

    private TreeMap<String, String> encodeUndeclared() {
        var declared = current.measure().groups().stream()
                .flatMap(group -> group.populations().stream())
                .flatMap(population -> population.getSupportingEvidenceDefs().stream())
                .map(SupportingEvidenceDef::getExpression)
                .collect(Collectors.toSet());
        var evidence = new TreeMap<String, String>();
        for (var entry : firstByName(current.results()).entrySet()) {
            var name = entry.getKey();
            var result = entry.getValue().raw();
            if (!declared.contains(name) && SupportingEvidenceValueFilter.isSupported(result, values.version())) {
                // Nobody has written a description, language or code for these
                var encoded = values.model()
                        .encodeEvidence(
                                new SupportingEvidenceDef(name, EXT_SUPPORTING_EVIDENCE_URL, null, name, null, null),
                                result);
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
