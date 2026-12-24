package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What went wrong for one subject and measure. A failure costs the subject only the part that failed,
 * and never reaches the other subjects.
 */
final class SubjectErrors {

    private static final Logger logger = LoggerFactory.getLogger(SubjectErrors.class);

    private final String subjectId;
    private final List<EvaluationError> errors;

    /** @param earlier errors from CQL */
    SubjectErrors(String subjectId, List<EvaluationError> earlier) {
        this.subjectId = subjectId;
        this.errors = new ArrayList<>(earlier);
    }

    /** @return the result, or the fallback if there is none because of an error, which is recorded */
    <T> T orElse(T fallback, Stage stage, Supplier<T> part) {
        try {
            return part.get();
        } catch (Exception e) {
            var error = new EvaluationError(stage, subjectId, String.valueOf(e.getMessage()));
            // The same value can fail in several places
            if (errors.stream().noneMatch(earlier -> earlier.text().equals(error.text()))) {
                errors.add(error);
            }
            logger.error(error.text(), e);
            return fallback;
        }
    }

    /** @return whether there was no error */
    boolean record(Stage stage, Runnable part) {
        return orElse(false, stage, () -> {
            part.run();
            return true;
        });
    }

    List<EvaluationError> all() {
        return List.copyOf(errors);
    }
}
