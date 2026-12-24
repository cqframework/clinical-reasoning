package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;

/** Where the pipeline gets its members' CQL results from, one member after another. */
@FunctionalInterface
public interface MemberResults {

    /**
     * Gives each member its turn.
     *
     * @param evaluate makes a member's rows during its turn, which is when functions can be called.
     *     Errors that belong to no member come first, without a subject.
     * @param rows takes them when the turn is over. No CQL value gets this far.
     */
    void forEach(Function<SubjectCql, SubjectResult> evaluate, Consumer<SubjectResult> rows);

    /**
     * Also shows the observer what CQL returned for each member, before the pipeline decides which of it
     * counts in which population. Use this to write raw results elsewhere, such as for comparing them
     * with those of another system. What the pipeline makes of them stays the same.
     * <p>
     * The observer gets a member again if a caller evaluates it again, such as when a failed task is
     * repeated.
     */
    default MemberResults onEach(Consumer<SubjectCql> observer) {
        return (evaluate, rows) -> forEach(
                cql -> {
                    observer.accept(cql);
                    return evaluate.apply(cql);
                },
                rows);
    }

    /** Evaluates each member's CQL when the pipeline is ready for it. */
    static MemberResults evaluatedBy(MeasureSession session, Iterable<String> subjectIds) {
        return (evaluate, rows) -> session.evaluateEach(subjectIds, evaluate, rows);
    }

    /** Results from CQL that was evaluated earlier. Functions cannot be called for these. */
    static MemberResults of(Collection<SubjectCql> results) {
        return (evaluate, rows) -> List.copyOf(results).forEach(cql -> rows.accept(evaluate.apply(cql)));
    }
}
