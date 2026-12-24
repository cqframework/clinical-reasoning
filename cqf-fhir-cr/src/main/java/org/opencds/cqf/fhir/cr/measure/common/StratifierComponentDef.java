package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;

/** One of the values that together decide a subject's stratum. */
public record StratifierComponentDef(
        @Nullable String id,
        @Nullable ConceptDef code,
        @Nullable String expression) implements Serializable {}
