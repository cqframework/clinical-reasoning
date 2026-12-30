package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.function.Supplier;

/** Between requests to a FHIR server and the evaluation of measures, which knows nothing of servers. */
public final class MeasureRequests {

    private MeasureRequests() {}

    /** Reports what the evaluation finds wrong with a measure or request as a bad request. */
    public static <T> T checked(Supplier<T> evaluation) {
        try {
            return evaluation.get();
        } catch (MeasureValidationException e) {
            throw new InvalidRequestException(e.getMessage(), e);
        }
    }

    /**
     * The kind of evaluation that was asked for, or, if none was, that of the subject if there is one,
     * and otherwise of the whole population.
     */
    public static MeasureEvalType evalType(@Nullable String reportType, @Nullable List<String> subjectIds) {
        if (reportType != null) {
            var evalType = MeasureEvalType.fromCode(reportType);
            if (evalType == null) {
                throw new InvalidRequestException(
                        "ReportType: %s, is not an accepted EvalType value.".formatted(reportType));
            }
            return evalType;
        }
        return subjectIds == null || subjectIds.isEmpty() || subjectIds.get(0) == null
                ? MeasureEvalType.POPULATION
                : MeasureEvalType.SUBJECT;
    }
}
