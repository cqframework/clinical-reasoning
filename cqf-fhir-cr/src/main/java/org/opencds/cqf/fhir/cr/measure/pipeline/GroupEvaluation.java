package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef;
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates;
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Members;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;

/**
 * Evaluates one member against one group. It holds CQL values, and lives only until the member's
 * rows have been taken from it. If evaluation fails part of the way, the rows have what was evaluated
 * before that.
 */
final class GroupEvaluation {

    private final EvaluationPlan plan;
    private final FhirValues values;
    private final EvidenceEncoder evidenceEncoder;
    private final GroupDef group;
    private final String subjectId;
    private final CqlEvaluationResult results;

    private boolean valid = false;

    @Nullable
    private SubjectMembership membership;

    // Only for populations with observations that count
    private final Map<PopulationDef, List<ObservationEntry>> observations = new HashMap<>();

    @Nullable
    private ComplianceDates complianceDates;

    GroupEvaluation(
            EvaluationPlan plan,
            FhirValues values,
            EvidenceEncoder evidenceEncoder,
            GroupDef group,
            String subjectId,
            CqlEvaluationResult results) {
        this.plan = plan;
        this.values = values;
        this.evidenceEncoder = evidenceEncoder;
        this.group = group;
        this.subjectId = subjectId;
        this.results = results;
    }

    void evaluate(MeasureDef measure, PopulationBasisValidator validator) {
        validator.validateGroupPopulations(measure, group, results);
        validator.validateStratifiers(measure, group, results);
        valid = true;

        ScoringPopulations.validate(group);
        // Looked up first, because an invalid definition means that the group cannot be evaluated
        var observed = observedPopulations();
        membership = SubjectMembership.classify(group, subjectId.substring(0, subjectId.indexOf('/')), results);
        observed.forEach(this::observe);
        if (plan.isIndividual()) {
            findComplianceDates();
            checkEvidence();
        }
    }

    /** An observation and the population whose items it is about. */
    private record Observed(
            PopulationDef observation,
            PopulationDef population,
            @Nullable PopulationDef exclusion) {}

    private List<Observed> observedPopulations() {
        return switch (group.measureScoring()) {
            case PROPORTION, RATIO -> {
                var ofNumerator = observationOf(group.getSingle(NUMERATOR));
                var ofDenominator = observationOf(group.getSingle(DENOMINATOR));
                var defined = group.getPopulationDefs(MEASUREOBSERVATION).size();
                if (defined != 0 && defined != 2) {
                    throw new InvalidRequestException(
                            "Ratio Continuous Variable requires 2 Measure Observations defined, you have: %s"
                                    .formatted(defined));
                }
                yield ofNumerator == null || ofDenominator == null
                        ? List.of()
                        : List.of(
                                new Observed(
                                        ofNumerator, group.getSingle(NUMERATOR), group.getSingle(NUMERATOREXCLUSION)),
                                new Observed(
                                        ofDenominator,
                                        group.getSingle(DENOMINATOR),
                                        group.getSingle(DENOMINATOREXCLUSION)));
            }
            case CONTINUOUSVARIABLE -> {
                var observation = group.getSingle(MEASUREOBSERVATION);
                yield observation == null
                        ? List.of()
                        : List.of(new Observed(
                                observation,
                                group.getSingle(MEASUREPOPULATION),
                                group.getSingle(MEASUREPOPULATIONEXCLUSION)));
            }
            case COHORT -> List.of();
        };
    }

    @Nullable
    private PopulationDef observationOf(PopulationDef population) {
        for (var observation : group.getPopulationDefs(MEASUREOBSERVATION)) {
            if (observation.getCriteriaReference() == null) {
                throw new InvalidRequestException("Criteria reference is null on PopulationDef");
            }
            if (observation.getCriteriaReference().equals(population.id())) {
                return observation;
            }
        }
        return null;
    }

    /**
     * Keeps the observations of items that count in the population and not in its exclusion. A member's
     * observations are all dropped if any item has left the population. An excluded item takes only its
     * own observation with it, except in ratios, where it takes all of them.
     */
    private void observe(Observed observed) {
        var result = results.get(resultName(observed.observation()));
        var found = result == null ? null : result.asObservationAccumulator().orElse(null);
        if (found == null) {
            return;
        }
        boolean dropsAllTogether = group.measureScoring() != MeasureScoring.CONTINUOUSVARIABLE;
        var counted = itemsIn(observed.population());
        var excluded = itemsIn(observed.exclusion());
        var entries = found.entries();
        if (counted.isEmpty() || entries.stream().anyMatch(entry -> !counted.contains(entry.inputResource()))) {
            return;
        }
        var kept = entries.stream()
                .filter(entry -> !excluded.contains(entry.inputResource()))
                .toList();
        if (kept.size() < entries.size() && (kept.isEmpty() || dropsAllTogether)) {
            return;
        }
        observations.put(observed.observation(), kept);
    }

    private static String resultName(PopulationDef observation) {
        return observation.getCriteriaReference() + "-" + observation.expression();
    }

    private void findComplianceDates() {
        var population = group.getSingle(DATEOFCOMPLIANCE);
        if (population != null
                && results.get(population.expression()).raw() instanceof Interval interval
                && interval.getStart() != null) {
            complianceDates = new ComplianceDates(toJavaDate(interval.getStart()), toJavaDate(interval.getEnd()));
        }
    }

