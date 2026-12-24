package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates;
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Listed;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservationRow;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult;

/** Makes one subject's rows for one group, from which items count and what functions returned for them. */
final class GroupRows {

    private final SubjectMeasure current;
    private final GroupDef group;
    private final SubjectMembership membership;
    private final GroupFunctions functions;
    private final FhirValues values;
    private final boolean listsSubjects;

    GroupRows(
            SubjectMeasure current,
            GroupDef group,
            SubjectMembership membership,
            GroupFunctions functions,
            FhirValues values,
            boolean listsSubjects) {
        this.current = current;
        this.group = group;
        this.membership = membership;
        this.functions = functions;
        this.values = values;
        this.listsSubjects = listsSubjects;
    }

    GroupResult rows() {
        if (!isClassified()) {
            return new GroupResult(List.of(), List.of(), List.of(), List.of());
        }
        var stratification = new Stratification(this, values);
        return new GroupResult(
                itemRows(),
                observationRows(),
                group.stratifiers().stream()
                        .map(stratifier -> current.errors()
                                .orElse(
                                        new StratifierResult(false, List.of()),
                                        Stage.STRATIFICATION,
                                        () -> stratification.stratify(stratifier)))
                        .toList(),
                listsSubjects ? group.populations().stream().map(this::listedIn).toList() : List.of());
    }

    private boolean isClassified() {
        return membership != SubjectMembership.NONE;
    }

    private List<ItemRow> itemRows() {
        return membership.items().stream()
                .map(item -> new ItemRow(
                        group.isBooleanBasis()
                                ? current.subjectId()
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

    private Listed listedIn(PopulationDef population) {
        if (!isIn(population)) {
            return Listed.NONE;
        }
        return listed(itemsIn(population).stream()
                .map(CqlExpressionValue::raw)
                .filter(values::isResource)
                .map(values::itemKey)
                .toList());
    }

    // For the strata

    GroupDef definition() {
        return group;
    }

    /** Only finds what could not be known from the types that CQL declares. */
    void checkTypes(StratifierDef stratifier) {
        var url = current.measure().url();
        var types = values.types();
        if (stratifier.isCriteriaStratifier()) {
            types.checkCriteria(url, group, stratifier, resultOf(stratifier.expression()));
        } else {
            for (var component : stratifier.components()) {
                types.checkValue(url, group, stratifier, component, resultOf(component.expression()));
            }
        }
    }

    @Nullable
    CqlExpressionValue resultOf(String expression) {
        return current.results().get(expression);
    }

    /** The value that a function gave to each item, or null if the expression is not a function. */
    @Nullable
    List<FunctionResultEntry> valuesOf(String expression) {
        return functions.valuesOf(expression);
    }

    /** The subject's items that count in the population. */
    Set<CqlExpressionValue> itemsIn(@Nullable PopulationDef population) {
        var items = membership.itemsIn(population);
        // Not Set.of(), which cannot be asked for a null item
        return items == null ? Collections.emptySet() : items;
    }

    List<ObservationEntry> observationsIn(PopulationDef population) {
        return functions.observationsOf(population).entries();
    }

    boolean isIn(PopulationDef population) {
        return !observationsIn(population).isEmpty() || !itemsIn(population).isEmpty();
    }

    /** What the subject's items in the population are counted by, or for observations, their inputs. */
    List<String> itemKeys(PopulationDef population) {
        var items = population.type() == MEASUREOBSERVATION
                ? observationsIn(population).stream().map(ObservationEntry::inputResource)
                : itemsIn(population).stream().map(CqlExpressionValue::raw);
        return items.map(values::itemKey).filter(Objects::nonNull).toList();
    }

    Listed listed(Collection<String> resources) {
        return listsSubjects ? new Listed(Set.of(current.subjectId()), List.copyOf(resources)) : Listed.NONE;
    }

    // For individual reports

    List<PopulationDetails> details(SupportingEvidenceMode evidenceMode) {
        var errors = current.errors();
        errors.record(Stage.EVIDENCE, this::checkEvidence);
        return group.populations().stream()
                .map(population -> new PopulationDetails(
                        evaluatedReferences(population),
                        // The list has a null for each result that cannot be shown
                        population.getSupportingEvidenceDefs().stream()
                                .map(evidence ->
                                        errors.orElse(null, Stage.EVIDENCE, () -> encode(evidence, evidenceMode)))
                                .toList(),
                        population.type() == DATEOFCOMPLIANCE
                                ? errors.orElse(null, Stage.EVIDENCE, () -> complianceDates(population))
                                : null))
                .toList();
    }

    /** A subject counts without its evidence, so it is not an error of the measure if there is none. */
    private void checkEvidence() {
        for (var population : group.populations()) {
            for (var evidence : population.getSupportingEvidenceDefs()) {
                if (resultOf(evidence.getExpression()) == null) {
                    throw new InvalidRequestException(
                            "Supporting Evidence defined expression: '%s', is not found in Evaluation Results"
                                    .formatted(evidence.getExpression()));
                }
            }
        }
    }

    @Nullable
    private String encode(SupportingEvidenceDef evidence, SupportingEvidenceMode evidenceMode) {
        if (evidenceMode == SupportingEvidenceMode.OFF) {
            return null;
        }
        var result = resultOf(evidence.getExpression());
        return values.model().encodeEvidence(evidence, result == null ? null : result.raw());
    }

    @Nullable
    private ComplianceDates complianceDates(PopulationDef population) {
        var result = resultOf(population.expression());
        return isClassified()
                        && result != null
                        && result.raw() instanceof Interval interval
                        && interval.getStart() != null
                ? new ComplianceDates(toJavaDate(interval.getStart()), toJavaDate(interval.getEnd()))
                : null;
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

    /** The resources that CQL used to decide who is in the population. */
    Set<String> evaluatedReferences(PopulationDef population) {
        if (!isClassified() || population.type() == DATEOFCOMPLIANCE) {
            return Set.of();
        }
        return population.type() == MEASUREOBSERVATION
                ? functions.observationsOf(population).references()
                : references(resultOf(population.expression()));
    }

    static Set<String> references(@Nullable CqlExpressionValue result) {
        var references = new LinkedHashSet<String>();
        if (result != null) {
            for (Value resource : result.evaluatedResources()) {
                addReference(references, resource);
            }
        }
        return references;
    }

    static void addReference(Set<String> references, @Nullable Value resource) {
        var reference = resource instanceof ClassInstance instance ? ClassInstanceHelper.getId(instance) : null;
        if (reference != null) {
            references.add(reference);
        }
    }
}
