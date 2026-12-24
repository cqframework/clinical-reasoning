package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;

/** How a measure divides a group into strata. */
public final class StratifierDef implements Serializable {

    @Nullable
    private final String id;

    @Nullable
    private final ConceptDef code;

    @Nullable
    private final String expression;

    @Nullable
    private final MeasureStratifierType stratifierType;

    private final List<StratifierComponentDef> components;

    public StratifierDef(
            @Nullable String id,
            @Nullable ConceptDef code,
            @Nullable String expression,
            @Nullable MeasureStratifierType stratifierType) {
        this(id, code, expression, stratifierType, List.of());
    }

    public StratifierDef(
            @Nullable String id,
            @Nullable ConceptDef code,
            @Nullable String expression,
            @Nullable MeasureStratifierType stratifierType,
            List<StratifierComponentDef> components) {
        this.id = id;
        this.code = code;
        this.expression = expression;
        this.stratifierType = stratifierType;
        this.components = List.copyOf(components);
    }

    @Nullable
    public String id() {
        return this.id;
    }

    @Nullable
    public ConceptDef code() {
        return this.code;
    }

    @Nullable
    public String expression() {
        return this.expression;
    }

    @Nullable
    public MeasureStratifierType getStratifierType() {
        return stratifierType;
    }

    public boolean isCriteriaStratifier() {
        return MeasureStratifierType.CRITERIA == this.stratifierType;
    }

    public boolean isNonSubjectValueStratifier() {
        return MeasureStratifierType.NON_SUBJECT_VALUE == this.stratifierType;
    }

    public List<StratifierComponentDef> components() {
        return this.components;
    }
}
