package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What went wrong for one member and measure. A failure costs the member only the part that failed,
 * and never reaches the other members.
 */
final class MemberErrors {

    private static final Logger logger = LoggerFactory.getLogger(MemberErrors.class);

    private final String subjectId;
    private final List<String> messages;

    /** @param earlier errors from before the member's rows are made */
    MemberErrors(String subjectId, List<String> earlier) {
        this.subjectId = subjectId;
        this.messages = new ArrayList<>(earlier);
    }

    /** @return the result, or the fallback if there is none because of an error, which is recorded */
    <T> T orElse(T fallback, Supplier<T> part) {
        try {
            return part.get();
        } catch (Exception e) {
            var message = "Exception for subjectId: %s, Message: %s".formatted(subjectId, e.getMessage());
            // The same value can fail in several places
            if (!messages.contains(message)) {
                messages.add(message);
            }
            logger.error(message, e);
            return fallback;
        }
    }

    void record(Runnable part) {
        orElse(null, () -> {
            part.run();
            return null;
        });
    }

    List<String> messages() {
        return List.copyOf(messages);
    }
}
