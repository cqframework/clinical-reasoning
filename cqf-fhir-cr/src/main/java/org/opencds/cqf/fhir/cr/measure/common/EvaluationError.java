package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;

/**
 * Something that went wrong while evaluating a measure.
 *
 * @param subjectId whom it concerns, such as {@code Patient/123}, or null if it is everybody
 */
public record EvaluationError(Stage stage, @Nullable String subjectId, String message) implements Serializable {

    /** Where in the pipeline it went wrong, in the order of its stages. */
    public enum Stage {
        /** The measure or its library cannot be used, which is found before any subject is evaluated. */
        BIND,
        CQL,
        MEMBERSHIP,
        STRATIFICATION,
        SUPPLEMENTAL_DATA,
        EVIDENCE
    }

    /** As it is written in a report. */
    public String text() {
        return subjectId == null ? message : "Exception for subjectId: %s, Message: %s".formatted(subjectId, message);
    }
}
