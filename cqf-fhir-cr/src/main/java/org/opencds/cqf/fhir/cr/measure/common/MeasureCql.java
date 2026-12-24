package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.util.List;

/**
 * What CQL returned for one subject and measure, before it is decided what counts.
 *
 * @param results of the library's expressions, or null if there are none
 * @param errors what went wrong while evaluating them
 * @param functions null if none can be called, because the library failed or its results are from
 *     earlier. Observations and values for each item are then left out.
 */
public record MeasureCql(
        @Nullable CqlEvaluationResult results,
        List<EvaluationError> errors,
        @Nullable ItemFunctions functions) {

    public static final MeasureCql NONE = new MeasureCql(null, List.of(), null);

    public MeasureCql {
        errors = List.copyOf(errors);
    }

    static MeasureCql failed(EvaluationError error) {
        return new MeasureCql(null, List.of(error), null);
    }

    /** Results from CQL that was evaluated earlier. */
    public static MeasureCql ofResults(@Nullable CqlEvaluationResult results) {
        return new MeasureCql(results, List.of(), null);
    }
}
