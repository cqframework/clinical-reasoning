package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;

/**
 * A measure that {@link MeasureChecks} has looked at, before any subject is evaluated.
 *
 * @param error why the measure cannot be evaluated, or null if it can
 */
public record CheckedMeasure(
        MeasureDef definition, @Nullable EvaluationError error) {

    public boolean isUsable() {
        return error == null;
    }
}
