package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.util.Collection;
import java.util.function.BiConsumer;
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure;
import org.opencds.cqf.fhir.cr.measure.common.MeasureSession;

/** Where the pipeline gets its members' CQL results from, one member after another. */
@FunctionalInterface
public interface MemberResults {

    /**
     * @param member takes each member's subject reference, such as {@code Patient/123}, and results.
     *     Errors that belong to no member come first, with a null reference.
     */
    void forEach(BiConsumer<String, CompositeEvaluationResultsPerMeasure> member);

    /** Evaluates each member's CQL when the pipeline is ready for it. */
    static MemberResults evaluatedBy(MeasureSession session, Iterable<String> subjectIds) {
        return member -> session.evaluateEach(subjectIds, member);
    }

    /** Results from CQL that was evaluated earlier. */
    static MemberResults of(CompositeEvaluationResultsPerMeasure results, Collection<String> subjectIds) {
        return member -> results.forEachSubject(subjectIds, member);
    }
}
