package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;

/** How a measure defines a supplemental data element. */
public record SdeDef(
        @Nullable String id,
        @Nullable ConceptDef code,
        @Nullable String expression,
        @Nullable String description) implements Serializable {

    public SdeDef(@Nullable String id, @Nullable ConceptDef code, @Nullable String expression) {
        this(id, code, expression, null);
    }
}
