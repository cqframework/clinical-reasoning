package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;

/** How a measure defines one population of a group. */
public final class PopulationDef implements Serializable {

    @Nullable
    private final String id;

    @Nullable
    private final ConceptDef code;

    private final MeasurePopulationType measurePopulationType;

    @Nullable
    private final String expression;

    private final CodeDef populationBasis;

    @Nullable
    private final String criteriaReference;

    @Nullable
    private final ContinuousVariableObservationAggregateMethod aggregateMethod;

    private final List<SupportingEvidenceDef> supportingEvidenceDefs;

    public PopulationDef(
            @Nullable String id,
            @Nullable ConceptDef code,
            MeasurePopulationType measurePopulationType,
            @Nullable String expression,
            CodeDef populationBasis,
            @Nullable List<SupportingEvidenceDef> supportingEvidenceDefs) {
        this(id, code, measurePopulationType, expression, populationBasis, null, null, supportingEvidenceDefs);
    }

    public PopulationDef(
            @Nullable String id,
            @Nullable ConceptDef code,
            MeasurePopulationType measurePopulationType,
            @Nullable String expression,
            CodeDef populationBasis,
            @Nullable String criteriaReference,
            @Nullable ContinuousVariableObservationAggregateMethod aggregateMethod,
            @Nullable List<SupportingEvidenceDef> supportingEvidenceDefs) {
        this.id = id;
        this.code = code;
        this.measurePopulationType = measurePopulationType;
        this.expression = expression;
        this.populationBasis = populationBasis;
        this.criteriaReference = criteriaReference;
        this.aggregateMethod = aggregateMethod;
        this.supportingEvidenceDefs = supportingEvidenceDefs == null ? List.of() : List.copyOf(supportingEvidenceDefs);
    }

    @Nullable
    public String id() {
        return this.id;
    }

    @Nullable
    public ConceptDef code() {
        return this.code;
    }

    public MeasurePopulationType type() {
        return this.measurePopulationType;
    }

    @Nullable
    public String expression() {
        return this.expression;
    }

    /** What the population's members are: subjects for a boolean basis, and otherwise resources or values. */
    public CodeDef getPopulationBasis() {
        return this.populationBasis;
    }

    public boolean isBooleanBasis() {
        return this.populationBasis.code().equals("boolean");
    }

    /** For a measure observation, the id of the population whose members it observes. */
    @Nullable
    public String getCriteriaReference() {
        return this.criteriaReference;
    }

    /** For a measure observation, how its values are combined. */
    @Nullable
    public ContinuousVariableObservationAggregateMethod getAggregateMethod() {
        return this.aggregateMethod;
    }

    public List<SupportingEvidenceDef> getSupportingEvidenceDefs() {
        return this.supportingEvidenceDefs;
    }

    @Override
    public String toString() {
        return "PopulationDef{id='%s', type=%s, expression='%s', criteriaReference='%s', aggregateMethod=%s}"
                .formatted(id, measurePopulationType, expression, criteriaReference, aggregateMethod);
    }
}
