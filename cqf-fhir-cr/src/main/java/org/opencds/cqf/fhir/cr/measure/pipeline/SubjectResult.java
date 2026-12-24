package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.io.Serializable;
import java.util.List;

/**
 * One subject's results.
 *
 * @param subjectId such as {@code Patient/123}
 * @param measures a result for each measure of the plan, in its order
 */
public record SubjectResult(String subjectId, List<MeasureResult> measures) implements Serializable {}
