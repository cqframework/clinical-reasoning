package org.opencds.cqf.fhir.cr.measure.common;

import java.util.List;
import java.util.function.Function;

/** Where the pipeline gets its measures' CQL results from, for one subject after another. */
public interface SubjectCqlSource {

    /** Finds out which measures can be evaluated. That is the same for every subject, so it comes first. */
    List<CheckedMeasure> check();

    /**
     * Evaluates the CQL of all the measures for a subject.
     *
     * @param subjectId a reference to a resource of any type, such as {@code Patient/123}
     * @param measures from {@link #check}. Those that are not usable get no results.
     * @param use makes something of the results. Only until it returns can functions be called.
     */
    <T> T evaluate(String subjectId, List<CheckedMeasure> measures, Function<SubjectCql, T> use);
}