    @Nullable
    private static Date toJavaDate(@Nullable Value value) {
        if (value == null) {
            return null;
        }
        if (value instanceof DateTime dateTime) {
            return dateTime.toJavaDate();
        }
        if (value instanceof org.opencds.cqf.cql.engine.runtime.Date date) {
            return date.toJavaDate();
        }
        throw new IllegalArgumentException("Date of compliance should be an interval of CQL DateTime or Date");
    }

    private void checkEvidence() {
        for (var population : group.populations()) {
            for (var evidence : population.getSupportingEvidenceDefs()) {
                if (results.get(evidence.getExpression()) == null) {
                    throw new InvalidRequestException(
                            "Supporting Evidence defined expression: '%s', is not found in Evaluation Results"
                                    .formatted(evidence.getExpression()));
                }
            }
        }
    }

    GroupDef group() {
        return group;
    }

    CqlEvaluationResult results() {
        return results;
    }

    /** The member's items that count in the population. */
    Set<CqlExpressionValue> itemsIn(@Nullable PopulationDef population) {
        var items = membership == null ? null : membership.itemsIn(population);
        // Not Set.of(), which cannot be asked for a null item
        return items == null ? Collections.emptySet() : items;
    }

    List<ObservationEntry> observationsIn(PopulationDef population) {
        return observations.getOrDefault(population, List.of());
    }

    boolean isMemberIn(PopulationDef population) {
        return observations.containsKey(population) || !itemsIn(population).isEmpty();
    }

    /** What the member's items in the population are counted by, or for observations, their inputs. */
    List<String> itemKeys(PopulationDef population) {
        var items = population.type() == MEASUREOBSERVATION
                ? observationsIn(population).stream().map(ObservationEntry::inputResource)
                : itemsIn(population).stream().map(CqlExpressionValue::raw);
        return items.map(values::itemKey).filter(Objects::nonNull).toList();
    }

    Members members(Collection<String> resources) {
        return plan.listsMembers() ? new Members(Set.of(subjectId), List.copyOf(resources)) : Members.NONE;
    }

    GroupResult rows(MemberErrors errors) {
        if (!valid) {
            return new GroupResult(List.of(), List.of(), List.of(), List.of());
        }
        var stratification = new Stratification(this, values);
        return new GroupResult(
                itemRows(),
                observationRows(),
                group.stratifiers().stream()
                        .map(stratifier -> errors.orElse(
                                new StratifierResult(false, List.of()),
                                Stage.STRATIFICATION,
                                () -> stratification.stratify(stratifier)))
                        .toList(),
                plan.listsMembers()
                        ? group.populations().stream().map(this::membersOf).toList()
                        : List.of());
    }

    private List<ItemRow> itemRows() {
        if (membership == null) {
            return List.of();
        }
        return membership.items().stream()
                .map(item -> new ItemRow(
                        group.isBooleanBasis()
                                ? subjectId
                                : values.itemKey(item.value().raw()),
                        item.populations()))
                .toList();
    }

    private List<ObservationRow> observationRows() {
        var rows = new ArrayList<ObservationRow>();
        for (int i = 0; i < group.populations().size(); i++) {
            for (var entry : observationsIn(group.populations().get(i))) {
                rows.add(new ObservationRow(i, values.itemKey(entry.inputResource()), observed(entry.observation())));
            }
        }
        return rows;
    }

    static ObservedValue observed(@Nullable QuantityDef quantity) {
        return new ObservedValue(quantity != null, quantity == null ? null : quantity.value());
    }

    private Members membersOf(PopulationDef population) {
        if (!isMemberIn(population)) {
            return Members.NONE;
        }
        return members(itemsIn(population).stream()
                .map(CqlExpressionValue::raw)
                .filter(values::isResource)
                .map(values::itemKey)
                .toList());
    }

    List<PopulationDetails> details(MemberErrors errors) {
        return group.populations().stream()
                .map(population -> new PopulationDetails(
                        evaluatedReferences(population),
                        // The list has a null for each result that cannot be shown
                        population.getSupportingEvidenceDefs().stream()
                                .map(evidence -> errors.orElse(null, Stage.EVIDENCE, () -> encode(evidence)))
                                .toList(),
                        population.type() == DATEOFCOMPLIANCE ? complianceDates : null))
                .toList();
    }

    @Nullable
    private String encode(SupportingEvidenceDef evidence) {
        if (plan.evidenceMode() == SupportingEvidenceMode.OFF) {
            return null;
        }
        var result = results.get(evidence.getExpression());
        return evidenceEncoder.encode(evidence, result == null ? null : result.raw());
    }

    /** The resources that CQL used to decide who is in the population. */
    Set<String> evaluatedReferences(PopulationDef population) {
        if (membership == null || population.type() == MeasurePopulationType.DATEOFCOMPLIANCE) {
            return Set.of();
        }
        return references(results.get(
                population.type() == MEASUREOBSERVATION ? resultName(population) : population.expression()));
    }

    static Set<String> references(@Nullable CqlExpressionValue result) {
        var references = new LinkedHashSet<String>();
        if (result != null) {
            for (Value resource : result.evaluatedResources()) {
                var reference = resource instanceof ClassInstance instance ? ClassInstanceHelper.getId(instance) : null;
                if (reference != null) {
                    references.add(reference);
                }
            }
        }
        return references;
    }
}
